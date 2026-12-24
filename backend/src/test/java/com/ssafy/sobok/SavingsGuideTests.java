package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.ssafy.sobok.domain.MonthlyGoal;
import com.ssafy.sobok.dto.CategoryDtos.CategoryRow;
import com.ssafy.sobok.dto.ConsumptionAnalysisDtos.*;
import com.ssafy.sobok.dto.SavingsGuideDtos.Guide;
import com.ssafy.sobok.service.SavingsGuideCalculator;

class SavingsGuideTests {
    private final YearMonth month = YearMonth.of(2024, 2);
    private final SavingsGuideCalculator calculator = new SavingsGuideCalculator();

    private CategoryPattern child(long id, String name, long amount, long fixed, long variable, BigDecimal growth) {
        return new CategoryPattern(id, name, amount, null, null, null, growth,
                fixed, variable, amount - fixed - variable, true, growth != null, List.of());
    }

    private CategoryPattern parent(long id, String name, CategoryPattern... children) {
        return new CategoryPattern(id, name, 0, null, null, null, null, 0, 0, 0,
                true, false, List.of(children));
    }

    private MonthlyPattern pattern(CategoryPattern... parents) {
        long amount = List.of(parents).stream().flatMap(row -> row.children().stream()).mapToLong(CategoryPattern::amount).sum();
        return new MonthlyPattern(month.toString(), amount, null, null, null, parents.length > 0,
                false, List.of(parents), List.of());
    }

    private MonthlyGoal goal(long amount) {
        var goal = new MonthlyGoal();
        goal.setTargetAmount(amount);
        goal.setGoalMonth(month.minusMonths(1).atDay(1));
        return goal;
    }

    private List<CategoryRow> catalog(MonthlyPattern data) {
        var result = new ArrayList<CategoryRow>();
        for (var parent : data.categories()) {
            result.add(new CategoryRow(parent.categoryId(), null, parent.categoryName(), null, false, null, null));
            for (var child : parent.children()) {
                result.add(new CategoryRow(child.categoryId(), parent.categoryId(), child.categoryName(), "VARIABLE", false, null, null));
            }
        }
        return result;
    }

    private Guide guide(MonthlyPattern data, long target) {
        return calculator.calculate(data, goal(target), catalog(data), month);
    }

    @Test
    void computesRequiredAmountAndShortfallWithoutReducingEssentialHousing() {
        var data = pattern(
            parent(1, "식비", child(11, "배달", 200000, 0, 200000, null), child(12, "카페·음료", 100000, 0, 100000, null)),
            parent(2, "쇼핑", child(21, "의류", 300000, 0, 300000, null)),
            parent(3, "주거·공과금", child(31, "월세", 900000, 900000, 0, null)));
        var result = guide(data, 1200000);
        assertEquals(300000L, result.requiredSaving());
        assertEquals(120000, result.potentialSaving());
        assertEquals(120000, result.recommendedSaving());
        assertEquals(180000L, result.uncoveredAmount());
        assertEquals("INSUFFICIENT_CAPACITY", result.status());
        assertEquals("의류", result.recommendations().get(0).categoryName());
        assertTrue(result.excluded().stream().anyMatch(row -> row.categoryName().equals("월세")));
        assertTrue(result.inheritedGoal());
        assertEquals("2024-01", result.goalSourceMonth());
    }

    @Test
    void allocatesOnlyTheNecessaryAmountAndKeepsLaterRecommendationsAtZero() {
        var data = pattern(parent(1, "식비", child(11, "배달", 1000, 0, 1000, null), child(12, "카페·음료", 1000, 0, 1000, null)));
        var result = guide(data, 1950);
        assertEquals(50L, result.requiredSaving());
        assertEquals(50, result.recommendedSaving());
        assertEquals(0L, result.uncoveredAmount());
        assertEquals(50, result.recommendations().get(0).recommendedAmount());
        assertEquals(0, result.recommendations().get(1).recommendedAmount());
        assertEquals("GUIDE_READY", result.status());
        assertEquals(result.recommendedSaving(), result.recommendations().stream().mapToLong(row -> row.recommendedAmount()).sum());
    }

