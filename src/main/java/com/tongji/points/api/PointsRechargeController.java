package com.tongji.points.api;

import com.tongji.auth.token.JwtService;
import com.tongji.points.api.dto.RechargeCallbackRequest;
import com.tongji.points.api.dto.RechargeOrderRequest;
import com.tongji.points.api.dto.RechargeOrderResponse;
import com.tongji.points.api.dto.RechargePlanListResponse;
import com.tongji.points.mapper.PointsRechargeOrderMapper;
import com.tongji.points.mapper.PointsRechargePlanMapper;
import com.tongji.points.model.PointsRechargeOrder;
import com.tongji.points.model.PointsRechargePlan;
import com.tongji.points.mq.PointsRechargeProducer;
import com.tongji.common.exception.BusinessException;
import com.tongji.common.exception.ErrorCode;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/points/recharge")
@RequiredArgsConstructor
public class PointsRechargeController {

    private final PointsRechargePlanMapper planMapper;
    private final PointsRechargeOrderMapper orderMapper;
    private final PointsRechargeProducer producer;
    private final JwtService jwtService;

    @GetMapping("/plans")
    public ResponseEntity<RechargePlanListResponse> getPlans() {
        List<PointsRechargePlan> plans = planMapper.findAllActive();
        List<RechargePlanListResponse.RechargePlanItem> items = plans.stream()
                .map(p -> RechargePlanListResponse.RechargePlanItem.builder()
                        .id(p.getId())
                        .planName(p.getPlanName())
                        .amountYuan(p.getAmountYuan())
                        .basePoints(p.getBasePoints())
                        .bonusPoints(p.getBonusPoints())
                        .totalPoints(p.getTotalPoints())
                        .build())
                .toList();
        return ResponseEntity.ok(RechargePlanListResponse.builder().plans(items).build());
    }

    @PostMapping("/create")
    public ResponseEntity<RechargeOrderResponse> createOrder(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody RechargeOrderRequest req) {
        long userId = jwtService.extractUserId(jwt);
        PointsRechargePlan plan = planMapper.findById(req.getPlanId());
        if (plan == null || !plan.getIsActive()) {
            throw new BusinessException(ErrorCode.RECHARGE_PLAN_NOT_FOUND);
        }

        String orderNo = "R" + Instant.now().toEpochMilli() + UUID.randomUUID().toString().substring(0, 6);

        PointsRechargeOrder order = PointsRechargeOrder.builder()
                .orderNo(orderNo)
                .userId(userId)
                .planId(plan.getId())
                .amountYuan(plan.getAmountYuan())
                .totalPoints(plan.getTotalPoints())
                .status("PAYING")
                .msgStatus("PENDING")
                .build();
        orderMapper.insert(order);

        String payUrl = "/api/v1/payment/mock?orderNo=" + orderNo;

        return ResponseEntity.ok(RechargeOrderResponse.builder()
                .id(order.getId())
                .orderNo(orderNo)
                .amountYuan(plan.getAmountYuan())
                .totalPoints(plan.getTotalPoints())
                .status("PAYING")
                .payUrl(payUrl)
                .build());
    }

    @PostMapping("/callback")
    public ResponseEntity<String> callback(@Valid @RequestBody RechargeCallbackRequest req) {
        PointsRechargeOrder order = orderMapper.findByOrderNo(req.getOrderNo());
        if (order == null) {
            throw new BusinessException(ErrorCode.RECHARGE_PLAN_NOT_FOUND);
        }
        if (!"PAYING".equals(order.getStatus())) {
            return ResponseEntity.ok("ok");
        }
        if (Boolean.TRUE.equals(req.getSuccess())) {
            boolean sent = producer.sendRechargeMessageInTransaction(req.getOrderNo());
            if (!sent) {
                return ResponseEntity.ok("fail: 消息发送失败，请重试");
            }
        } else {
            orderMapper.updateStatusAndMsg(order.getId(), "FAILED", "PENDING");
        }
        return ResponseEntity.ok("ok");
    }
}
