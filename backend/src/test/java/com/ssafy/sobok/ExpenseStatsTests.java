package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.sobok.dto.ExpenseStatsDtos.*;
import com.ssafy.sobok.mapper.ExpenseStatsMapper;

@SpringBootTest
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_CATEGORY_SEED", matches = "true")
class ExpenseStatsTests {
    @Autowired JdbcTemplate db;
    @Autowired ExpenseStatsMapper mapper;
    private long user;
    private long dining;
    private long coffee;
    private final YearMonth month = YearMonth.of(2024, 2);
    private final LocalDateTime start = LocalDateTime.parse("2024-02-01T00:00:00");
    private final LocalDateTime end = start.plusMonths(1);

    private long lastId() {
        return db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private long addUser() {
        db.update("INSERT INTO users(login_id,password_hash) VALUES (?, 'x')",
                "stats" + UUID.randomUUID().toString().substring(0, 10));
        return lastId();
    }

    @BeforeEach
    void seed() {
        user = addUser();
        dining = category("외식");
        coffee = category("카페·음료");
    }

    private long category(String name) {
        return db.queryForObject("SELECT category_id FROM categories WHERE user_id IS NULL AND name=?",
                Long.class, name);
    }

    private long expense(long owner, LocalDateTime date, long amount, String type, Long child, String tag) {
        db.update("""
                INSERT INTO expenses(user_id,merchant_name,spent_at,total_amount,transaction_type,
                                     category_id,spending_type,source_type)
                VALUES (?, '집계 테스트', ?, ?, ?, ?, ?, ?)
                """, owner, date, amount, type, child, tag, child == null ? "RECEIPT" : "MANUAL");
        return lastId();
    }

    private void item(long id, long child, int amount, String tag) {
        db.update("""
                INSERT INTO expense_items(expense_id,category_id,item_name,quantity,unit_price,item_amount,spending_type)
                VALUES (?, ?, '할인 상품', 2, 3000, ?, ?)
                """, id, child, amount, tag);
    }

    @Test
    void categoryPatternsKeepSavedItemTagsRefundsAndMonthBoundaries() {
        expense(user, start.minusSeconds(1), 4000, "PAYMENT", dining, "VARIABLE");
        long receipt = expense(user, start, 5000, "PAYMENT", null, null);
        item(receipt, dining, 3000, "FIXED");
        item(receipt, coffee, 2000, "VARIABLE");
        expense(user, start.plusDays(1), 1000, "REFUND", coffee, "VARIABLE");
        expense(user, end, 9000, "PAYMENT", coffee, "FIXED");
        expense(addUser(), start, 90000, "PAYMENT", coffee, "FIXED");
        var rows = mapper.categoryPatterns(user, month);
        assertEquals(4000, rows.stream().filter(row -> row.period().equals("2024-02"))
                .mapToLong(row -> row.amount()).sum());
        assertEquals(4000, rows.stream().filter(row -> row.period().equals("2024-01"))
                .mapToLong(row -> row.amount()).sum());
        assertEquals(1000, rows.stream().filter(row -> row.period().equals("2024-02")
                && row.categoryId().equals(coffee)).findFirst().orElseThrow().amount());
        assertEquals(3, rows.stream().filter(row -> row.period().equals("2024-02"))
                .mapToLong(row -> row.lineCount()).sum());
    }

    @Test
    void mixedReceiptCountsOnceAndUsesActualPricesAndSavedTags() {
        expense(user, start.minusSeconds(1), 4000, "PAYMENT", dining, "VARIABLE");
        expense(user, start, 5000, "PAYMENT", dining, "FIXED");
        long receipt = expense(user, end.minusSeconds(1), 5000, "PAYMENT", null, null);
        item(receipt, dining, 3000, "FIXED");
        item(receipt, coffee, 2000, "VARIABLE");
        expense(user, end, 7000, "PAYMENT", dining, "VARIABLE");
        expense(addUser(), start, 90000, "PAYMENT", dining, "FIXED");

        var months = mapper.monthly(user, month);
        assertEquals(12, months.size());
        assertEquals(new MonthTotal("2024-02", 10000, 4000, 6000, percent("150.00")), months.get(11));
        var days = mapper.daily(user, month);
        assertEquals(29, days.size());
        assertEquals(new DayTotal(month.atEndOfMonth(), 5000), days.get(28));
        assertEquals(0, days.get(1).amount());
        var categories = mapper.byCategory(user, month);
        assertEquals(1, categories.size());
        assertEquals("식비", categories.get(0).categoryName());
        assertEquals(10000, categories.get(0).amount());
        assertEquals(percent("100.00"), categories.get(0).sharePercent());
        var tags = mapper.byTag(user, month);
        assertEquals(new TagTotal("FIXED", 8000, percent("80.00")), tags.get(0));
        assertEquals(new TagTotal("VARIABLE", 2000, percent("20.00")), tags.get(1));
        assertTotals(10000);
    }

    private BigDecimal percent(String value) {
        return new BigDecimal(value);
    }

    private void assertTotals(long expected) {
        assertEquals(expected, mapper.monthly(user, month).get(11).amount());
        assertEquals(expected, mapper.daily(user, month).stream().mapToLong(DayTotal::amount).sum());
        assertEquals(expected, mapper.byCategory(user, month).stream().mapToLong(CategoryTotal::amount).sum());
        assertEquals(expected, mapper.byTag(user, month).stream().mapToLong(TagTotal::amount).sum());
    }

    @Test
    void firstMonthHasBaselineAndMissingMonthsDoNotSkipToPreviousPayment() {
        expense(user, start.minusMonths(12), 3000, "PAYMENT", coffee, "FIXED");
        expense(user, start.minusMonths(11), 2000, "PAYMENT", coffee, "FIXED");
        expense(user, start, 7000, "PAYMENT", coffee, "FIXED");
        var result = mapper.monthly(user, month);
        assertEquals(new MonthTotal("2023-03", 2000, 3000, -1000, percent("-33.33")), result.get(0));
        assertEquals(new MonthTotal("2023-04", 0, 2000, -2000, percent("-100.00")), result.get(1));
        assertEquals(new MonthTotal("2024-02", 7000, 0, 7000, null), result.get(11));
    }

    @Test
    void noActivityFillsMonthsDaysAndTwoTagsButNotCategories() {
        var months = mapper.monthly(user, month);
        assertEquals(12, months.size());
        assertTrue(months.stream().allMatch(m -> m.amount() == 0 && m.changePercent() == null));
        assertEquals(28, mapper.daily(user, YearMonth.of(2023, 2)).size());
        assertEquals(30, mapper.daily(user, YearMonth.of(2024, 4)).size());
        assertEquals(31, mapper.daily(user, YearMonth.of(2024, 1)).size());
        assertTrue(mapper.byCategory(user, month).isEmpty());
        assertEquals(java.util.List.of(new TagTotal("FIXED", 0, null), new TagTotal("VARIABLE", 0, null)),
                mapper.byTag(user, month));
        assertTotals(0);
    }

    @Test
    void partialItemRefundLowersOnlyItsMonthAndNegativeCategoryHidesOnlyCategoryShares() {
        long clothing = category("의류");
        long purchase = expense(user, start.minusDays(1), 5000, "PAYMENT", null, null);
        item(purchase, clothing, 3000, "VARIABLE");
        long originalItem = lastId();
        item(purchase, dining, 2000, "FIXED");
        expense(user, start, 10000, "PAYMENT", dining, "VARIABLE");
        long refund = expense(user, start.plusDays(2), 2000, "REFUND", null, null);
        db.update("UPDATE expenses SET original_expense_id=? WHERE expense_id=?", purchase, refund);
        item(refund, clothing, 2000, "VARIABLE");
        db.update("UPDATE expense_items SET original_item_id=? WHERE expense_id=?", originalItem, refund);

        assertTotals(8000);
        assertEquals(new MonthTotal("2024-02", 8000, 5000, 3000, percent("60.00")),
                mapper.monthly(user, month).get(11));
        assertEquals(-2000, mapper.daily(user, month).get(2).amount());
        var categories = mapper.byCategory(user, month);
        assertEquals(2, categories.size());
        assertEquals("쇼핑", categories.get(1).categoryName());
        assertEquals(-2000, categories.get(1).amount());
        assertTrue(categories.stream().allMatch(c -> c.sharePercent() == null));
        assertEquals(new TagTotal("VARIABLE", 8000, percent("100.00")), mapper.byTag(user, month).get(1));
    }

    @Test
    void negativeTagDoesNotHidePositiveCategoryAndNegativeBaselineHasNoRate() {
        expense(user, start.minusMonths(2), 5000, "PAYMENT", dining, "FIXED");
        expense(user, start.minusMonths(1), 2000, "REFUND", dining, "FIXED");
        expense(user, start, 3000, "REFUND", dining, "FIXED");
        expense(user, start, 10000, "PAYMENT", coffee, "VARIABLE");
        assertTotals(7000);
        var months = mapper.monthly(user, month);
        assertEquals(new MonthTotal("2024-02", 7000, -2000, 9000, null), months.get(11));
        var tags = mapper.byTag(user, month);
        assertEquals(-3000, tags.get(0).amount());
        assertTrue(tags.stream().allMatch(t -> t.sharePercent() == null));
        assertEquals(percent("100.00"), mapper.byCategory(user, month).get(0).sharePercent());
        assertNull(mapper.byCategory(user, month.minusMonths(1)).get(0).sharePercent());
    }

    @Test
    void cancellationOffsetsPaymentButCategoryStillHasActivity() {
        expense(user, start, 5000, "PAYMENT", dining, "FIXED");
        expense(user, start, 5000, "CANCEL", dining, "FIXED");
        assertTotals(0);
        var categories = mapper.byCategory(user, month);
        assertEquals(1, categories.size());
        assertNull(categories.get(0).sharePercent());
        assertTrue(mapper.byTag(user, month).stream().allMatch(t -> t.sharePercent() == null));
    }

    @Test
    void legacyMissingClassificationUsesOtherAndUnknownWithoutChangingSavedData() {
        expense(user, start, 1000, "PAYMENT", null, null);
        expense(user, start, 2000, "PAYMENT", category("분류되지 않은 지출"), "VARIABLE");
        assertTotals(3000);
        var categories = mapper.byCategory(user, month);
        assertEquals(1, categories.size());
        assertEquals("기타", categories.get(0).categoryName());
        var tags = mapper.byTag(user, month);
        assertEquals(new TagTotal("FIXED", 0, percent("0.00")), tags.get(0));
        assertEquals(new TagTotal("VARIABLE", 2000, percent("66.67")), tags.get(1));
        assertEquals(new TagTotal("UNCLASSIFIED", 1000, percent("33.33")), tags.get(2));
    }

    @Test
    void sameNamedPrivateAndPublicParentsStaySeparateAndOtherOwnersNamesAreHidden() {
        db.update("INSERT INTO categories(user_id,name) VALUES (?,'식비')", user);
        long privateParent = lastId();
        db.update("INSERT INTO categories(user_id,parent_id,name) VALUES (?,?,'간식')", user, privateParent);
        expense(user, start, 2000, "PAYMENT", lastId(), "VARIABLE");
        expense(user, start, 1000, "PAYMENT", dining, "FIXED");
        long other = addUser();
        db.update("INSERT INTO categories(user_id,name) VALUES (?,'비공개')", other);
        db.update("INSERT INTO categories(user_id,parent_id,name) VALUES (?,?,'개인')", other, lastId());
        // 정상 등록 경로에서는 금지되는 잘못된 과거 참조가 있어도 타인의 이름을 노출하지 않는다.
        expense(user, start, 500, "PAYMENT", lastId(), "VARIABLE");
        var categories = mapper.byCategory(user, month);
        assertEquals(3, categories.size());
        assertEquals(privateParent, categories.get(0).categoryId());
        assertEquals("식비", categories.get(1).categoryName());
        assertEquals("기타", categories.get(2).categoryName());
        assertTotals(3500);
    }
}
