package com.ssafy.sobok.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.ssafy.sobok.dto.ApiResponse;
import com.ssafy.sobok.dto.MonthlyReportDtos.MonthlyReport;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.DashboardService;
import com.ssafy.sobok.service.MonthlyReportService;
import io.swagger.v3.oas.annotations.Operation;

@RestController
public class MonthlyReportController {
    private final MonthlyReportService reports;
    private final DashboardService dashboard;

    public MonthlyReportController(MonthlyReportService reports, DashboardService dashboard) {
        this.reports = reports;
        this.dashboard = dashboard;
    }

    @Operation(summary = "월별 맞춤형 소비 리포트", description = "[F308, F309] 소비 패턴, 월 목표, 규칙 기반 절약 가이드를 함께 조회합니다.")
    @GetMapping("/api/reports/monthly")
    public ResponseEntity<ApiResponse<MonthlyReport>> monthly(
            @AuthenticationPrincipal SobokPrincipal principal, @RequestParam int year, @RequestParam int month) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok("월별 소비 리포트 조회 완료",
                reports.report(principal.getUserId(), dashboard.month(year, month))));
    }
}
