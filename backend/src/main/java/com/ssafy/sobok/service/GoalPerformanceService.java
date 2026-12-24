package com.ssafy.sobok.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ssafy.sobok.domain.MonthlyGoal;
import com.ssafy.sobok.dto.GoalPerformanceDtos.*;
import com.ssafy.sobok.mapper.ExpenseStatsMapper;
import com.ssafy.sobok.mapper.GoalMapper;

@Service
public class GoalPerformanceService {
    private final ExpenseStatsMapper stats;
    private final GoalMapper goals;
    public GoalPerformanceService(ExpenseStatsMapper stats, GoalMapper goals) {
        this.stats = stats;
        this.goals = goals;
    }
    @Transactional(readOnly = true)
    public Performance analyze(Long userId, YearMonth end) {
        return calculate(end, YearMonth.now(ZoneId.of("Asia/Seoul")),
                stats.performanceMonthly(userId, end), goals.findAllByUserId(userId));
    }
    public Performance calculate(YearMonth end, YearMonth current,
            java.util.List<MonthlyActual> actuals, java.util.List<MonthlyGoal> history) {
        Map<String, MonthlyActual> indexed = actuals.stream().collect(Collectors.toMap(MonthlyActual::yearMonth, Function.identity()));
        var sortedGoals = history.stream().sorted(Comparator.comparing(MonthlyGoal::getGoalMonth)).toList();
        var rows = new ArrayList<MonthPerformance>();
        int evaluated = 0;
        int achieved = 0;
        for (int offset = 11; offset >= 0; offset--) {
            YearMonth month = end.minusMonths(offset);
            var actual = indexed.getOrDefault(month.toString(), new MonthlyActual(month.toString(), 0, 0));
            var previous = indexed.get(month.minusMonths(1).toString());
            var goal = sortedGoals.stream().filter(g -> !g.getGoalMonth().isAfter(month.atDay(1)))
                    .reduce((a, b) -> b).orElse(null);
            Long target = goal == null ? null : goal.getTargetAmount();
            Long remaining = target == null ? null : target - actual.amount();
            String status;
            if (month.isAfter(current)) status = "UPCOMING";
            else if (target == null || target <= 0) status = "NO_GOAL";
            else if (actual.transactionCount() == 0) status = "NO_DATA";
            else if (actual.amount() < 0) status = "REFUND_EXCESS";
            else if (month.equals(current)) status = "IN_PROGRESS";
            else {
                evaluated++;
                status = actual.amount() <= target ? "ACHIEVED" : "EXCEEDED";
                if (status.equals("ACHIEVED")) achieved++;
            }
            Long change = actual.transactionCount() > 0 && previous != null && previous.transactionCount() > 0
                    ? actual.amount() - previous.amount() : null;
            rows.add(new MonthPerformance(month.toString(), target,
                    goal == null ? null : YearMonth.from(goal.getGoalMonth()).toString(),
                    actual.amount(), actual.transactionCount(), remaining,
                    target == null || target <= 0 ? null : percent(actual.amount(), target), change, status));
        }
        return new Performance(end.minusMonths(11).toString(), end.toString(), evaluated, achieved,
                evaluated == 0 ? null : percent(achieved, evaluated), rows);
    }
    private BigDecimal percent(long numerator, long denominator) {
        return BigDecimal.valueOf(numerator).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }
}
