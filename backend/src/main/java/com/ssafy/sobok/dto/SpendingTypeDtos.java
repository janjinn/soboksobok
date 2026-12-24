package com.ssafy.sobok.dto;

import java.time.LocalDateTime;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public final class SpendingTypeDtos {
    private SpendingTypeDtos() {}

    public record ChangeRequest(
            @NotNull @Pattern(regexp = "FIXED|VARIABLE", message = "고정지출 또는 변동지출을 선택해주세요.")
            String spendingType) {}

    // 상품이 있는 거래는 상품별 한 행, 나머지는 거래별 한 행이다.
    public record ExpenseTag(Long expenseId, Long itemId, LocalDateTime spentAt, String merchantName,
                             String itemName, Long amount, String categoryName, String spendingType) {}
}
