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
public class PointsRechargePlan {
    private Long id;
    private String planName;
    private BigDecimal amountYuan;
    private Integer basePoints;
    private Integer bonusPoints;
    private Integer sortOrder;
    private Boolean isActive;
    private Instant createdAt;
    private Instant updatedAt;

    public Integer getTotalPoints() {
        return basePoints + (bonusPoints != null ? bonusPoints : 0);
    }
}
