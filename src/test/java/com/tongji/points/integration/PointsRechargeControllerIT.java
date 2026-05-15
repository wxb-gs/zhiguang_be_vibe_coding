package com.tongji.points.integration;

import com.tongji.auth.token.JwtService;
import com.tongji.points.api.PointsRechargeController;
import com.tongji.points.mapper.PointsRechargeOrderMapper;
import com.tongji.points.mapper.PointsRechargePlanMapper;
import com.tongji.points.model.PointsRechargeOrder;
import com.tongji.points.model.PointsRechargePlan;
import com.tongji.points.mq.PointsRechargeProducer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(PointsRechargeController.class)
class PointsRechargeControllerIT {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private PointsRechargePlanMapper planMapper;
    @MockBean private PointsRechargeOrderMapper orderMapper;
    @MockBean private PointsRechargeProducer producer;
    @MockBean private JwtService jwtService;

    // ==================== GET /api/v1/points/recharge/plans (需认证) ====================
    @Test
    @WithMockUser
    void shouldReturnActivePlans() throws Exception {
        when(planMapper.findAllActive()).thenReturn(List.of(
                plan(1L, "100积分", BigDecimal.TEN, 100, 0)));

        mockMvc.perform(get("/api/v1/points/recharge/plans"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plans[0].planName").value("100积分"))
                .andExpect(jsonPath("$.plans[0].totalPoints").value(100));
    }

    @Test
    @WithMockUser
    void shouldReturnEmptyPlansList() throws Exception {
        when(planMapper.findAllActive()).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/points/recharge/plans"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plans").isArray());
    }

    // ==================== POST /api/v1/points/recharge/create (需JWT) ====================
    @Test
    void shouldCreateOrder() throws Exception {
        when(jwtService.extractUserId(any(Jwt.class))).thenReturn(1L);
        when(planMapper.findById(1L)).thenReturn(plan(1L, "100积分", BigDecimal.TEN, 100, 0));

        mockMvc.perform(post("/api/v1/points/recharge/create")
                        .with(jwt()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\": 1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAYING"))
                .andExpect(jsonPath("$.orderNo").isString())
                .andExpect(jsonPath("$.payUrl").value(org.hamcrest.Matchers.containsString("/api/v1/payment/mock?orderNo=")));
    }

    @Test
    void shouldReturn400WhenPlanIdMissing() throws Exception {
        when(jwtService.extractUserId(any(Jwt.class))).thenReturn(1L);

        mockMvc.perform(post("/api/v1/points/recharge/create")
                        .with(jwt()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturn401WithoutJwt() throws Exception {
        mockMvc.perform(post("/api/v1/points/recharge/create")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\": 1}"))
                .andExpect(status().isUnauthorized());
    }

    // ==================== POST /api/v1/points/recharge/callback (公开) ====================
    @Test
    @WithMockUser
    void shouldHandleCallbackSuccess() throws Exception {
        when(orderMapper.findByOrderNo("ORD-001")).thenReturn(
                PointsRechargeOrder.builder().id(1L).orderNo("ORD-001").status("PAYING").build());
        when(producer.sendRechargeMessageInTransaction("ORD-001")).thenReturn(true);

        mockMvc.perform(post("/api/v1/points/recharge/callback")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderNo\": \"ORD-001\", \"success\": true}"))
                .andExpect(status().isOk())
                .andExpect(content().string("ok"));
    }

    @Test
    @WithMockUser
    void shouldHandleCallbackFail() throws Exception {
        when(orderMapper.findByOrderNo("ORD-002")).thenReturn(
                PointsRechargeOrder.builder().id(2L).orderNo("ORD-002").status("PAYING").build());

        mockMvc.perform(post("/api/v1/points/recharge/callback")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderNo\": \"ORD-002\", \"success\": false}"))
                .andExpect(status().isOk())
                .andExpect(content().string("ok"));
    }

    // ==================== helper ====================
    private static PointsRechargePlan plan(Long id, String name, BigDecimal amount, int base, int bonus) {
        return PointsRechargePlan.builder()
                .id(id).planName(name).amountYuan(amount)
                .basePoints(base).bonusPoints(bonus).isActive(true).build();
    }
}
