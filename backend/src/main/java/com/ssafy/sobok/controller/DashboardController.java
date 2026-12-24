package com.ssafy.sobok.controller;

import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import com.ssafy.sobok.dto.ApiResponse;
import com.ssafy.sobok.dto.ExpenseStatsDtos.*;
import com.ssafy.sobok.mapper.ExpenseStatsMapper;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.DashboardService;
import io.swagger.v3.oas.annotations.Operation;

@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {
    private final DashboardService dashboard;
    private final ExpenseStatsMapper stats;

    public DashboardController(DashboardService dashboard, ExpenseStatsMapper stats) {
        this.dashboard = dashboard;
        this.stats = stats;
    }

    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<DashboardService.Summary>> summary(
            @AuthenticationPrincipal SobokPrincipal principal, @RequestParam int year, @RequestParam int month) {
        return ok(dashboard.summary(principal.getUserId(), dashboard.month(year, month)));
    }

    @Operation(summary = "월별 상위 지출 카테고리와 비중 조회",
            description = "대분류별 순지출 내림차순입니다. 동액은 공동 순위이며 0원 이하는 spendingRank가 null입니다.")
    @GetMapping("/categories")
    public ResponseEntity<ApiResponse<List<CategoryTotal>>> categories(
            @AuthenticationPrincipal SobokPrincipal principal, @RequestParam int year, @RequestParam int month) {
        return ok(stats.byCategory(principal.getUserId(), dashboard.month(year, month)));
    }

    @GetMapping("/daily")
    public ResponseEntity<ApiResponse<List<DayTotal>>> daily(
            @AuthenticationPrincipal SobokPrincipal principal, @RequestParam int year, @RequestParam int month) {
        return ok(stats.daily(principal.getUserId(), dashboard.month(year, month)));
    }

    @GetMapping("/spending-types")
    public ResponseEntity<ApiResponse<List<TagTotal>>> types(
            @AuthenticationPrincipal SobokPrincipal principal, @RequestParam int year, @RequestParam int month) {
        return ok(stats.byTag(principal.getUserId(), dashboard.month(year, month)));
    }

    private <T> ResponseEntity<ApiResponse<T>> ok(T data) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok("소비 통계 조회 완료", data));
    }
}
