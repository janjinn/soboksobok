package com.ssafy.sobok.controller;

import java.time.YearMonth;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.sobok.dto.ApiResponse;
import com.ssafy.sobok.dto.SpendingTypeDtos.ChangeRequest;
import com.ssafy.sobok.dto.SpendingTypeDtos.ExpenseTag;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.SpendingTypeService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class SpendingTypeController {
    private final SpendingTypeService service;

    @Operation(summary = "내 하위 카테고리 기본 지출 태그 변경")
    @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true)
    @PutMapping("/api/categories/{categoryId}/preference")
    public ApiResponse<String> changeDefault(
            @Parameter(hidden = true) @AuthenticationPrincipal SobokPrincipal principal,
            @PathVariable Long categoryId, @Valid @RequestBody ChangeRequest request) {
        service.changeDefault(principal.getUserId(), categoryId, request.spendingType());
        return ApiResponse.ok("기본 태그를 변경했습니다.", request.spendingType());
    }

    @Operation(summary = "월별 거래·상품의 지출 태그 조회")
    @GetMapping("/api/expenses/spending-types")
    public ApiResponse<List<ExpenseTag>> expenseTags(
            @Parameter(hidden = true) @AuthenticationPrincipal SobokPrincipal principal,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth month) {
        return ApiResponse.ok("지출 태그를 조회했습니다.", service.findExpenseTags(principal.getUserId(), month));
    }

    @Operation(summary = "개별 거래 또는 영수증 상품의 지출 태그 변경")
    @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true)
    @PatchMapping({"/api/expenses/{expenseId}/spending-type",
                   "/api/expenses/{expenseId}/items/{itemId}/spending-type"})
    public ApiResponse<String> changeExpense(
            @Parameter(hidden = true) @AuthenticationPrincipal SobokPrincipal principal,
            @PathVariable Long expenseId, @PathVariable(required = false) Long itemId,
            @Valid @RequestBody ChangeRequest request) {
        service.changeExpense(principal.getUserId(), expenseId, itemId, request.spendingType());
        return ApiResponse.ok("이 지출의 태그를 변경했습니다.", request.spendingType());
    }
}
