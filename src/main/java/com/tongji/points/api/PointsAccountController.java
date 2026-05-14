package com.tongji.points.api;

import com.tongji.auth.token.JwtService;
import com.tongji.points.api.dto.PointsAccountResponse;
import com.tongji.points.api.dto.PointsTransactionResponse;
import com.tongji.points.service.PointsAccountService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/points")
@RequiredArgsConstructor
public class PointsAccountController {

    private final PointsAccountService accountService;
    private final JwtService jwtService;

    @GetMapping("/account")
    public ResponseEntity<PointsAccountResponse> getAccount(@AuthenticationPrincipal Jwt jwt) {
        long userId = jwtService.extractUserId(jwt);
        return ResponseEntity.ok(accountService.getAccount(userId));
    }

    @GetMapping("/transactions")
    public ResponseEntity<List<PointsTransactionResponse>> getTransactions(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "20") int limit) {
        long userId = jwtService.extractUserId(jwt);
        return ResponseEntity.ok(accountService.getTransactions(userId, offset, limit));
    }
}
