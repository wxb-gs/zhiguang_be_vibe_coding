package com.tongji.points.service.impl;

import com.tongji.common.exception.BusinessException;
import com.tongji.common.exception.ErrorCode;
import com.tongji.points.mapper.PointsAccountMapper;
import com.tongji.points.mapper.PointsRuleMapper;
import com.tongji.points.mapper.PointsTransactionMapper;
import com.tongji.points.model.PointsAccount;
import com.tongji.points.model.PointsRule;
import com.tongji.points.model.PointsTransaction;
import com.tongji.points.service.PointsBillingService;
import lombok.RequiredArgsConstructor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class PointsBillingServiceImpl implements PointsBillingService {

    private static final Logger log = LoggerFactory.getLogger(PointsBillingServiceImpl.class);

    private final PointsAccountMapper accountMapper;
    private final PointsRuleMapper ruleMapper;
    private final PointsTransactionMapper transactionMapper;
    private final RedissonClient redissonClient;

    @Override
    public boolean deduct(Long userId, String ruleCode, String bizId) {
        PointsRule rule = ruleMapper.findByRuleCode(ruleCode);
        if (rule == null || !rule.getIsActive()) {
            throw new BusinessException(ErrorCode.POINTS_RULE_NOT_FOUND);
        }

        String lockKey = "points:deduct:" + userId;
        RLock lock = redissonClient.getLock(lockKey);
        try {
            if (!lock.tryLock(5, 10, TimeUnit.SECONDS)) {
                throw new BusinessException(ErrorCode.INTERNAL_ERROR, "系统繁忙，请稍后重试");
            }

            if (rule.getDailyLimit() != null && rule.getDailyLimit() > 0) {
                String todayStart = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toString();
                int todayCount = transactionMapper.countTodayByUserAndBizType(userId, ruleCode, todayStart);
                if (todayCount >= rule.getDailyLimit()) {
                    throw new BusinessException(ErrorCode.POINTS_DAILY_LIMIT_REACHED);
                }
            }

            PointsAccount account = accountMapper.findByUserId(userId);
            if (account == null || account.getBalance() < rule.getPointsCost()) {
                throw new BusinessException(ErrorCode.INSUFFICIENT_POINTS);
            }

            int updated = accountMapper.deductPoints(userId, rule.getPointsCost(), account.getVersion());
            if (updated == 0) {
                throw new BusinessException(ErrorCode.INSUFFICIENT_POINTS);
            }

            PointsAccount afterAccount = accountMapper.findByUserId(userId);
            PointsTransaction tx = PointsTransaction.builder()
                    .userId(userId)
                    .changeType("SPEND")
                    .amount(-rule.getPointsCost())
                    .balanceAfter(afterAccount.getBalance())
                    .bizType(ruleCode)
                    .bizId(bizId)
                    .description(rule.getRuleName())
                    .build();
            transactionMapper.insert(tx);

            return true;
        } catch (BusinessException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "系统繁忙，请稍后重试");
        } catch (Exception e) {
            log.error("积分扣减失败 userId={} ruleCode={}", userId, ruleCode, e);
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "积分扣减异常");
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Override
    @Transactional
    public void refund(Long userId, String ruleCode, String bizId) {
        int exists = transactionMapper.existsByBizId(bizId, "SPEND");
        if (exists == 0) {
            return;
        }
        int refundExists = transactionMapper.existsByBizId(bizId, "REFUND");
        if (refundExists > 0) {
            return;
        }

        PointsRule rule = ruleMapper.findByRuleCode(ruleCode);
        if (rule == null) {
            return;
        }

        PointsAccount account = accountMapper.findByUserId(userId);
        if (account == null) {
            return;
        }

        accountMapper.addPoints(userId, rule.getPointsCost(), account.getVersion());

        PointsAccount afterAccount = accountMapper.findByUserId(userId);
        PointsTransaction tx = PointsTransaction.builder()
                .userId(userId)
                .changeType("REFUND")
                .amount(rule.getPointsCost())
                .balanceAfter(afterAccount.getBalance())
                .bizType(ruleCode)
                .bizId(bizId)
                .description("AI调用失败退回: " + rule.getRuleName())
                .build();
        transactionMapper.insert(tx);
    }
}
