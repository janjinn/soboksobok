package com.ssafy.sobok;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.sobok.dto.ExpenseDtos.*;
import com.ssafy.sobok.mapper.*;
import com.ssafy.sobok.service.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QaGoalDefaultsTests {
    @Test void absentGoalReturnsOneMillionWithoutChangingExistingGoal() {
        var mapper=mock(GoalMapper.class);
        var result=new GoalService(mapper).getGoal(7L,"2024-02");
        assertEquals(1_000_000L,result.targetAmount());
        verify(mapper).findEffectiveGoal(7L,LocalDate.of(2024,2,1));
        verifyNoMoreInteractions(mapper);
    }

    @Test void savingPaymentEnsuresDefaultForItsActualMonthNotToday() {
        var goals=mock(GoalMapper.class);
        var expenses=mock(ExpenseMapper.class);
        var categories=mock(CategoryMapper.class);
        when(categories.lockOwner(7L)).thenReturn(7L);
        when(expenses.lastExpenseId()).thenReturn(55L);
        var validator=mock(ExpenseSaveValidator.class);
        var service=new ExpenseService(goals,expenses,categories,validator,new ObjectMapper().findAndRegisterModules());
        var payment=new CreateRequest("MANUAL","PAYMENT",true,"테스트",LocalDateTime.of(2024,2,29,12,0),
            BigDecimal.valueOf(1000),new Category(11L,"VARIABLE"),List.of());
        service.create(7L,UUID.randomUUID().toString(),payment);
        verify(goals).ensureDefaultGoal(7L,LocalDate.of(2024,2,1));
        verify(goals,never()).upsertGoal(any(),any(),any());
    }

    @Test void negativeReceiptLineIsStoredInDiscountCategoryWithNegativeUnitPrice() {
        var goals=mock(GoalMapper.class);
        var expenses=mock(ExpenseMapper.class);
        var categories=mock(CategoryMapper.class);
        when(categories.lockOwner(7L)).thenReturn(7L);
        when(expenses.findDiscountCategory()).thenReturn(91L);
        var validator=mock(ExpenseSaveValidator.class);
        var service=new ExpenseService(goals,expenses,categories,validator,new ObjectMapper().findAndRegisterModules());
        var payment=new CreateRequest("RECEIPT","PAYMENT",true,"테스트",LocalDateTime.of(2024,2,1,12,0),
            BigDecimal.valueOf(5000),null,List.of(
                new Item("상품",BigDecimal.ONE,BigDecimal.valueOf(6000),BigDecimal.valueOf(6000),new Category(11L,"VARIABLE")),
                new Item("쿠폰",BigDecimal.ONE,BigDecimal.valueOf(1000),BigDecimal.valueOf(-1000),new Category(11L,"VARIABLE"))));
        service.create(7L,UUID.randomUUID().toString(),payment);
        var capture=org.mockito.ArgumentCaptor.forClass(CreateRequest.class);
        verify(expenses).insertExpense(eq(7L),capture.capture());
        var discount=capture.getValue().items().get(1);
        assertEquals(91L,discount.category().categoryId());
        assertEquals(-1000,discount.unitPrice().longValueExact());
        assertEquals(-1000,discount.itemAmount().longValueExact());
    }
}
