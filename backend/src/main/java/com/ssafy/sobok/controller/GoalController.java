package com.ssafy.sobok.controller;

import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.sobok.dto.ApiResponse;
import com.ssafy.sobok.dto.GoalDtos.GoalResponse;
import com.ssafy.sobok.dto.GoalDtos.UpdateGoalRequest;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.GoalService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/goals")
public class GoalController {
    private final GoalService goalService;

    public GoalController(GoalService goalService) {
        this.goalService = goalService;
    }

    @GetMapping("/{yearMonth}")
    public ResponseEntity<ApiResponse<GoalResponse>> getGoal(
            @AuthenticationPrincipal SobokPrincipal principal,
            @PathVariable String yearMonth) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok("월 목표 조회 완료",
                        goalService.getGoal(principal.getUserId(), yearMonth)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<GoalResponse>>> getHistory(
            @AuthenticationPrincipal SobokPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok("월별 목표 이력 조회 완료",
                        goalService.getHistory(principal.getUserId())));
    }

    @PutMapping("/{yearMonth}")
    public ResponseEntity<ApiResponse<GoalResponse>> putGoal(
            @AuthenticationPrincipal SobokPrincipal principal,
            @PathVariable String yearMonth,
            @Valid @RequestBody UpdateGoalRequest request) {
        return ResponseEntity.ok(ApiResponse.ok("월 목표 저장 완료",
                goalService.putGoal(principal.getUserId(), yearMonth,
                        request.targetAmount())));
    }
}
