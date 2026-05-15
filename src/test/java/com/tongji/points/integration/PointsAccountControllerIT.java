package com.tongji.points.integration;

import com.tongji.auth.token.JwtService;
import com.tongji.points.api.PointsAccountController;
import com.tongji.points.api.dto.PointsAccountResponse;
import com.tongji.points.api.dto.PointsTransactionResponse;
import com.tongji.points.service.PointsAccountService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(PointsAccountController.class)
class PointsAccountControllerIT {

    @Autowired private MockMvc mockMvc;

    @MockBean private PointsAccountService accountService;
    @MockBean private JwtService jwtService;

    // ==================== GET /api/v1/points/account ====================
    @Test
    void shouldReturnAccount() throws Exception {
        when(jwtService.extractUserId(any(Jwt.class))).thenReturn(1L);
        when(accountService.getAccount(1L)).thenReturn(new PointsAccountResponse(1L, 100));

        mockMvc.perform(get("/api/v1/points/account")
                        .with(jwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(1))
                .andExpect(jsonPath("$.balance").value(100));
    }

    @Test
    void shouldReturn401WithoutJwt() throws Exception {
        mockMvc.perform(get("/api/v1/points/account"))
                .andExpect(status().isUnauthorized());
    }

    // ==================== GET /api/v1/points/transactions ====================
    @Test
    void shouldReturnTransactions() throws Exception {
        when(jwtService.extractUserId(any(Jwt.class))).thenReturn(1L);
        when(accountService.getTransactions(1L, 0, 20)).thenReturn(List.of(
                PointsTransactionResponse.builder().id(1L).changeType("SPEND").amount(-1).build()));

        mockMvc.perform(get("/api/v1/points/transactions")
                        .param("offset", "0")
                        .param("limit", "20")
                        .with(jwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].changeType").value("SPEND"));
    }

    @Test
    void shouldUseDefaultPaginationWhenMissing() throws Exception {
        when(jwtService.extractUserId(any(Jwt.class))).thenReturn(1L);
        when(accountService.getTransactions(eq(1L), eq(0), eq(20))).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/points/transactions")
                        .with(jwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }
}
