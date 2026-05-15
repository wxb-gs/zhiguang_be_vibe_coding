package com.tongji.points.service;

import com.tongji.points.api.dto.PointsAccountResponse;
import com.tongji.points.api.dto.PointsTransactionResponse;
import com.tongji.points.mapper.PointsAccountMapper;
import com.tongji.points.mapper.PointsTransactionMapper;
import com.tongji.points.model.PointsAccount;
import com.tongji.points.model.PointsTransaction;
import com.tongji.points.service.impl.PointsAccountServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PointsAccountServiceTest {

    @Mock
    private PointsAccountMapper accountMapper;
    @Mock
    private PointsTransactionMapper transactionMapper;

    @InjectMocks
    private PointsAccountServiceImpl accountService;

    // ==================== ACCT-01: 用户有账户，有余额 ====================
    @Test
    void shouldReturnAccountWhenExists() {
        when(accountMapper.findByUserId(1L)).thenReturn(
                PointsAccount.builder().userId(1L).balance(100).build());

        PointsAccountResponse resp = accountService.getAccount(1L);

        assertThat(resp.getUserId()).isEqualTo(1L);
        assertThat(resp.getBalance()).isEqualTo(100);
    }

    // ==================== ACCT-02: 用户无账户 -> 返回零余额 ====================
    @Test
    void shouldReturnZeroBalanceWhenNoAccount() {
        when(accountMapper.findByUserId(999L)).thenReturn(null);

        PointsAccountResponse resp = accountService.getAccount(999L);

        assertThat(resp.getUserId()).isEqualTo(999L);
        assertThat(resp.getBalance()).isEqualTo(0);
    }

    // ==================== TXN-01: 有流水记录 ====================
    @Test
    void shouldReturnTransactionsWhenExist() {
        when(transactionMapper.findByUserId(1L, 0, 20)).thenReturn(List.of(
                PointsTransaction.builder()
                        .id(1L).userId(1L).changeType("RECHARGE")
                        .amount(100).balanceAfter(100)
                        .bizType("RECHARGE").description("充值到账")
                        .createdAt(Instant.now()).build()));

        List<PointsTransactionResponse> resp = accountService.getTransactions(1L, 0, 20);

        assertThat(resp).hasSize(1);
        assertThat(resp.get(0).getChangeType()).isEqualTo("RECHARGE");
        assertThat(resp.get(0).getAmount()).isEqualTo(100);
    }

    // ==================== TXN-02: 无流水记录 ====================
    @Test
    void shouldReturnEmptyListWhenNoTransactions() {
        when(transactionMapper.findByUserId(anyLong(), anyInt(), anyInt()))
                .thenReturn(List.of());

        List<PointsTransactionResponse> resp = accountService.getTransactions(999L, 0, 20);

        assertThat(resp).isEmpty();
    }
}
