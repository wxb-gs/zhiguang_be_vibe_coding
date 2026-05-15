package com.tongji.points.interceptor;

import com.tongji.auth.token.JwtService;
import com.tongji.common.exception.BusinessException;
import com.tongji.common.exception.ErrorCode;
import com.tongji.points.annotation.ConsumePoints;
import com.tongji.points.service.PointsBillingService;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PointsBillingInterceptorTest {

    @Mock
    private PointsBillingService billingService;
    @Mock
    private JwtService jwtService;
    @Mock
    private ProceedingJoinPoint joinPoint;
    @Mock
    private Jwt jwt;

    @InjectMocks
    private PointsBillingInterceptor interceptor;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // ==================== INT-01: 目标方法执行成功：先deduct，执行方法，不refund ====================
    @Test
    void shouldDeductAndNotRefundWhenMethodSucceeds() throws Throwable {
        setupSecurityContext();
        ConsumePoints annotation = annotationWithRule("ai_chat");
        when(billingService.deduct(eq(1L), eq("ai_chat"), anyString())).thenReturn(true);
        when(joinPoint.proceed()).thenReturn("success");

        Object result = interceptor.intercept(joinPoint, annotation);

        assertThat(result).isEqualTo("success");
        verify(billingService).deduct(eq(1L), eq("ai_chat"), anyString());
        verify(billingService, never()).refund(anyLong(), anyString(), anyString());
    }

    // ==================== INT-02: 目标方法抛出异常：先deduct，执行方法，自动refund ====================
    @Test
    void shouldRefundWhenMethodThrows() throws Throwable {
        setupSecurityContext();
        ConsumePoints annotation = annotationWithRule("ai_describe_gen");
        when(billingService.deduct(eq(1L), eq("ai_describe_gen"), anyString())).thenReturn(true);
        when(joinPoint.proceed()).thenThrow(new RuntimeException("AI服务超时"));

        assertThatThrownBy(() -> interceptor.intercept(joinPoint, annotation))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("AI服务超时");

        verify(billingService).deduct(eq(1L), eq("ai_describe_gen"), anyString());
        verify(billingService).refund(eq(1L), eq("ai_describe_gen"), anyString());
    }

    // ==================== INT-03: deduct本身失败（余额不足）：抛异常，不执行目标方法，不refund ====================
    @Test
    void shouldNotProceedWhenDeductThrows() throws Throwable {
        setupSecurityContext();
        ConsumePoints annotation = annotationWithRule("ai_chat");
        when(billingService.deduct(eq(1L), eq("ai_chat"), anyString()))
                .thenThrow(new BusinessException(ErrorCode.INSUFFICIENT_POINTS));

        assertThatThrownBy(() -> interceptor.intercept(joinPoint, annotation))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INSUFFICIENT_POINTS);

        verify(joinPoint, never()).proceed();
        verify(billingService, never()).refund(anyLong(), anyString(), anyString());
    }

    // ==================== helper ====================

    private void setupSecurityContext() {
        when(jwtService.extractUserId(jwt)).thenReturn(1L);
        JwtAuthenticationToken auth = new JwtAuthenticationToken(jwt);
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private ConsumePoints annotationWithRule(String ruleCode) {
        return new ConsumePoints() {
            @Override
            public String value() { return ruleCode; }
            @Override
            public Class<? extends java.lang.annotation.Annotation> annotationType() { return ConsumePoints.class; }
        };
    }
}
