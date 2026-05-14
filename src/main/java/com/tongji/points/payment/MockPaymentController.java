package com.tongji.points.payment;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/payment")
@RequiredArgsConstructor
public class MockPaymentController {

    private final MockPaymentService paymentService;

    @PostMapping("/mock")
    public ResponseEntity<Map<String, Object>> mockPay(@RequestParam String orderNo) {
        MockPaymentService.PaymentResult result = paymentService.pay(orderNo);
        return ResponseEntity.ok(Map.of(
                "success", result.success(),
                "orderNo", result.orderNo(),
                "message", result.message(),
                "amount", result.amount() != null ? result.amount().toString() : ""
        ));
    }
}
