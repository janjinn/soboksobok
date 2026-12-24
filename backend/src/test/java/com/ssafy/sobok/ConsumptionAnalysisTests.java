package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import com.ssafy.sobok.dto.ConsumptionAnalysisDtos.*;
import com.ssafy.sobok.mapper.ExpenseStatsMapper;
import com.ssafy.sobok.service.ConsumptionAnalysisService;

class ConsumptionAnalysisTests {
    private final YearMonth month = YearMonth.of(2024, 2);

    private ClassifiedTotal row(String period, long parent, long child, String tag, long amount) {
        return new ClassifiedTotal(period, parent, "상위" + parent, child, "하위" + child, tag, amount, 1);
    }

    private MonthlyPattern analyze(ClassifiedTotal... rows) {
        var mapper = mock(ExpenseStatsMapper.class);
        when(mapper.categoryPatterns(7L, month)).thenReturn(List.of(rows));
        var result = new ConsumptionAnalysisService(mapper).analyze(7L, month);
        verify(mapper).categoryPatterns(7L, month);
        return result;
    }

    @Test
    void currentMonthAloneStillProvidesCategoryChildrenAndTypeShares() {
        var result = analyze(row("2024-02", 1, 11, "FIXED", 3000),
                row("2024-02", 1, 12, "VARIABLE", 2000));
        assertTrue(result.hasCurrentData());
        assertFalse(result.hasPreviousData());
        assertEquals(5000, result.totalAmount());
        assertNull(result.previousTotalAmount());
        var parent = result.categories().get(0);
        assertEquals(new BigDecimal("100.00"), parent.sharePercent());
        assertEquals(2, parent.children().size());
        assertEquals(new BigDecimal("60.00"), parent.children().get(0).sharePercent());
        assertEquals(new BigDecimal("40.00"), parent.children().get(1).sharePercent());
        assertEquals(3000, result.spendingTypes().get(0).amount());
        assertEquals(new BigDecimal("40.00"), result.spendingTypes().get(1).sharePercent());
        assertTrue(result.categories().stream().allMatch(row -> row.changeAmount() == null));
    }

    @Test
    void comparesBothMonthsAndShowsSubcategoryAndSavedTypeBreakdowns() {
        var result = analyze(
                row("2024-01", 1, 11, "FIXED", 2000),
                row("2024-01", 1, 12, "VARIABLE", 2000),
                row("2024-02", 1, 11, "FIXED", 3000),
                row("2024-02", 1, 12, "VARIABLE", 2000));
        assertEquals(5000, result.totalAmount());
        assertEquals(4000L, result.previousTotalAmount());
        assertEquals(new BigDecimal("25.00"), result.changePercent());
        var parent = result.categories().get(0);
        assertEquals(3000, parent.fixedAmount());
        assertEquals(2000, parent.variableAmount());
        assertEquals(new BigDecimal("100.00"), parent.sharePercent());
        assertEquals(new BigDecimal("60.00"), parent.children().get(0).sharePercent());
        assertEquals(new BigDecimal("50.00"), parent.children().get(0).changePercent());
        assertEquals(new BigDecimal("60.00"), result.spendingTypes().get(0).sharePercent());
    }

    @Test
    void categoriesOnlyInPreviousMonthAreNotLostAndNewCategoriesHaveNoPercentChange() {
        var result = analyze(row("2024-01", 1, 11, "FIXED", 3000), row("2024-02", 2, 21, "VARIABLE", 4000));
        var added = result.categories().get(0);
        assertFalse(added.previousActivity());
        assertEquals(0L, added.previousAmount());
        assertNull(added.changePercent());
        var disappeared = result.categories().get(1);
        assertFalse(disappeared.currentActivity());
        assertEquals(-3000L, disappeared.changeAmount());
        assertEquals(new BigDecimal("-100.00"), disappeared.changePercent());
    }

    @Test
    void negativeCategoryOmitsCategorySharesButDoesNotHideValidTypeShares() {
        var result = analyze(row("2024-02", 1, 11, "VARIABLE", 10000), row("2024-02", 2, 21, "VARIABLE", -2000));
        assertEquals(8000, result.totalAmount());
        assertTrue(result.categories().stream().allMatch(row -> row.sharePercent() == null));
        assertEquals(new BigDecimal("100.00"), result.spendingTypes().get(1).sharePercent());
        assertNull(result.previousTotalAmount());
        assertNull(result.changeAmount());
    }

    @Test
    void noRowsAndZeroOrNegativePreviousAmountsAreHandledSeparately() {
        var empty = analyze();
        assertFalse(empty.hasCurrentData());
        assertFalse(empty.hasPreviousData());
        assertTrue(empty.categories().isEmpty());
        assertEquals(2, empty.spendingTypes().size());
        assertTrue(empty.spendingTypes().stream().allMatch(row -> row.sharePercent() == null));
        var zero = analyze(row("2024-01", 1, 11, "FIXED", 0), row("2024-02", 1, 11, "FIXED", 1000));
        assertTrue(zero.hasPreviousData());
        assertEquals(1000L, zero.changeAmount());
        assertNull(zero.changePercent());
        var negative = analyze(row("2024-01", 1, 11, "FIXED", -1000));
        assertFalse(negative.hasCurrentData());
        assertNull(negative.changePercent());
    }

    @Test
    void sameNamesStaySeparateByIdAndUnclassifiedAmountsAreRetained() {
        var result = analyze(
                new ClassifiedTotal("2024-02", 1L, "식비", 11L, "외식", "VARIABLE", 1000, 1),
                new ClassifiedTotal("2024-02", 2L, "식비", 21L, "외식", "FIXED", 2000, 1),
                new ClassifiedTotal("2024-02", 8L, "기타", null, "미분류", "UNCLASSIFIED", 500, 1));
        assertEquals(3, result.categories().size());
        assertEquals(3500, result.categories().stream().mapToLong(CategoryPattern::amount).sum());
        assertEquals(500, result.spendingTypes().get(2).amount());
        assertEquals(500, result.categories().get(2).unclassifiedAmount());
    }

    @Test
    void mapperXmlAndTwoMonthBindingsParseWithoutDatabase() throws Exception {
        var config = new Configuration();
        String resource = "mapper/ExpenseStatsMapper.xml";
        try (var input = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(input);
            new XMLMapperBuilder(input, config, resource, config.getSqlFragments()).parse();
        }
        var query = config.getMappedStatement(ExpenseStatsMapper.class.getName() + ".categoryPatterns")
                .getBoundSql(Map.of("userId", 7L, "month", month));
        assertEquals(month.minusMonths(1).atDay(1), query.getAdditionalParameter("previousStart"));
        assertEquals(month.plusMonths(1).atDay(1), query.getAdditionalParameter("end"));
        assertTrue(query.getSql().contains("COALESCE(i.item_amount, e.total_amount)"));
        assertTrue(query.getSql().contains("WITH analysis_expense_lines AS"));
        assertFalse(query.getSql().contains("WITH lines AS"));
    }
}
