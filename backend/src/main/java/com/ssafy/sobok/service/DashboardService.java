package com.ssafy.sobok.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.YearMonth;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.mapper.ExpenseStatsMapper;
import com.ssafy.sobok.mapper.GoalMapper;

@Service
@Transactional(readOnly = true)
public class DashboardService {
    public record Summary(String yearMonth, long totalAmount, long previousAmount,
                          long changeAmount, BigDecimal changePercent, Long targetAmount,
                          Long remainingBudget, BigDecimal spendingRate, long transactionCount) {}

    private final ExpenseStatsMapper stats;
    private final GoalMapper goals;

    public DashboardService(ExpenseStatsMapper stats, GoalMapper goals) {
        this.stats = stats;
        this.goals = goals;
    }

    public YearMonth month(int year, int month) {
        try {
            if (year < 1000 || year > 9998) throw new DateTimeException("Unsupported year");
            return YearMonth.of(year, month);
        } catch (DateTimeException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MONTH", "올바른 연도와 월을 선택해주세요.");
        }
    }

    public Summary summary(Long userId, YearMonth month) {
        var totals = stats.comparison(userId, month);
        var goal = goals.findEffectiveGoal(userId, month.atDay(1));
        Long target = goal == null ? 1_000_000L : goal.getTargetAmount();
        long change = totals.amount() - totals.previousAmount();
        return new Summary(month.toString(), totals.amount(), totals.previousAmount(),
                change, percent(change, totals.previousAmount()), target,
                target == null ? null : target - totals.amount(),
                percent(totals.amount(), target), totals.transactionCount());
    }

    private BigDecimal percent(long value, Long base) {
        if (base == null || base <= 0) return null;
        return BigDecimal.valueOf(value).movePointRight(2)
                .divide(BigDecimal.valueOf(base), 2, RoundingMode.HALF_UP);
    }
}
