package com.tongji.points.api.dto;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class RechargeOrderRequest {
    @NotNull(message = "套餐ID不能为空")
    private Long planId;
}
