package com.tongji.points.mq;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tongji.common.exception.BusinessException;
import com.tongji.common.exception.ErrorCode;
import com.tongji.points.mapper.PointsAccountMapper;
import com.tongji.points.mapper.PointsRechargeOrderMapper;
import com.tongji.points.mapper.PointsTransactionMapper;
import com.tongji.points.model.PointsAccount;
import com.tongji.points.model.PointsRechargeOrder;
import com.tongji.points.model.PointsTransaction;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.TimeUnit;

@Component
@RequiredArgsConstructor
@RocketMQMessageListener(
        topic = PointsTopics.RECHARGE_TOPIC,
        consumerGroup = PointsTopics.RECHARGE_CONSUMER_GROUP
)
public class PointsRechargeConsumer implements RocketMQListener<String> {

    private static final Logger log = LoggerFactory.getLogger(PointsRechargeConsumer.class);

    private final ObjectMapper objectMapper;
    private final PointsRechargeOrderMapper orderMapper;
    private final PointsAccountMapper accountMapper;
    private final PointsTransactionMapper transactionMapper;
    private final RedissonClient redissonClient;

    @Override
    @Transactional
    public void onMessage(String message) {
        String orderNo;
        try {
            JsonNode node = objectMapper.readTree(message);
            orderNo = node.get("orderNo").asText();
        } catch (JsonProcessingException e) {
            log.error("[RocketMQ] 消息解析失败 message={}", message, e);
            return;
        }

        RLock lock = redissonClient.getLock("points:recharge:" + orderNo);
        try {
            if (!lock.tryLock(2, 10, TimeUnit.SECONDS)) {
                log.warn("[RocketMQ] 获取锁失败, 可能并发消费 orderNo={}", orderNo);
                return;
            }

            handleRecharge(orderNo);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.error("[RocketMQ] 充值处理异常 orderNo={}", orderNo, e);
            throw new RuntimeException(e);
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private void handleRecharge(String orderNo) {
        PointsRechargeOrder order = orderMapper.findByOrderNo(orderNo);
        if (order == null) {
            log.warn("[RocketMQ] 订单不存在 orderNo={}", orderNo);
            return;
        }

        if ("COMPLETED".equals(order.getStatus())) {
            log.info("[RocketMQ] 订单已处理, 幂等跳过 orderNo={}", orderNo);
            return;
        }

        if (!"PAID".equals(order.getStatus())) {
            log.warn("[RocketMQ] 订单状态非PAID, 暂不处理 orderNo={} status={}", orderNo, order.getStatus());
            return;
        }

        PointsAccount account = accountMapper.findByUserId(order.getUserId());
        if (account == null) {
            PointsAccount newAccount = PointsAccount.builder()
                    .userId(order.getUserId())
                    .balance(0)
                    .totalRecharged(0)
                    .totalSpent(0)
                    .build();
            accountMapper.insert(newAccount);
            account = accountMapper.findByUserId(order.getUserId());
            if (account == null) {
                throw new BusinessException(ErrorCode.POINTS_ACCOUNT_CREATE_FAILED);
            }
        }

        int updated = accountMapper.addPoints(order.getUserId(), order.getTotalPoints(), account.getVersion());
        if (updated == 0) {
            log.warn("[RocketMQ] 乐观锁更新失败, 可能并发 orderNo={}", orderNo);
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "积分更新冲突，稍后重试");
        }

        PointsAccount afterAccount = accountMapper.findByUserId(order.getUserId());
        PointsTransaction tx = PointsTransaction.builder()
                .userId(order.getUserId())
                .changeType("RECHARGE")
                .amount(order.getTotalPoints())
                .balanceAfter(afterAccount.getBalance())
                .bizType("RECHARGE")
                .bizId(orderNo)
                .description("充值到账")
                .build();
        transactionMapper.insert(tx);

        orderMapper.updateStatusAndMsg(order.getId(), "COMPLETED", "SENT");

        log.info("[RocketMQ] 充值处理完成 orderNo={} userId={} points={}",
                orderNo, order.getUserId(), order.getTotalPoints());
    }
}
