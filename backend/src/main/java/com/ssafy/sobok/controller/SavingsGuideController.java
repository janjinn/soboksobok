package com.ssafy.sobok.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.ssafy.sobok.dto.ApiResponse;
import com.ssafy.sobok.dto.SavingsGuideDtos.Guide;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.DashboardService;
import com.ssafy.sobok.service.SavingsGuideService;
import io.swagger.v3.oas.annotations.Operation;

@RestController
public class SavingsGuideController {
    private final SavingsGuideService savings;
    private final DashboardService dashboard;

    public SavingsGuideController(SavingsGuideService savings, DashboardService dashboard) {
        this.savings = savings;
        this.dashboard = dashboard;
    }

    @Operation(summary = "월 목표 기반 절약 가이드", description = "[F305, F306, F307] 규칙 기반 필요 금액, 우선순위, 권장 절약액 및 부족분")
    @GetMapping("/api/savings/guide")
    public ResponseEntity<ApiResponse<Guide>> guide(
            @AuthenticationPrincipal SobokPrincipal principal, @RequestParam int year, @RequestParam int month) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok("절약 가이드 조회 완료",
                savings.guide(principal.getUserId(), dashboard.month(year, month))));
    }
}
