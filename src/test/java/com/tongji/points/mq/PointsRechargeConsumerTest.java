package com.tongji.points.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tongji.points.mapper.PointsAccountMapper;
import com.tongji.points.mapper.PointsRechargeOrderMapper;
import com.tongji.points.mapper.PointsTransactionMapper;
import com.tongji.points.model.PointsAccount;
import com.tongji.points.model.PointsRechargeOrder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.util.concurrent.TimeUnit;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PointsRechargeConsumerTest {

    @Mock private PointsRechargeOrderMapper orderMapper;
    @Mock private PointsAccountMapper accountMapper;
    @Mock private PointsTransactionMapper transactionMapper;
    @Mock private RedissonClient redissonClient;
    @Mock private RLock lock;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private PointsRechargeConsumer consumer;

    @BeforeEach
    void setUp() throws InterruptedException {
        consumer = new PointsRechargeConsumer(objectMapper, orderMapper, accountMapper, transactionMapper, redissonClient);
        lenient().when(redissonClient.getLock(anyString())).thenReturn(lock);
        lenient().when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        lenient().when(lock.isHeldByCurrentThread()).thenReturn(true);
    }

    // ==================== CON-01: 正常充值到账 ====================
    @Test
    void shouldCompleteRechargeWhenOrderPaid() throws Exception {
        PointsRechargeOrder order = PointsRechargeOrder.builder()
                .id(1L).orderNo("ORD-001").userId(1L).totalPoints(100)
                .status("PAID").build();
        PointsAccount account = PointsAccount.builder()
                .userId(1L).balance(50).version(0).build();
        PointsAccount afterAccount = PointsAccount.builder()
                .userId(1L).balance(150).version(1).build();

        when(orderMapper.findByOrderNo("ORD-001")).thenReturn(order);
        when(accountMapper.findByUserId(1L)).thenReturn(account);
        when(accountMapper.addPoints(1L, 100, 0)).thenReturn(1);
        when(accountMapper.findByUserId(1L)).thenReturn(account, afterAccount); // 2nd call after add
        when(transactionMapper.insert(any())).thenReturn(1);

        String msg = "{\"orderNo\": \"ORD-001\"}";
        consumer.onMessage(msg);

        verify(orderMapper).updateStatusAndMsg(eq(1L), eq("COMPLETED"), eq("SENT"));
    }

    // ==================== CON-02: 幂等 — 已 COMPLETED 跳过 ====================
    @Test
    void shouldSkipWhenAlreadyCompleted() throws Exception {
        when(orderMapper.findByOrderNo("ORD-002")).thenReturn(
                PointsRechargeOrder.builder().id(2L).orderNo("ORD-002").status("COMPLETED").build());

        consumer.onMessage("{\"orderNo\": \"ORD-002\"}");

        verify(accountMapper, never()).findByUserId(anyLong());
    }

    // ==================== CON-03: 订单不存在 → 直接返回 ====================
    @Test
    void shouldReturnWhenOrderNotFound() throws Exception {
        when(orderMapper.findByOrderNo("NONEXIST")).thenReturn(null);

        consumer.onMessage("{\"orderNo\": \"NONEXIST\"}");

        verify(accountMapper, never()).findByUserId(anyLong());
    }

    // ==================== CON-04: 订单状态非 PAID → 跳过 ====================
    @Test
    void shouldSkipWhenOrderNotPaid() throws Exception {
        when(orderMapper.findByOrderNo("ORD-003")).thenReturn(
                PointsRechargeOrder.builder().id(3L).orderNo("ORD-003").status("PAYING").build());

        consumer.onMessage("{\"orderNo\": \"ORD-003\"}");

        verify(accountMapper, never()).findByUserId(anyLong());
    }

    // ==================== CON-05: 账户不存在 → 自动创建 ====================
    @Test
    void shouldCreateAccountWhenNotExist() throws Exception {
        PointsRechargeOrder order = PointsRechargeOrder.builder()
                .id(4L).orderNo("ORD-004").userId(2L).totalPoints(50)
                .status("PAID").build();
        PointsAccount newAccount = PointsAccount.builder()
                .userId(2L).balance(0).version(0).build();
        PointsAccount afterAccount = PointsAccount.builder()
                .userId(2L).balance(50).version(1).build();

        when(orderMapper.findByOrderNo("ORD-004")).thenReturn(order);
        when(accountMapper.findByUserId(2L)).thenReturn(null);          // 不存在
        when(accountMapper.insert(any())).thenReturn(1);
        when(accountMapper.findByUserId(2L)).thenReturn(null, newAccount); // 创建后查到
        // Hmm, actually the code does:
        // account = accountMapper.findByUserId(order.getUserId());
        // if (account == null) { ... insert ...; account = accountMapper.findByUserId(order.getUserId()); }
        // This creates ambiguity. Let me re-read the code.
        // accountMapper.findByUserId is called:
        // 1st time (line 92): null → create account
        // 2nd time (line 101): returns newAccount
        // 3rd time (line 113): returns afterAccount
        when(accountMapper.findByUserId(2L)).thenReturn(null, newAccount, afterAccount);
        when(accountMapper.addPoints(2L, 50, 0)).thenReturn(1);
        when(transactionMapper.insert(any())).thenReturn(1);

        consumer.onMessage("{\"orderNo\": \"ORD-004\"}");

        verify(accountMapper).insert(any());
        verify(orderMapper).updateStatusAndMsg(eq(4L), eq("COMPLETED"), eq("SENT"));
    }

    // ==================== CON-06: 获取锁失败 → 直接返回 ====================
    @Test
    void shouldReturnWhenLockNotAcquired() throws Exception {
        when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(false);

        consumer.onMessage("{\"orderNo\": \"ORD-005\"}");

        verify(orderMapper, never()).findByOrderNo(anyString());
    }
}
