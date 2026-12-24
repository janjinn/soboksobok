package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import com.ssafy.sobok.service.PrintedPaymentDate;
import com.ssafy.sobok.exception.ApiException;
import java.time.LocalDateTime;

class PrintedPaymentDateTests {
    private final LocalDateTime reference = LocalDateTime.of(2026, 12, 21, 10, 20, 30);
    @Test void missingYearPreservesPrintedMonthDayAndTimeAndDefaultsOnlyYear() {
        for (String value : new String[] {"12.11 15:01", "12-11T15:01:00", "12/11 15:01"}) {
            var result = PrintedPaymentDate.parse(value, reference);
            assertEquals(LocalDateTime.of(2026, 12, 11, 15, 1), result.complete());
            assertEquals("12-11T15:01:00", result.partial());
            assertTrue(result.defaulted());
            assertEquals(value, result.original());
        }
    }
    @Test void missingDateOrTimeUsesCurrentComponentsAndRetainsKnownParts() {
        assertEquals(LocalDateTime.of(2024, 2, 10, 10, 20, 30), PrintedPaymentDate.parse("2024-02-10", reference).complete());
        assertEquals(LocalDateTime.of(2024, 12, 11, 15, 20, 30), PrintedPaymentDate.parse("2024-??-11T15:??:??", reference).complete());
        assertEquals(LocalDateTime.of(2024, 2, 21, 10, 20, 30), PrintedPaymentDate.parse("2024-02", reference).complete());
        assertEquals(LocalDateTime.of(2026, 12, 21, 15, 1), PrintedPaymentDate.parse("15:01", reference).complete());
        assertEquals(reference, PrintedPaymentDate.parse(null, reference).complete());
        assertTrue(PrintedPaymentDate.parse("날짜 인식 불가", reference).defaulted());
    }
    @Test void explicitYearRemainsUnchanged() {
        var result = PrintedPaymentDate.parse("2024-12-11T15:01:00", reference);
        assertEquals(2024, result.complete().getYear());
        assertEquals(11, result.complete().getDayOfMonth());
        assertNull(result.partial());
        assertFalse(result.defaulted());
    }
    @Test void invalidComponentsAreReplacedButValidComponentsAndOriginalTextSurvive() {
        var date = PrintedPaymentDate.parse("2023-02-29T12:00:00", reference);
        assertEquals(LocalDateTime.of(2023, 2, 21, 12, 0), date.complete());
        assertEquals("2023-02-29T12:00:00", date.original());
        assertTrue(date.defaulted());
        assertEquals(LocalDateTime.of(2026, 12, 11, 10, 0), PrintedPaymentDate.parse("12.11 25:00", reference).complete());
        assertEquals(LocalDateTime.of(2024, 2, 29, 12, 0), PrintedPaymentDate.parse("2024-02-29T12:00:00", reference).complete());
    }
    @Test void explicitFutureDateIsNotSilentlyChangedToToday() {
        var date = PrintedPaymentDate.parse("2027-01-01T12:00:00", reference);
        assertEquals(2027, date.complete().getYear());
        assertFalse(date.defaulted());
    }
}
