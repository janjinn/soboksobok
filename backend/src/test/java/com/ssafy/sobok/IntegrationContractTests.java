package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Set;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.ssafy.sobok.domain.MonthlyGoal;
import com.ssafy.sobok.dto.ExpenseDtos.CreateRequest;
import com.ssafy.sobok.dto.ExpenseStatsDtos.ComparisonTotals;
import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.mapper.ExpenseMapper;
import com.ssafy.sobok.mapper.ExpenseStatsMapper;
import com.ssafy.sobok.mapper.GoalMapper;
import com.ssafy.sobok.service.DashboardService;
import com.ssafy.sobok.service.ExpenseSaveValidator;

class IntegrationContractTests {
    @Test
    void aiReviewPayloadUsesNestedCategoriesAndActualItemAmounts() throws Exception {
        var json = new ObjectMapper().registerModule(new JavaTimeModule());
        var request = json.readValue("""
            {"sourceType":"RECEIPT","transactionType":"PAYMENT","confirmed":true,
             "merchantName":"소복","spentAt":"2024-02-03T12:30:00","totalAmount":5000,
             "category":null,"items":[
              {"itemName":"우유","quantity":2,"unitPrice":1600,"itemAmount":3000,
               "category":{"categoryId":11,"spendingType":"FIXED"}},
              {"itemName":"과일","quantity":0.5,"unitPrice":4000,"itemAmount":2000,
               "category":{"categoryId":12,"spendingType":"VARIABLE"}}]}
            """, CreateRequest.class);
        var mapper = mock(ExpenseMapper.class);
        when(mapper.countAvailableChildren(7L, Set.of(11L, 12L))).thenReturn(2);
        assertDoesNotThrow(() -> new ExpenseSaveValidator(mapper).validatePayment(7L, request));
        verify(mapper).countAvailableChildren(7L, Set.of(11L, 12L));
        assertEquals(new BigDecimal("0.5"), request.items().get(1).quantity());
    }

    @Test
    void dashboardUsesEffectiveGoalAndNetExpenseForTheAuthenticatedOwner() {
        var stats = mock(ExpenseStatsMapper.class);
        var goals = mock(GoalMapper.class);
        var month = YearMonth.of(2024, 2);
        when(stats.comparison(7L, month)).thenReturn(new ComparisonTotals(7000, 9000, 2));
        var inheritedGoal = new MonthlyGoal();
        inheritedGoal.setGoalMonth(month.minusMonths(1).atDay(1));
        inheritedGoal.setTargetAmount(10000L);
        when(goals.findEffectiveGoal(7L, month.atDay(1))).thenReturn(inheritedGoal);
        var result = new DashboardService(stats, goals).summary(7L, month);
        assertEquals(3000L, result.remainingBudget());
        assertEquals(new BigDecimal("70.00"), result.spendingRate());
        assertEquals(new BigDecimal("-22.22"), result.changePercent());
        verify(stats).comparison(7L, month);
        verify(goals).findEffectiveGoal(7L, month.atDay(1));
    }

    @Test
    void missingGoalDoesNotTurnIntoZeroBudgetOrDivisionByZero() {
        var stats = mock(ExpenseStatsMapper.class);
        var month = YearMonth.of(2024, 2);
        when(stats.comparison(7L, month)).thenReturn(new ComparisonTotals(0, 0, 0));
        var result = new DashboardService(stats, mock(GoalMapper.class)).summary(7L, month);
        assertEquals(1_000_000L, result.targetAmount());
        assertEquals(1_000_000L, result.remainingBudget());
        assertEquals(0, result.spendingRate().signum());
        assertNull(result.changePercent());
    }

    @Test
    void invalidMonthIsRejectedBeforeQueryingStatistics() {
        var stats = mock(ExpenseStatsMapper.class);
        var service = new DashboardService(stats, mock(GoalMapper.class));
        assertThrows(ApiException.class, () -> service.month(2024, 13));
        assertThrows(ApiException.class, () -> service.month(0, 1));
        verifyNoInteractions(stats);
    }
}
