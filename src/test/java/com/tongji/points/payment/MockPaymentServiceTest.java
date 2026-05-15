package com.tongji.points.payment;

import com.tongji.points.mapper.PointsRechargeOrderMapper;
import com.tongji.points.model.PointsRechargeOrder;
import com.tongji.points.mq.PointsRechargeProducer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MockPaymentServiceTest {

    @Mock
    private PointsRechargeOrderMapper orderMapper;
    @Mock
    private PointsRechargeProducer producer;

    @InjectMocks
    private MockPaymentService paymentService;

    // ==================== PAY-01: 正常支付 ====================
    @Test
    void shouldPaySuccessfully() {
        when(orderMapper.findByOrderNo("ORD-001")).thenReturn(
                PointsRechargeOrder.builder().orderNo("ORD-001")
                        .amountYuan(BigDecimal.valueOf(10)).status("PAYING").build());
        when(producer.sendRechargeMessageInTransaction("ORD-001")).thenReturn(true);

        MockPaymentService.PaymentResult result = paymentService.pay("ORD-001");

        assertThat(result.success()).isTrue();
        assertThat(result.message()).isEqualTo("支付成功");
        assertThat(result.amount()).isEqualByComparingTo(BigDecimal.valueOf(10));
        verify(producer).sendRechargeMessageInTransaction("ORD-001");
    }

    // ==================== PAY-02: 订单不存在 ====================
    @Test
    void shouldFailWhenOrderNotFound() {
        when(orderMapper.findByOrderNo("ORD-999")).thenReturn(null);

        MockPaymentService.PaymentResult result = paymentService.pay("ORD-999");

        assertThat(result.success()).isFalse();
        assertThat(result.message()).contains("订单不存在");
        verify(producer, never()).sendRechargeMessageInTransaction(anyString());
    }

    // ==================== PAY-03: 订单已支付（状态非PAYING） ====================
    @Test
    void shouldFailWhenOrderAlreadyPaid() {
        when(orderMapper.findByOrderNo("ORD-002")).thenReturn(
                PointsRechargeOrder.builder().orderNo("ORD-002")
                        .status("PAID").build());

        MockPaymentService.PaymentResult result = paymentService.pay("ORD-002");

        assertThat(result.success()).isFalse();
        assertThat(result.message()).contains("订单状态异常");
        verify(producer, never()).sendRechargeMessageInTransaction(anyString());
    }

    // ==================== 事务消息发送失败 ====================
    @Test
    void shouldFailWhenTransactionMessageFails() {
        when(orderMapper.findByOrderNo("ORD-003")).thenReturn(
                PointsRechargeOrder.builder().orderNo("ORD-003")
                        .amountYuan(BigDecimal.valueOf(50)).status("PAYING").build());
        when(producer.sendRechargeMessageInTransaction("ORD-003")).thenReturn(false);

        MockPaymentService.PaymentResult result = paymentService.pay("ORD-003");

        assertThat(result.success()).isFalse();
        assertThat(result.message()).contains("支付处理异常");
    }
}