    @Test
    void fixedSubscriptionsFollowVariableSpendingEvenWhenTheirAmountsAreLarger() {
        var data = pattern(parent(1, "식비", child(11, "배달", 1000, 0, 1000, null)),
                parent(2, "통신·구독", child(21, "OTT 구독", 100000, 100000, 0, null)));
        var result = guide(data, 1);
        assertEquals("VARIABLE", result.recommendations().get(0).spendingType());
        assertEquals("FIXED", result.recommendations().get(1).spendingType());
        assertEquals(10000, result.recommendations().get(1).capacity());
    }

    @Test
    void growthAffectsOrderAndMissingPreviousDataDoesNotPreventSuggestions() {
        var data = pattern(parent(1, "식비", child(11, "배달", 2000, 0, 2000, new BigDecimal("200")),
                child(12, "카페·음료", 3000, 0, 3000, null)));
        data = new MonthlyPattern(data.yearMonth(), data.totalAmount(), 1000L, 4000L,
                new BigDecimal("400"), true, true, data.categories(), List.of());
        var result = guide(data, 1);
        assertEquals(11L, result.recommendations().get(0).categoryId());
        assertEquals(new BigDecimal("58.00"), result.recommendations().get(0).priorityScore());
        assertEquals(2, result.recommendations().size());
        var currentOnly = guide(pattern(parent(1, "식비", child(11, "배달", 1000, 0, 1000, null))), 1);
        assertFalse(currentOnly.hasPreviousData());
        assertEquals(1, currentOnly.recommendations().size());
    }

    @Test
    void missingGoalAndWithinGoalDoNotRequestUnnecessaryCuts() {
        var data = pattern(parent(1, "식비", child(11, "배달", 1000, 0, 1000, null)));
        var noGoal = calculator.calculate(data, null, catalog(data), month);
        assertEquals("MISSING_GOAL", noGoal.status());
        assertNull(noGoal.requiredSaving());
        assertNull(noGoal.uncoveredAmount());
        assertEquals(0, noGoal.recommendedSaving());
        var within = guide(data, 1000);
        assertEquals("WITHIN_GOAL", within.status());
        assertEquals(0L, within.requiredSaving());
        assertEquals(0, within.recommendedSaving());
        assertEquals("NO_EXPENSES", guide(pattern(), 1000).status());
    }

    @Test
    void customCategoriesEssentialHealthAndUnknownTagsAreNotAssumedAdjustable() {
        var data = pattern(parent(1, "식비", child(11, "배달", 1000, 0, 1000, null)),
                parent(2, "건강", child(21, "병원", 10000, 0, 10000, null)),
                parent(3, "쇼핑", child(31, "의류", 1000, 0, 0, null)));
        var metadata = new ArrayList<>(catalog(data));
        metadata.replaceAll(row -> row.categoryId() == 11L
                ? new CategoryRow(row.categoryId(), row.parentId(), row.name(), "VARIABLE", true, null, null) : row);
        var result = calculator.calculate(data, goal(1), metadata, month);
        assertTrue(result.recommendations().isEmpty());
        assertEquals(3, result.excluded().size());
        assertEquals(result.requiredSaving(), result.uncoveredAmount());
    }

    @Test
    void refundOffsetsAndRoundingCannotCreateSavingsAboveActualNetExpense() {
        var offset = pattern(parent(1, "식비", child(11, "배달", 100, -900, 1000, null)));
        var result = guide(offset, 50);
        assertEquals(20, result.potentialSaving());
        assertEquals(30L, result.uncoveredAmount());
        var rounded = guide(pattern(parent(1, "식비", child(11, "외식", 19, 0, 19, null))), 1);
        assertEquals(1, rounded.potentialSaving());
        var negative = guide(pattern(parent(1, "식비", child(11, "배달", -500, 0, -500, null))), 100);
        assertEquals(0L, negative.requiredSaving());
        assertTrue(negative.recommendations().isEmpty());
    }

    @Test
    void labelsCompletedAndFutureMonthsSeparatelyFromCurrentProgress() {
        var data = pattern();
        assertEquals("IN_PROGRESS", guide(data, 1000).periodState());
        assertEquals("COMPLETED", calculator.calculate(data, goal(1000), catalog(data), month.plusMonths(1)).periodState());
        assertEquals("UPCOMING", calculator.calculate(data, goal(1000), catalog(data), month.minusMonths(1)).periodState());
    }
}
