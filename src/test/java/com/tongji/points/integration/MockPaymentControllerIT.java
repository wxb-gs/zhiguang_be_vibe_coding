package com.tongji.points.integration;

import com.tongji.points.payment.MockPaymentController;
import com.tongji.points.payment.MockPaymentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(MockPaymentController.class)
@WithMockUser
class MockPaymentControllerIT {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private MockPaymentService paymentService;

    // ==================== POST /api/v1/payment/mock?orderNo=...
    // ====================
    @Test
    void shouldReturnSuccessWhenPaymentOk() throws Exception {
        when(paymentService.pay("ORD-001")).thenReturn(
                MockPaymentService.PaymentResult.success("ORD-001", BigDecimal.TEN));

        mockMvc.perform(post("/api/v1/payment/mock")
                .with(csrf())
                .param("orderNo", "ORD-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.orderNo").value("ORD-001"))
                .andExpect(jsonPath("$.message").value("支付成功"));
    }

    @Test
    void shouldReturnFailWhenPaymentFails() throws Exception {
        when(paymentService.pay("ORD-999")).thenReturn(
                MockPaymentService.PaymentResult.fail("ORD-999", "订单不存在"));

        mockMvc.perform(post("/api/v1/payment/mock")
                .with(csrf())
                .param("orderNo", "ORD-999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("订单不存在"));
    }
}
