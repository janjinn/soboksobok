package com.ssafy.sobok.controller;

import java.time.YearMonth;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import com.ssafy.sobok.dto.ApiResponse;
import com.ssafy.sobok.dto.ExpenseDtos.CreateRequest;
import com.ssafy.sobok.dto.ExpenseDtos.Adjustment;
import com.ssafy.sobok.dto.ExpenseDtos.Registration;
import com.ssafy.sobok.dto.ExpenseDtos.Detail;
import com.ssafy.sobok.dto.ExpenseDtos.Summary;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.ExpenseService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class ExpenseController {
    private final ExpenseService expenses;

    @Operation(summary = "내 지출 내역이 있는 월 목록 조회")
    @GetMapping("/api/expenses/months")
    public ApiResponse<List<String>> months(
            @Parameter(hidden = true) @AuthenticationPrincipal SobokPrincipal principal) {
        return ApiResponse.ok("지출 내역이 있는 월을 조회했습니다.", expenses.months(principal.getUserId()));
    }

    @Operation(summary = "환불·취소 기록 되돌리기")
    @DeleteMapping("/api/expenses/{expenseId}/adjustments/{adjustmentId}")
    public ApiResponse<Void> undo(
            @Parameter(hidden = true) @AuthenticationPrincipal SobokPrincipal principal,
            @PathVariable long expenseId, @PathVariable long adjustmentId) {
        expenses.undo(principal.getUserId(), expenseId, adjustmentId);
        return ApiResponse.ok("처리 기록을 되돌렸습니다.", null);
    }

    @Operation(summary = "내 지출과 상품 수정")
    @PutMapping("/api/expenses/{expenseId}")
    public ApiResponse<Void> update(
            @Parameter(hidden = true) @AuthenticationPrincipal SobokPrincipal principal,
            @PathVariable long expenseId, @Valid @RequestBody CreateRequest request) {
        expenses.update(principal.getUserId(), expenseId, request);
        return ApiResponse.ok("지출을 수정했습니다.", null);
    }

    @Operation(summary = "내 지출과 상품 삭제")
    @DeleteMapping("/api/expenses/{expenseId}")
    public ApiResponse<Void> delete(
            @Parameter(hidden = true) @AuthenticationPrincipal SobokPrincipal principal,
            @PathVariable long expenseId) {
        expenses.delete(principal.getUserId(), expenseId);
        return ApiResponse.ok("지출을 삭제했습니다.", null);
    }

    @Operation(summary = "월별 지출 또는 최근 등록 거래 조회",
            description = "최근 거래는 month 없이 sort=createdAt,desc&size=5로 조회합니다. "
                    + "등록 시각이 같으면 거래 ID가 큰 순서로 반환합니다. 월별 조회는 month=YYYY-MM만 사용합니다.")
    @GetMapping("/api/expenses")
    public ApiResponse<List<Summary>> list(
            @Parameter(hidden = true) @AuthenticationPrincipal SobokPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) Integer size) {
        return ApiResponse.ok("지출 목록을 조회했습니다.", expenses.list(principal.getUserId(), month, sort, size));
    }

    @Operation(summary = "내 지출 한 건과 영수증 상품 조회")
    @GetMapping("/api/expenses/{expenseId}")
    public ApiResponse<Detail> detail(
            @Parameter(hidden = true) @AuthenticationPrincipal SobokPrincipal principal,
            @PathVariable long expenseId) {
        return ApiResponse.ok("지출 상세를 조회했습니다.", expenses.detail(principal.getUserId(), expenseId));
    }

    @Operation(summary = "결제·환불·취소 등록",
            description = "REFUND와 CANCEL에는 originalExpenseId, amount, expectedRemaining, items를 보내고 환불은 date도 지정합니다. "
                    + "영수증 상품이 있으면 상품별로만 분류합니다. 재시도 시 같은 UUID와 본문을 사용하세요.")
    @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true)
    @PostMapping("/api/expenses")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<?> create(
            @Parameter(hidden = true) @AuthenticationPrincipal SobokPrincipal principal,
            @Parameter(description = "결제 등록 시 필수인 UUID. 재시도 시 유지")
            @RequestHeader(name = "Idempotency-Key", defaultValue = "") String requestKey,
            @Valid @RequestBody Registration request) {
        Long userId = principal.getUserId();
        return switch (request) {
            case CreateRequest payment -> ApiResponse.ok("지출을 저장했습니다.",
                    expenses.create(userId, requestKey, payment));
            case Adjustment adjustment -> ApiResponse.ok("처리 내역을 기록했습니다.",
                    expenses.adjust(userId, adjustment));
        };
    }
}
