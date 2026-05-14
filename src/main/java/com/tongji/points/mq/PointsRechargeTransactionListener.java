package com.tongji.points.mq;

import com.tongji.points.mapper.PointsRechargeOrderMapper;
import com.tongji.points.model.PointsRechargeOrder;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQTransactionListener;
import org.apache.rocketmq.spring.core.RocketMQLocalTransactionListener;
import org.apache.rocketmq.spring.core.RocketMQLocalTransactionState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.Message;

import java.nio.charset.StandardCharsets;

@RocketMQTransactionListener
@RequiredArgsConstructor
public class PointsRechargeTransactionListener implements RocketMQLocalTransactionListener {

    private static final Logger log = LoggerFactory.getLogger(PointsRechargeTransactionListener.class);

    private final PointsRechargeOrderMapper orderMapper;

    @Override
    public RocketMQLocalTransactionState executeLocalTransaction(Message msg, Object arg) {
        String orderNo = arg != null ? arg.toString() : "";
        log.info("[事务消息] 执行本地事务 orderNo={}", orderNo);

        try {
            PointsRechargeOrder order = orderMapper.findByOrderNo(orderNo);
            if (order == null) {
                log.error("[事务消息] 订单不存在 orderNo={}", orderNo);
                return RocketMQLocalTransactionState.ROLLBACK;
            }

            if ("COMPLETED".equals(order.getStatus())) {
                log.info("[事务消息] 订单已完成，提交消息(幂等) orderNo={}", orderNo);
                return RocketMQLocalTransactionState.COMMIT;
            }

            if (!"PAYING".equals(order.getStatus())) {
                log.warn("[事务消息] 订单状态异常 orderNo={} status={}", orderNo, order.getStatus());
                return RocketMQLocalTransactionState.ROLLBACK;
            }

            int updated = orderMapper.updateStatusPaid(orderNo);
            if (updated > 0) {
                log.info("[事务消息] 本地事务提交, 订单已支付 orderNo={}", orderNo);
                return RocketMQLocalTransactionState.COMMIT;
            } else {
                log.error("[事务消息] 更新订单状态失败 orderNo={}", orderNo);
                return RocketMQLocalTransactionState.ROLLBACK;
            }
        } catch (Exception e) {
            log.error("[事务消息] 本地事务异常 orderNo={}", orderNo, e);
            return RocketMQLocalTransactionState.ROLLBACK;
        }
    }

    @Override
    public RocketMQLocalTransactionState checkLocalTransaction(Message msg) {
        String body = new String((byte[]) msg.getPayload(), StandardCharsets.UTF_8);
        String orderNo = extractOrderNo(body);
        log.info("[事务消息] Broker回查本地事务状态 orderNo={}", orderNo);

        PointsRechargeOrder order = orderMapper.findByOrderNo(orderNo);
        if (order == null) {
            log.warn("[事务消息] 回查: 订单不存在 orderNo={}", orderNo);
            return RocketMQLocalTransactionState.ROLLBACK;
        }

        if ("COMPLETED".equals(order.getStatus())) {
            log.info("[事务消息] 回查: 订单已完成 orderNo={}", orderNo);
            return RocketMQLocalTransactionState.COMMIT;
        }

        if ("PAID".equals(order.getStatus())) {
            log.info("[事务消息] 回查: 订单已支付, 提交消息 orderNo={}", orderNo);
            return RocketMQLocalTransactionState.COMMIT;
        }

        log.warn("[事务消息] 回查: 订单状态未知, 回滚消息 orderNo={} status={}", orderNo, order.getStatus());
        return RocketMQLocalTransactionState.ROLLBACK;
    }

    private String extractOrderNo(String body) {
        int start = body.indexOf("\"orderNo\":\"");
        if (start < 0) {
            return "";
        }
        start += 11;
        int end = body.indexOf("\"", start);
        return end > 0 ? body.substring(start, end) : "";
    }
}
