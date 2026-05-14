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
public class PointsAccount {
    private Long id;
    private Long userId;
    private Integer balance;
    private Integer totalRecharged;
    private Integer totalSpent;
    private Integer version;
    private Instant createdAt;
    private Instant updatedAt;
}
