package com.tongji.points.service.impl;

import com.tongji.points.api.dto.PointsAccountResponse;
import com.tongji.points.api.dto.PointsTransactionResponse;
import com.tongji.points.mapper.PointsAccountMapper;
import com.tongji.points.mapper.PointsTransactionMapper;
import com.tongji.points.model.PointsAccount;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.tongji.points.service.PointsAccountService;
import java.util.List;

@Service
@RequiredArgsConstructor
public class PointsAccountServiceImpl implements PointsAccountService {

    private final PointsAccountMapper accountMapper;
    private final PointsTransactionMapper transactionMapper;

    @Override
    @Transactional(readOnly = true)
    public PointsAccountResponse getAccount(Long userId) {
        PointsAccount account = accountMapper.findByUserId(userId);
        if (account == null) {
            return new PointsAccountResponse(userId, 0);
        }
        return new PointsAccountResponse(account.getUserId(), account.getBalance());
    }

    @Override
    @Transactional(readOnly = true)
    public List<PointsTransactionResponse> getTransactions(Long userId, int offset, int limit) {
        return transactionMapper.findByUserId(userId, offset, limit)
                .stream()
                .map(tx -> PointsTransactionResponse.builder()
                        .id(tx.getId())
                        .changeType(tx.getChangeType())
                        .amount(tx.getAmount())
                        .balanceAfter(tx.getBalanceAfter())
                        .bizType(tx.getBizType())
                        .description(tx.getDescription())
                        .createdAt(tx.getCreatedAt())
                        .build())
                .toList();
    }
}
