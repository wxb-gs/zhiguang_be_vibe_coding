package com.tongji.points.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RechargePlanListResponse {
    private List<RechargePlanItem> plans;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RechargePlanItem {
        private Long id;
        private String planName;
        private BigDecimal amountYuan;
        private Integer basePoints;
        private Integer bonusPoints;
        private Integer totalPoints;
    }
}
