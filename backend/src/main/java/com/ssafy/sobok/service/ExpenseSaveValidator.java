package com.ssafy.sobok.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.ssafy.sobok.dto.ExpenseDtos.CreateRequest;
import com.ssafy.sobok.dto.ExpenseDtos.Item;
import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.mapper.ExpenseMapper;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class ExpenseSaveValidator {
    private final ExpenseMapper expenses;

    // 필드 단위 검증은 @Valid로 끝났으므로 거래와 상품 사이의 규칙만 확인한다.
    public void validatePayment(Long userId, CreateRequest request) {
        if (request.spentAt().getYear() < 1000
                || request.spentAt().isAfter(LocalDateTime.now(ZoneId.of("Asia/Seoul")))) {
            throw invalid("INVALID_SPENT_AT", "실제 결제한 날짜와 시간을 입력해주세요.");
        }
        Set<Long> ids = validateAndCollectCategories(request);
        if (expenses.countAvailableChildren(userId, ids) != ids.size()) {
            throw invalid("INVALID_CATEGORY", "사용할 수 있는 하위 카테고리를 선택해주세요.");
        }
    }

    private Set<Long> validateAndCollectCategories(CreateRequest request) {
        if ("MANUAL".equals(request.sourceType()) && !request.items().isEmpty()) {
            throw invalid("INVALID_EXPENSE_STRUCTURE", "수기 입력은 상품 없이 거래 한 건으로 등록해주세요.");
        }
        if (request.items().isEmpty()) {
            if (request.category() == null) {
                throw invalid("CATEGORY_REQUIRED", "거래의 카테고리와 지출 태그를 입력해주세요.");
            }
            return Set.of(request.category().categoryId());
        }
        if (!"RECEIPT".equals(request.sourceType()) || request.category() != null) {
            throw invalid("INVALID_EXPENSE_STRUCTURE", "상품은 영수증에만 등록하고 상품별로만 분류해주세요.");
        }

        Set<Long> ids = new HashSet<>();
        BigDecimal sum = BigDecimal.ZERO;
        for (Item item : request.items()) {
            ids.add(item.category().categoryId());
            // 할인 등이 반영된 상품별 실결제액을 합산한다.
            sum = sum.add(item.itemAmount());
        }
        if (sum.compareTo(request.totalAmount()) != 0) {
            throw invalid("ITEM_TOTAL_MISMATCH", "할인·세금을 반영한 상품 금액 합계를 총 결제 금액과 맞춰주세요.");
        }
        return ids;
    }

    private ApiException invalid(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }
}
