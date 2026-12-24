package com.ssafy.sobok.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.ssafy.sobok.dto.ApiResponse;
import com.ssafy.sobok.dto.GoalPerformanceDtos.Performance;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.DashboardService;
import com.ssafy.sobok.service.GoalPerformanceService;
import io.swagger.v3.oas.annotations.Operation;

@RestController
public class GoalPerformanceController {
    private final GoalPerformanceService reports;
    private final DashboardService dashboard;

    public GoalPerformanceController(GoalPerformanceService reports, DashboardService dashboard) {
        this.reports = reports;
        this.dashboard = dashboard;
    }

    @Operation(summary = "절약 목표 성과 분석", description = "[F312] 선택 월까지 12개월의 목표 달성 여부와 추이를 조회합니다.")
    @GetMapping("/api/goals/performance")
    public ResponseEntity<ApiResponse<Performance>> monthly(
            @AuthenticationPrincipal SobokPrincipal principal, @RequestParam int year, @RequestParam int month) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok("절약 목표 성과 조회 완료",
                reports.analyze(principal.getUserId(), dashboard.month(year, month))));
    }
}
