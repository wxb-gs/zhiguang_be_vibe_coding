package com.tongji.points.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PointsTransaction {
    private Long id;
    private Long userId;
    private String changeType;
    private Integer amount;
    private Integer balanceAfter;
    private String bizType;
    private String bizId;
    private String description;
    private Instant createdAt;
}
