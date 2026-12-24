package com.ssafy.sobok.service;

import java.time.YearMonth;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.sobok.dto.CategoryDtos.CategoryRow;
import com.ssafy.sobok.dto.SpendingTypeDtos.ExpenseTag;
import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.mapper.CategoryMapper;
import com.ssafy.sobok.mapper.SpendingTypeMapper;
import com.ssafy.sobok.mapper.ExpenseMapper;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class SpendingTypeService {
    private final CategoryMapper categories;
    private final SpendingTypeMapper tags;
    private final ExpenseMapper expenses;

    @Transactional
    public void changeDefault(Long userId, Long categoryId, String type) {
        // 카테고리 수정·삭제와 같은 사용자 잠금 순서로 처리한다.
        if (categories.lockOwner(userId) == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "다시 로그인해주세요.");
        }
        CategoryRow child = categories.findAvailableChild(userId, categoryId);
        if (child == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CHILD_NOT_FOUND", "사용 가능한 하위 카테고리가 아니에요.");
        }
        tags.savePreference(userId, categoryId, child.baseType(), type);
    }

    public List<ExpenseTag> findExpenseTags(Long userId, YearMonth month) {
        return tags.findExpenseTags(userId, month.atDay(1).atStartOfDay(),
                month.plusMonths(1).atDay(1).atStartOfDay());
    }

    @Transactional
    public void changeExpense(Long userId, Long expenseId, Long itemId, String type) {
        categories.lockOwner(userId);
        var row = expenses.findOne(userId, expenseId);
        if (row != null && (!"PAYMENT".equals(row.transactionType()) || row.adjustedAmount() != 0)) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_ADJUSTED", "환불·취소 기록을 먼저 되돌려주세요.");
        }
        int matched = itemId == null
                ? tags.setExpenseType(userId, expenseId, type)
                : tags.setItemType(userId, expenseId, itemId, type);
        if (matched == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "EXPENSE_TAG_NOT_FOUND",
                    "변경할 거래나 상품을 찾지 못했어요. 목록을 새로고침해주세요.");
        }
    }
}
