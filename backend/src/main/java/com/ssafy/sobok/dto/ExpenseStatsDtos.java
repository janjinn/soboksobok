package com.ssafy.sobok.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class ExpenseStatsDtos {
    private ExpenseStatsDtos() {}

    public record ComparisonTotals(long amount, long previousAmount, long transactionCount) {}

    // 비율은 백분율 단위로 반환한다. 계산할 수 없는 비율은 0%와 구분해 null로 둔다.
    public record MonthTotal(String period, long amount, long previousAmount, long changeAmount,
                             BigDecimal changePercent) {}

    public record DayTotal(LocalDate spentDate, long amount) {}

    public record CategoryTotal(Long categoryId, String categoryName, long amount,
                                BigDecimal sharePercent, Long spendingRank) {}

    public record TagTotal(String tag, long amount, BigDecimal sharePercent) {}
}
