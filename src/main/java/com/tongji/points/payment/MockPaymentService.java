package com.tongji.points.payment;

import com.tongji.points.mapper.PointsRechargeOrderMapper;
import com.tongji.points.model.PointsRechargeOrder;
import com.tongji.points.mq.PointsRechargeProducer;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class MockPaymentService {

    private static final Logger log = LoggerFactory.getLogger(MockPaymentService.class);

    private final PointsRechargeOrderMapper orderMapper;
    private final PointsRechargeProducer producer;

    public PaymentResult pay(String orderNo) {
        PointsRechargeOrder order = orderMapper.findByOrderNo(orderNo);
        if (order == null) {
            return PaymentResult.fail(orderNo, "订单不存在");
        }
        if (!"PAYING".equals(order.getStatus())) {
            return PaymentResult.fail(orderNo, "订单状态异常: " + order.getStatus());
        }

        log.info("[模拟支付网关] 开始处理支付 orderNo={} amount={}", orderNo, order.getAmountYuan());

        try {
            Thread.sleep(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        log.info("[模拟支付网关] 支付成功, 发送事务消息 orderNo={}", orderNo);

        boolean sent = producer.sendRechargeMessageInTransaction(orderNo);
        if (!sent) {
            log.error("[模拟支付网关] 事务消息发送失败 orderNo={}", orderNo);
            return PaymentResult.fail(orderNo, "支付处理异常，请重试");
        }

        return PaymentResult.success(orderNo, order.getAmountYuan());
    }

    public record PaymentResult(boolean success, String orderNo, String message, java.math.BigDecimal amount) {
        public static PaymentResult success(String orderNo, java.math.BigDecimal amount) {
            return new PaymentResult(true, orderNo, "支付成功", amount);
        }

        public static PaymentResult fail(String orderNo, String message) {
            return new PaymentResult(false, orderNo, message, null);
        }
    }
}
