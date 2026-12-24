package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.*;
import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.service.ForeignCurrencyConverter;

class ForeignCurrencyConverterTests {
    private final ForeignCurrencyConverter converter = new ForeignCurrencyConverter();
    private RawExtraction raw(String currency, String total, List<RawItem> items) {
        return new RawExtraction(true, 1, false, currency, "Store", "2024-02-04T12:30:00",
                new BigDecimal(total), Confidence.HIGH, true, items, 11L, null, null, null, null, null, null, null, null, null);
    }
    @Test void foreignAndMixedCurrenciesAreRejectedWithoutAnyConversion() {
        for (String currency : List.of("USD", "EUR", "JPY", "CNY", "$", "MIXED")) {
            var error = assertThrows(ApiException.class, () -> converter.convert(raw(currency, "5.50", List.of())));
            assertEquals("UNSUPPORTED_CURRENCY", error.getCode());
            assertTrue(error.getMessage().contains(ForeignCurrencyConverter.WON_IMAGE_GUIDE));
        }
    }
    @Test void unknownCurrencyNeverDefaultsToWon() {
        for (String currency : new String[] {null, "", " ", "UNKNOWN"}) {
            assertEquals("CURRENCY_UNCERTAIN", assertThrows(ApiException.class,
                    () -> converter.convert(raw(currency, "5000", List.of()))).getCode());
        }
    }
    @Test void wonAmountsAndItemsRemainUnchanged() {
        var item = new RawItem("Milk", BigDecimal.ONE, new BigDecimal("5000"), new BigDecimal("5000"), 11L);
        var result = converter.convert(raw(" krw ", "5000", List.of(item)));
        assertEquals(5000L, result.totalAmount());
        assertEquals(5000L, result.items().get(0).itemAmount());
        assertEquals("Milk", result.items().get(0).itemName());
        assertNull(result.currencyConversion());
    }
    @Test void invalidProductMoneyRequiresReviewWithoutDiscardingOtherValues() {
        for (String amount : List.of("5.50", "999999999999999999999")) {
            var item = new RawItem("할인 또는 확인할 상품", BigDecimal.ONE, new BigDecimal("5000"), new BigDecimal(amount), 11L);
            var result = converter.convert(raw("KRW", "12500", List.of(item)));
            assertEquals(12500L, result.totalAmount());
            assertEquals(5000L, result.items().get(0).unitPrice());
            assertNull(result.items().get(0).itemAmount());
            assertEquals(item.itemName(), result.items().get(0).itemName());
            assertFalse(result.itemsComplete());
            assertEquals(Confidence.MEDIUM, result.confidence());
            var invalidPrice = new RawItem("상품", BigDecimal.ONE, new BigDecimal(amount), new BigDecimal("5000"), 11L);
            var priceResult = converter.convert(raw("KRW", "12500", List.of(invalidPrice)));
            assertNull(priceResult.items().get(0).unitPrice());
            assertEquals(5000L, priceResult.items().get(0).itemAmount());
        }
    }
    @Test void negativeDiscountAmountAndUnitPriceAreBothSigned() {
        var discount = new RawItem("쿠폰 할인", BigDecimal.ONE, new BigDecimal("1000"), new BigDecimal("-1000"), 11L);
        var result = converter.convert(raw("KRW", "12500", List.of(discount)));
        assertEquals(-1000L, result.items().get(0).itemAmount());
        assertEquals(-1000L, result.items().get(0).unitPrice());
        var invalidPrice = new RawItem("쿠폰 할인", BigDecimal.ONE, new BigDecimal("-1000"), new BigDecimal("-1000"), 11L);
        var corrected = converter.convert(raw("KRW", "12500", List.of(invalidPrice)));
        assertEquals(-1000L, corrected.items().get(0).unitPrice());
        assertEquals(-1000L, corrected.items().get(0).itemAmount());
        assertTrue(corrected.itemsComplete());
    }
    @Test void invalidWonTotalIsRejectedRatherThanRounded() {
        for (String amount : List.of("5.50", "-1", "999999999999999999999")) {
            assertEquals("INVALID_CURRENCY_AMOUNT", assertThrows(ApiException.class,
                    () -> converter.convert(raw("KRW", amount, List.of()))).getCode());
        }
    }
    @Test void knownDateComponentsAndDefaultMarkersRemainAvailableForWon() {
        var input = new RawExtraction(true, 1, false, "KRW", "Shop", "12/11 15:01", BigDecimal.ONE,
                Confidence.HIGH, true, List.of(), 11L, null, null, null, null, null, null, null, null, null);
        var result = converter.convert(input);
        assertTrue(result.cardReviewInfo().dateDefaulted());
        assertEquals(12, result.spentAt().getMonthValue());
        assertEquals(11, result.spentAt().getDayOfMonth());
        assertEquals(15, result.spentAt().getHour());
    }
}
