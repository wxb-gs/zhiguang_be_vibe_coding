package com.tongji.points.api.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class PointsAccountResponse {
    private Long userId;
    private Integer balance;
}
