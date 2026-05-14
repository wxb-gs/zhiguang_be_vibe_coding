package com.tongji.points.service;

public interface PointsBillingService {

    boolean deduct(Long userId, String ruleCode, String bizId);

    void refund(Long userId, String ruleCode, String bizId);
}
