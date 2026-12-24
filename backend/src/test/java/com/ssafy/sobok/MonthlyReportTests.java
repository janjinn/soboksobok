package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.ssafy.sobok.domain.MonthlyGoal;
import com.ssafy.sobok.dto.CategoryDtos.CategoryRow;
import com.ssafy.sobok.dto.ConsumptionAnalysisDtos.*;
import com.ssafy.sobok.dto.MonthlyReportDtos.MonthlyReport;
import com.ssafy.sobok.service.*;

class MonthlyReportTests {
    private final YearMonth month = YearMonth.of(2024, 2);

    private MonthlyPattern pattern(long total, boolean active, Long previous) {
        var child = new CategoryPattern(11L, "배달", total, total > 0 ? new BigDecimal("100.00") : null,
                previous, previous == null ? null : total - previous, null, 0, total, 0, active, previous != null, List.of());
        var parent = new CategoryPattern(1L, "식비", total, child.sharePercent(), previous, child.changeAmount(), null,
                0, total, 0, active, previous != null, List.of(child));
        return new MonthlyPattern(month.toString(), total, previous, child.changeAmount(), null,
                active, previous != null, active || previous != null ? List.of(parent) : List.of(),
                List.of(new TypePattern("VARIABLE", total, child.sharePercent(), previous, child.changeAmount(), null)));
    }

    private MonthlyReport report(MonthlyPattern pattern, Long target, YearMonth current) {
        var analysis = mock(ConsumptionAnalysisService.class);
        var savings = mock(SavingsGuideService.class);
        MonthlyGoal goal = null;
        if (target != null) {
            goal = new MonthlyGoal();
            goal.setTargetAmount(target);
            goal.setGoalMonth(month.minusMonths(1).atDay(1));
        }
        var catalog = List.of(new CategoryRow(1L, null, "식비", null, false, null, null),
                new CategoryRow(11L, 1L, "배달", "VARIABLE", false, null, null));
        var guide = new SavingsGuideCalculator().calculate(pattern, goal, catalog, current);
        when(analysis.analyze(7L, month)).thenReturn(pattern);
        when(savings.forAnalysis(7L, pattern)).thenReturn(guide);
        var report = new MonthlyReportService(analysis, savings).report(7L, month);
        verify(analysis, times(1)).analyze(7L, month);
        verify(savings, times(1)).forAnalysis(7L, pattern);
        verifyNoMoreInteractions(analysis, savings);
        assertSame(pattern, report.analysis());
        assertSame(guide, report.savings());
        return report;
    }

    @Test
    void reusesTheSameOwnerScopedAnalysisForSummaryAndSavings() {
        var result = report(pattern(10000, true, null), 8000L, month);
        assertEquals("2024-02", result.yearMonth());
        assertEquals("2024년 2월 소비 리포트", result.title());
        assertEquals(-2000L, result.overview().remainingBudget());
        assertEquals(new BigDecimal("125.00"), result.overview().spendingRate());
        assertEquals(2000, result.savings().recommendedSaving());
        assertTrue(result.savings().inheritedGoal());
        assertTrue(result.summaryLines().stream().anyMatch(line -> line.contains("전월 기록이 없어")));
        assertNotNull(result.generatedAt());
    }

    @Test
    void missingGoalStillReturnsAnalysisWithoutInventingBudgetValues() {
        var result = report(pattern(10000, true, null), null, month);
        assertEquals(10000, result.overview().totalAmount());
        assertNull(result.overview().remainingBudget());
        assertNull(result.overview().spendingRate());
        assertEquals("MISSING_GOAL", result.savings().status());
        assertTrue(result.summaryLines().stream().anyMatch(line -> line.contains("월 목표가 없어")));
    }

    @Test
    void noTransactionsDoesNotAnnounceGoalAchievement() {
        var result = report(pattern(0, false, null), 10000L, month);
        assertEquals("NO_EXPENSES", result.savings().status());
        assertTrue(result.summaryLines().stream().anyMatch(line -> line.contains("등록된 거래가 없습니다")));
        assertTrue(result.summaryLines().stream().noneMatch(line -> line.contains("목표 범위 안")));
    }

    @Test
    void zeroPreviousAmountHasNoChangePercentageAndShortfallIsExplained() {
        var result = report(pattern(10000, true, 0L), 1000L, month);
        assertNull(result.analysis().changePercent());
        assertEquals(7000L, result.savings().uncoveredAmount());
        assertTrue(result.summaryLines().stream().anyMatch(line -> line.contains("7,000원")));
        assertTrue(result.summaryLines().stream().anyMatch(line -> line.contains("증가했습니다")));
    }

    @Test
    void refundNetAmountAndCurrentVersusCompletedMonthArePreserved() {
        var current = report(pattern(-1000, true, 5000L), 10000L, month);
        assertEquals(11000L, current.overview().remainingBudget());
        assertEquals(new BigDecimal("-10.00"), current.overview().spendingRate());
        assertTrue(current.summaryLines().stream().anyMatch(line -> line.contains("최종 목표 달성 여부는 아직")));
        var completed = report(pattern(5000, true, null), 10000L, month.plusMonths(1));
        assertEquals("COMPLETED", completed.savings().periodState());
        assertTrue(completed.summaryLines().stream().anyMatch(line -> line.contains("종료된 달")));
    }

    @Test
    void futureMonthIsNotDescribedAsACompletedOutcome() {
        var result = report(pattern(0, false, null), 10000L, month.minusMonths(1));
        assertEquals("UPCOMING", result.savings().periodState());
        assertTrue(result.summaryLines().stream().anyMatch(line -> line.contains("아직 시작되지 않은 달")));
    }
}
