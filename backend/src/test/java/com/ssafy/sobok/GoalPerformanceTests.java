package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.ssafy.sobok.domain.MonthlyGoal;
import com.ssafy.sobok.dto.GoalPerformanceDtos.MonthlyActual;
import com.ssafy.sobok.mapper.ExpenseStatsMapper;
import com.ssafy.sobok.mapper.GoalMapper;
import com.ssafy.sobok.service.GoalPerformanceService;

class GoalPerformanceTests {
    private final GoalPerformanceService calculator = new GoalPerformanceService(null, null);
    private MonthlyGoal goal(String month, long target) {
        var result = new MonthlyGoal();
        result.setGoalMonth(YearMonth.parse(month).atDay(1));
        result.setTargetAmount(target);
        return result;
    }
    @Test
    void evaluatesOnlyCompletedMonthsWithGoalsAndActualActivity() {
        var result = calculator.calculate(YearMonth.of(2026, 12), YearMonth.of(2026, 12), List.of(
                new MonthlyActual("2026-09", 8000, 1), new MonthlyActual("2026-10", 12000, 1),
                new MonthlyActual("2026-11", -1000, 1), new MonthlyActual("2026-12", 1000, 1)),
                List.of(goal("2026-01", 10000)));
        assertEquals(12, result.months().size());
        assertEquals(2, result.evaluatedMonths());
        assertEquals(1, result.achievedMonths());
        assertEquals(new BigDecimal("50.00"), result.achievementRate());
        assertEquals("NO_DATA", result.months().get(0).status());
        assertEquals("REFUND_EXCESS", result.months().get(10).status());
        assertEquals("IN_PROGRESS", result.months().get(11).status());
        assertEquals(4000L, result.months().get(9).changeAmount());
        assertEquals("2026-01", result.months().get(9).goalSourceMonth());
    }
    @Test
    void usesHistoricalGoalsWithoutApplyingFutureGoalToPastMonths() {
        var result = calculator.calculate(YearMonth.of(2026, 3), YearMonth.of(2026, 12), List.of(
                new MonthlyActual("2026-01", 10000, 1), new MonthlyActual("2026-02", 10000, 1),
                new MonthlyActual("2026-03", 10000, 1)), List.of(goal("2026-03", 12000), goal("2026-02", 8000)));
        assertEquals("NO_GOAL", result.months().get(9).status());
        assertEquals("EXCEEDED", result.months().get(10).status());
        assertEquals("ACHIEVED", result.months().get(11).status());
        assertNull(result.months().get(9).remainingBudget());
        assertEquals(2000L, result.months().get(11).remainingBudget());
    }
    @Test
    void distinguishesNetZeroWithActivityFromAnEmptyMonthAndExcludesUpcoming() {
        var result = calculator.calculate(YearMonth.of(2026, 12), YearMonth.of(2026, 11), List.of(
                new MonthlyActual("2026-10", 0, 2)), List.of(goal("2026-01", 10000)));
        assertEquals("ACHIEVED", result.months().get(9).status());
        assertEquals("NO_DATA", result.months().get(10).status());
        assertEquals("UPCOMING", result.months().get(11).status());
        assertNull(result.months().get(9).changeAmount());
        var empty = calculator.calculate(YearMonth.of(2026, 12), YearMonth.of(2026, 12), List.of(), List.of());
        assertNull(empty.achievementRate());
        assertEquals(0, empty.evaluatedMonths());
    }
    @Test
    void performanceSqlQuotesTheMysqlIntervalKeywordAndBindsTheOwnersRange() throws Exception {
        var config = new org.apache.ibatis.session.Configuration();
        String resource = "mapper/ExpenseStatsMapper.xml";
        try (var input = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(input);
            new org.apache.ibatis.builder.xml.XMLMapperBuilder(input, config, resource, config.getSqlFragments()).parse();
        }
        var statement = config.getMappedStatement("com.ssafy.sobok.mapper.ExpenseStatsMapper.performanceMonthly");
        var bound = statement.getBoundSql(java.util.Map.of("userId", 7L, "month", YearMonth.of(2024, 2)));
        assertTrue(bound.getSql().contains("AS `year_month`"), "YEAR_MONTH is a MySQL interval keyword");
        assertEquals(java.util.List.of("userId", "from", "until"), bound.getParameterMappings().stream()
                .map(org.apache.ibatis.mapping.ParameterMapping::getProperty).toList());
        assertEquals(java.time.LocalDate.of(2023, 2, 1), bound.getAdditionalParameter("from"));
        assertEquals(java.time.LocalDate.of(2024, 3, 1), bound.getAdditionalParameter("until"));
    }

    @Test
    void queriesOnlyTheAuthenticatedUsersRangeAndGoalHistory() {
        var stats = mock(ExpenseStatsMapper.class);
        var goals = mock(GoalMapper.class);
        var end = YearMonth.of(2026, 12);
        when(stats.performanceMonthly(7L, end)).thenReturn(List.of());
        when(goals.findAllByUserId(7L)).thenReturn(List.of());
        new GoalPerformanceService(stats, goals).analyze(7L, end);
        verify(stats).performanceMonthly(7L, end);
        verify(goals).findAllByUserId(7L);
        verifyNoMoreInteractions(stats, goals);
    }
}
