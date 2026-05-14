package com.tongji.points.interceptor;

import com.tongji.auth.token.JwtService;
import com.tongji.points.annotation.ConsumePoints;
import com.tongji.points.service.PointsBillingService;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Aspect
@Component
@Order(100)
@RequiredArgsConstructor
public class PointsBillingInterceptor {

    private static final Logger log = LoggerFactory.getLogger(PointsBillingInterceptor.class);

    private final PointsBillingService billingService;
    private final JwtService jwtService;

    @Around("@annotation(consumePoints)")
    public Object intercept(ProceedingJoinPoint joinPoint, ConsumePoints consumePoints) throws Throwable {
        String ruleCode = consumePoints.value();
        String bizId = UUID.randomUUID().toString();
        Long userId = extractUserId();

        billingService.deduct(userId, ruleCode, bizId);

        try {
            Object result = joinPoint.proceed();
            return result;
        } catch (Throwable e) {
            log.warn("AI调用失败, 回滚积分 bizId={} ruleCode={}", bizId, ruleCode);
            billingService.refund(userId, ruleCode, bizId);
            throw e;
        }
    }

    private Long extractUserId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwtAuth) {
            return jwtService.extractUserId(jwtAuth.getToken());
        }
        throw new RuntimeException("无法获取当前用户ID");
    }
}
