package com.tongji.points.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PointsRechargeOrder {
    private Long id;
    private String orderNo;
    private Long userId;
    private Long planId;
    private BigDecimal amountYuan;
    private Integer totalPoints;
    private String status;
    private String msgStatus;
    private Instant payTime;
    private Instant createdAt;
    private Instant updatedAt;
}
