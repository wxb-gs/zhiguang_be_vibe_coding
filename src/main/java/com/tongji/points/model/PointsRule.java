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
public class PointsRule {
    private Long id;
    private String ruleCode;
    private String ruleName;
    private Integer pointsCost;
    private Integer dailyLimit;
    private Boolean isActive;
    private Instant createdAt;
    private Instant updatedAt;
}
