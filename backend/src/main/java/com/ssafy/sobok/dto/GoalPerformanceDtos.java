package com.ssafy.sobok.dto;

import java.math.BigDecimal;
import java.util.List;

public final class GoalPerformanceDtos {
    private GoalPerformanceDtos() {}
    public record MonthlyActual(String yearMonth, long amount, long transactionCount) {}
    public record MonthPerformance(String yearMonth, Long targetAmount, String goalSourceMonth,
            long totalAmount, long transactionCount, Long remainingBudget, BigDecimal spendingRate,
            Long changeAmount, String status) {}
    public record Performance(String fromMonth, String toMonth, int evaluatedMonths, int achievedMonths,
            BigDecimal achievementRate, List<MonthPerformance> months) {}
}
