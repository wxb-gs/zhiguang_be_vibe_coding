package com.tongji.points.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PointsTransactionResponse {
    private Long id;
    private String changeType;
    private Integer amount;
    private Integer balanceAfter;
    private String bizType;
    private String description;
    private Instant createdAt;
}
