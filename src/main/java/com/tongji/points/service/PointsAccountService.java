package com.tongji.points.service;

import com.tongji.points.api.dto.PointsAccountResponse;
import com.tongji.points.api.dto.PointsTransactionResponse;

import java.util.List;

public interface PointsAccountService {

    PointsAccountResponse getAccount(Long userId);

    List<PointsTransactionResponse> getTransactions(Long userId, int offset, int limit);
}
