package com.tongji.points.service;

import com.tongji.common.exception.BusinessException;
import com.tongji.common.exception.ErrorCode;
import com.tongji.points.mapper.PointsAccountMapper;
import com.tongji.points.mapper.PointsRuleMapper;
import com.tongji.points.mapper.PointsTransactionMapper;
import com.tongji.points.model.PointsAccount;
import com.tongji.points.model.PointsRule;
import com.tongji.points.service.impl.PointsBillingServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PointsBillingServiceTest {

    @Mock
    private PointsAccountMapper accountMapper;
    @Mock
    private PointsRuleMapper ruleMapper;
    @Mock
    private PointsTransactionMapper transactionMapper;
    @Mock
    private RedissonClient redissonClient;
    @Mock
    private RLock lock;

    @InjectMocks
    private PointsBillingServiceImpl billingService;

    // ==================== deduct 正常扣减 ====================

    // DED-01: 正常扣减1积分
    @Test
    void shouldDeductSuccessfully() throws InterruptedException {
        when(ruleMapper.findByRuleCode("ai_describe_gen")).thenReturn(
                rule("ai_describe_gen", "AI生成描述", 1, 100, true));
        when(redissonClient.getLock("points:deduct:1")).thenReturn(lock);
        when(lock.tryLock(5, 10, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(transactionMapper.countTodayByUserAndBizType(eq(1L), eq("ai_describe_gen"), anyString())).thenReturn(0);
        when(accountMapper.findByUserId(1L)).thenReturn(
                PointsAccount.builder().userId(1L).balance(100).version(0).build(),
                PointsAccount.builder().userId(1L).balance(99).version(1).build());
        when(accountMapper.deductPoints(1L, 1, 0)).thenReturn(1);

        boolean result = billingService.deduct(1L, "ai_describe_gen", "biz-001");

        assertThat(result).isTrue();
        verify(transactionMapper).insert(argThat(tx ->
                "SPEND".equals(tx.getChangeType()) && tx.getAmount() == -1));
        verify(lock).unlock();
    }

    // DED-02: 扣减后余额恰好为0
    @Test
    void shouldDeductToZero() throws InterruptedException {
        when(ruleMapper.findByRuleCode("ai_chat")).thenReturn(
                rule("ai_chat", "AI对话", 2, 0, true));
        when(redissonClient.getLock("points:deduct:1")).thenReturn(lock);
        when(lock.tryLock(5, 10, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(accountMapper.findByUserId(1L)).thenReturn(
                PointsAccount.builder().userId(1L).balance(2).version(0).build(),
                PointsAccount.builder().userId(1L).balance(0).version(1).build());
        when(accountMapper.deductPoints(1L, 2, 0)).thenReturn(1);

        boolean result = billingService.deduct(1L, "ai_chat", "biz-002");

        assertThat(result).isTrue();
        verify(transactionMapper).insert(argThat(tx ->
                "SPEND".equals(tx.getChangeType()) && tx.getBalanceAfter() == 0));
    }

    // ==================== deduct 规则校验 ====================

    // DED-03: 规则不存在
    @Test
    void shouldThrowWhenRuleNotFound() {
        when(ruleMapper.findByRuleCode("nonexistent")).thenReturn(null);

        assertThatThrownBy(() -> billingService.deduct(1L, "nonexistent", "biz-003"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.POINTS_RULE_NOT_FOUND);
    }

    // DED-04: 规则已禁用
    @Test
    void shouldThrowWhenRuleDisabled() {
        when(ruleMapper.findByRuleCode("disabled_rule")).thenReturn(
                rule("disabled_rule", "已禁用规则", 5, null, false));

        assertThatThrownBy(() -> billingService.deduct(1L, "disabled_rule", "biz-004"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.POINTS_RULE_NOT_FOUND);
    }

    // ==================== deduct 余额不足 ====================

    // DED-05: 余额不足
    @Test
    void shouldThrowWhenBalanceZero() throws InterruptedException {
        when(ruleMapper.findByRuleCode("ai_chat")).thenReturn(
                rule("ai_chat", "AI对话", 2, 0, true));
        when(redissonClient.getLock("points:deduct:1")).thenReturn(lock);
        when(lock.tryLock(5, 10, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(accountMapper.findByUserId(1L)).thenReturn(
                PointsAccount.builder().userId(1L).balance(0).version(0).build());

        assertThatThrownBy(() -> billingService.deduct(1L, "ai_chat", "biz-005"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INSUFFICIENT_POINTS);
        verify(lock).unlock();
    }

    // DED-06: 余额比扣减额少1
    @Test
    void shouldThrowWhenBalanceInsufficient() throws InterruptedException {
        when(ruleMapper.findByRuleCode("ai_chat")).thenReturn(
                rule("ai_chat", "AI对话", 2, 0, true));
        when(redissonClient.getLock("points:deduct:1")).thenReturn(lock);
        when(lock.tryLock(5, 10, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(accountMapper.findByUserId(1L)).thenReturn(
                PointsAccount.builder().userId(1L).balance(1).version(0).build());

        assertThatThrownBy(() -> billingService.deduct(1L, "ai_chat", "biz-006"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INSUFFICIENT_POINTS);
    }

    // ==================== deduct 每日限额 ====================

    // DED-07: 当日已消费N-1次，再消费一次成功
    @Test
    void shouldSucceedWhenOneBelowDailyLimit() throws InterruptedException {
        when(ruleMapper.findByRuleCode("ai_describe_gen")).thenReturn(
                rule("ai_describe_gen", "AI生成描述", 1, 100, true));
        when(redissonClient.getLock("points:deduct:1")).thenReturn(lock);
        when(lock.tryLock(5, 10, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(transactionMapper.countTodayByUserAndBizType(eq(1L), eq("ai_describe_gen"), anyString())).thenReturn(99);
        when(accountMapper.findByUserId(1L)).thenReturn(
                PointsAccount.builder().userId(1L).balance(100).version(0).build(),
                PointsAccount.builder().userId(1L).balance(99).version(1).build());
        when(accountMapper.deductPoints(1L, 1, 0)).thenReturn(1);

        boolean result = billingService.deduct(1L, "ai_describe_gen", "biz-007");

        assertThat(result).isTrue();
        verify(lock).unlock();
    }

    // DED-08: 当日已达上限
    @Test
    void shouldThrowWhenDailyLimitReached() throws InterruptedException {
        when(ruleMapper.findByRuleCode("ai_describe_gen")).thenReturn(
                rule("ai_describe_gen", "AI生成描述", 1, 100, true));
        when(redissonClient.getLock("points:deduct:1")).thenReturn(lock);
        when(lock.tryLock(5, 10, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(transactionMapper.countTodayByUserAndBizType(eq(1L), eq("ai_describe_gen"), anyString())).thenReturn(100);

        assertThatThrownBy(() -> billingService.deduct(1L, "ai_describe_gen", "biz-008"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.POINTS_DAILY_LIMIT_REACHED);
        verify(lock).unlock();
    }

    // DED-09: 无每日限制的规则（dailyLimit=null），消费多次都能成功
    @Test
    void shouldSucceedWhenNoDailyLimit() throws InterruptedException {
        when(ruleMapper.findByRuleCode("ai_chat")).thenReturn(
                rule("ai_chat", "AI对话", 2, null, true));
        when(redissonClient.getLock("points:deduct:1")).thenReturn(lock);
        when(lock.tryLock(5, 10, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(accountMapper.findByUserId(1L)).thenReturn(
                PointsAccount.builder().userId(1L).balance(100).version(0).build(),
                PointsAccount.builder().userId(1L).balance(98).version(1).build());
        when(accountMapper.deductPoints(1L, 2, 0)).thenReturn(1);

        // 每日限制为 null，不触发日限检查
        boolean result = billingService.deduct(1L, "ai_chat", "biz-009");

        assertThat(result).isTrue();
        verify(transactionMapper, never()).countTodayByUserAndBizType(anyLong(), anyString(), anyString());
    }

    // ==================== deduct 乐观锁并发 ====================

    // DED-10: 乐观锁冲突 -> updated=0 -> 抛异常
    @Test
    void shouldThrowWhenOptimisticLockConflict() throws InterruptedException {
        when(ruleMapper.findByRuleCode("ai_chat")).thenReturn(
                rule("ai_chat", "AI对话", 2, 0, true));
        when(redissonClient.getLock("points:deduct:1")).thenReturn(lock);
        when(lock.tryLock(5, 10, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(accountMapper.findByUserId(1L)).thenReturn(
                PointsAccount.builder().userId(1L).balance(100).version(0).build());
        when(accountMapper.deductPoints(1L, 2, 0)).thenReturn(0); // 乐观锁失败

        assertThatThrownBy(() -> billingService.deduct(1L, "ai_chat", "biz-010"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INSUFFICIENT_POINTS);
        verify(lock).unlock();
    }

    // ==================== refund 退还 ====================

    // REF-01: 正常退还
    @Test
    void shouldRefundSuccessfully() {
        when(transactionMapper.existsByBizId("biz-001", "SPEND")).thenReturn(1);
        when(transactionMapper.existsByBizId("biz-001", "REFUND")).thenReturn(0);
        when(ruleMapper.findByRuleCode("ai_describe_gen")).thenReturn(
                rule("ai_describe_gen", "AI生成描述", 1, null, true));
        when(accountMapper.findByUserId(1L)).thenReturn(
                PointsAccount.builder().userId(1L).balance(90).version(0).build(),
                PointsAccount.builder().userId(1L).balance(91).version(1).build());

        billingService.refund(1L, "ai_describe_gen", "biz-001");

        verify(accountMapper).addPoints(1L, 1, 0);
        verify(transactionMapper).insert(argThat(tx ->
                "REFUND".equals(tx.getChangeType()) && tx.getAmount() == 1));
    }

    // REF-02: 重复退款（幂等）
    @Test
    void shouldSkipDuplicateRefund() {
        when(transactionMapper.existsByBizId("biz-001", "SPEND")).thenReturn(1);
        when(transactionMapper.existsByBizId("biz-001", "REFUND")).thenReturn(1); // 已退过

        billingService.refund(1L, "ai_describe_gen", "biz-001");

        verify(accountMapper, never()).addPoints(anyLong(), anyInt(), anyInt());
        verify(transactionMapper, never()).insert(any());
    }

    // REF-03: 原始SPEND流水不存在
    @Test
    void shouldSkipWhenNoOriginalSpend() {
        when(transactionMapper.existsByBizId("biz-999", "SPEND")).thenReturn(0);

        billingService.refund(1L, "ai_describe_gen", "biz-999");

        verify(ruleMapper, never()).findByRuleCode(anyString());
        verify(accountMapper, never()).addPoints(anyLong(), anyInt(), anyInt());
    }

    // ==================== helper ====================

    private static PointsRule rule(String code, String name, int cost, Integer dailyLimit, boolean active) {
        return PointsRule.builder()
                .id(1L).ruleCode(code).ruleName(name)
                .pointsCost(cost).dailyLimit(dailyLimit).isActive(active)
                .build();
    }
}
