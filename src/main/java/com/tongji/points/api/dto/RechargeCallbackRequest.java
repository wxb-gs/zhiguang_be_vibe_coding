package com.tongji.points.api.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class RechargeCallbackRequest {
    @NotBlank(message = "订单号不能为空")
    private String orderNo;

    private Boolean success;
}
