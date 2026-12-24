package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import com.ssafy.sobok.dto.ExpenseDtos.*;
import com.ssafy.sobok.mapper.ExpenseMapper;
import com.ssafy.sobok.service.ExpenseSaveValidator;
import com.ssafy.sobok.exception.ApiException;

class ExpenseDiscountTests {
    private final Category category = new Category(11L, "VARIABLE");
    private Item item(String name, String price, String amount) {
        return new Item(name, BigDecimal.ONE, new BigDecimal(price), new BigDecimal(amount), category);
    }
    private CreateRequest request(String total, List<Item> items) {
        return new CreateRequest("RECEIPT", "PAYMENT", true, "카페", LocalDateTime.of(2025, 1, 1, 12, 0),
                new BigDecimal(total), null, items);
    }
    @Test void signedDiscountPassesBeanAndPaymentValidationOnlyWithMatchingPositiveTotal() {
        var mapper = mock(ExpenseMapper.class);
        when(mapper.countAvailableChildren(eq(7L), anySet())).thenReturn(1);
        var service = new ExpenseSaveValidator(mapper);
        var items = List.of(item("라떼", "6000", "6000"), item("쿠폰 할인", "1000", "-1000"));
        var payment = request("5000", items);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertTrue(validator.validate(payment).isEmpty());
            assertFalse(validator.validate(request("-5000", items)).isEmpty());
            assertTrue(validator.validate(request("5000", List.of(item("할인", "-1000", "-1000"), item("상품", "6000", "6000")))).isEmpty());
            assertFalse(validator.validate(request("5000", List.of(item("할인", "1", "-0.5")))).isEmpty());
        }
        assertDoesNotThrow(() -> service.validatePayment(7L, payment));
        assertEquals("ITEM_TOTAL_MISMATCH", assertThrows(ApiException.class,
                () -> service.validatePayment(7L, request("6000", items))).getCode());
    }
}
