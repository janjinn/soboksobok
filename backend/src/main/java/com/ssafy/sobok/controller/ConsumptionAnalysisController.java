package com.ssafy.sobok.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.ssafy.sobok.dto.ApiResponse;
import com.ssafy.sobok.dto.ConsumptionAnalysisDtos.MonthlyPattern;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.ConsumptionAnalysisService;
import com.ssafy.sobok.service.DashboardService;
import io.swagger.v3.oas.annotations.Operation;

@RestController
public class ConsumptionAnalysisController {
    private final ConsumptionAnalysisService analysis;
    private final DashboardService dashboard;

    public ConsumptionAnalysisController(ConsumptionAnalysisService analysis, DashboardService dashboard) {
        this.analysis = analysis;
        this.dashboard = dashboard;
    }

    @Operation(summary = "월별 카테고리 소비 패턴 분석", description = "[F303, F304, F310, F313] 전월 비교, 하위 카테고리 및 고정·변동 분석")
    @GetMapping("/api/dashboard/analysis")
    public ResponseEntity<ApiResponse<MonthlyPattern>> analyze(
            @AuthenticationPrincipal SobokPrincipal principal, @RequestParam int year, @RequestParam int month) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok("소비 패턴 분석 완료",
                        analysis.analyze(principal.getUserId(), dashboard.month(year, month))));
    }
}
