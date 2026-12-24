package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.sobok.security.SobokPrincipal;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_CATEGORY_SEED", matches = "true")
class ExpenseApiTests {
    @Test void monthLookupIncludesZeroNetAndRefundOnlyMonthsButNeverGoalsOrOtherUsers() throws Exception {
        db.update("INSERT INTO users(login_id,password_hash) VALUES ('monthLookupOther','x')");
        long other=db.queryForObject("SELECT user_id FROM users WHERE login_id='monthLookupOther'",Long.class);
        db.update("""
            INSERT INTO expenses(user_id,merchant_name,spent_at,total_amount,transaction_type,source_type)
            VALUES (?, '연말', '2025-12-01',100,'PAYMENT','MANUAL'),
                   (?, '연말2', '2025-12-02',100,'PAYMENT','MANUAL'),
                   (?, '결제', '2026-01-01',100,'PAYMENT','MANUAL'),
                   (?, '환불', '2026-01-02',100,'REFUND','MANUAL'),
                   (?, '환불만', '2026-02-01',100,'REFUND','MANUAL'),
                   (?, '다른 계정', '2024-05-01',100,'PAYMENT','MANUAL')
            """,owner,owner,owner,owner,owner,other);
        db.update("INSERT INTO monthly_goals(user_id,goal_month,target_amount) VALUES (?, '2026-11-01',1000000)",owner);
        mvc.perform(get("/api/expenses/months?userId="+other).session(session))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data",org.hamcrest.Matchers.contains("2026-02","2026-01","2025-12")));
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired SqlSession sqlSession;
    @Autowired ObjectMapper json;
    private final MockHttpSession session = new MockHttpSession();
    private long owner;
    private long child;
    private long parent;

    @BeforeEach
    void login() {
        db.update("INSERT INTO users (login_id,password_hash) VALUES ('expenseWriter','x')");
        owner = db.queryForObject("SELECT user_id FROM users WHERE login_id='expenseWriter'", Long.class);
        var principal = new SobokPrincipal(owner, "expenseWriter", "x");
        var auth = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        session.setAttribute(SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(auth));
        child = db.queryForObject("SELECT category_id FROM categories WHERE user_id IS NULL AND name='외식'", Long.class);
        parent = db.queryForObject("SELECT parent_id FROM categories WHERE category_id=?", Long.class, child);
    }

    @Test
    void summaryUsesSessionAndCarriesGoalAcrossYearBoundary() throws Exception {
        db.update("INSERT INTO monthly_goals(user_id,goal_month,target_amount) VALUES (?, '2024-12-01', 6000), (?, '2025-02-01', 50000)", owner, owner);
        db.update("""
                INSERT INTO expenses(user_id,merchant_name,spent_at,total_amount,transaction_type,source_type)
                VALUES (?, '전월', '2024-12-31 23:59:59', 6000, 'PAYMENT', 'MANUAL'),
                       (?, '결제', '2025-01-01', 9000, 'PAYMENT', 'MANUAL'),
                       (?, '환불', '2025-01-31 23:59:59', 1000, 'REFUND', 'MANUAL'),
                       (?, '다음달', '2025-02-01', 500, 'PAYMENT', 'MANUAL')
                """, owner, owner, owner, owner);
        mvc.perform(get("/api/dashboard/summary?year=2025&month=1&userId=0").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.yearMonth").value("2025-01"))
                .andExpect(jsonPath("$.data.totalAmount").value(8000))
                .andExpect(jsonPath("$.data.transactionCount").value(2))
                .andExpect(jsonPath("$.data.previousAmount").value(6000))
                .andExpect(jsonPath("$.data.changeAmount").value(2000))
                .andExpect(jsonPath("$.data.changePercent").value(33.33))
                .andExpect(jsonPath("$.data.targetAmount").value(6000))
                .andExpect(jsonPath("$.data.spendingRate").value(133.33))
                .andExpect(jsonPath("$.data.remainingBudget").value(-2000));
    }

    @Test
    void summaryHandlesMissingDataAndRejectsInvalidRequests() throws Exception {
        String url = "/api/dashboard/summary";
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(get(url).session(session)).andExpect(status().isBadRequest());
        mvc.perform(get(url + "?year=2025&month=13").session(session))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_MONTH"));
        mvc.perform(get(url + "?year=2025&month=1").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalAmount").value(0))
                .andExpect(jsonPath("$.data.transactionCount").value(0))
                .andExpect(jsonPath("$.data.changePercent").isEmpty())
                .andExpect(jsonPath("$.data.spendingRate").isEmpty())
                .andExpect(jsonPath("$.data.remainingBudget").isEmpty());
    }

    private ObjectNode payment(String source) {
        var body = json.createObjectNode().put("sourceType", source).put("confirmed", true)
                .put("merchantName", "소복").put("spentAt", "2025-05-01T12:30:00").put("totalAmount", 5000);
        body.putObject("category").put("categoryId", child).put("spendingType", "FIXED");
        return body;
    }

    private ObjectNode receipt() {
        var body = payment("RECEIPT");
        var category = body.remove("category");
        var items = body.putArray("items");
        items.addObject().put("itemName", "우유").put("quantity", 2).put("unitPrice", 1600)
                .put("itemAmount", 3000).set("category", category);
        items.addObject().put("itemName", "과일").put("quantity", 0.5).put("unitPrice", 4000).put("itemAmount", 2000)
                .putObject("category").put("categoryId", child).put("spendingType", "VARIABLE");
        return body;
    }

    private ResultActions send(MockHttpSession current, ObjectNode body) throws Exception {
        return send(current, body, UUID.randomUUID().toString());
    }

    private ResultActions send(MockHttpSession current, ObjectNode body, String key) throws Exception {
        var response = mvc.perform(get("/api/users/csrf").session(current)).andReturn().getResponse();
        var csrf = json.readTree(response.getContentAsByteArray()).get("data");
        var request = post("/api/expenses").session(current)
                .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                .contentType("application/json").content(body.toString());
        if (key != null) request.header("Idempotency-Key", key);
        return mvc.perform(request);
    }

    @Test
    void editThenDeleteReceiptAndKeepReplayProtection() throws Exception {
        String key = UUID.randomUUID().toString();
        var response = send(session, receipt(), key).andReturn().getResponse();
        var id = json.readTree(response.getContentAsByteArray()).at("/data/expenseId").asLong();
        String path = "/api/expenses/" + id;
        write(put(path), receipt().put("totalAmount", 6000)).andExpect(status().isBadRequest());
        var changed = receipt().put("merchantName", "변경");
        ((ObjectNode) changed.at("/items/0")).put("itemName", "치즈");
        write(put(path), changed).andExpect(status().isOk());
        mvc.perform(get(path).session(session)).andExpect(jsonPath("$.data.expense.merchantName").value("변경"))
                .andExpect(jsonPath("$.data.items[0].itemName").value("치즈"))
                .andExpect(jsonPath("$.data.items[0].categoryId").value((int) child));
        write(delete(path), null).andExpect(status().isOk());
        mvc.perform(get(path).session(session)).andExpect(status().isNotFound());
        send(session, receipt(), key).andExpect(status().isGone());
    }

    private ResultActions write(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                                ObjectNode body) throws Exception {
        var token = mvc.perform(get("/api/users/csrf").session(session)).andReturn().getResponse();
        var csrf = json.readTree(token.getContentAsByteArray()).get("data");
        if (body != null) request.contentType("application/json").content(body.toString());
        return mvc.perform(request.session(session).header(csrf.get("headerName").asText(), csrf.get("token").asText()));
    }

    @Test
    void partialRefundTracksEachItemAndCanBeUndone() throws Exception {
        var response = send(session, receipt()).andReturn().getResponse();
        var id = json.readTree(response.getContentAsByteArray()).at("/data/expenseId").asLong();
        String path = "/api/expenses/" + id;
        String adjustments = path + "/adjustments";
        long item = db.queryForObject("SELECT MIN(item_id) FROM expense_items WHERE expense_id=?", Long.class, id);
        var body = json.createObjectNode().put("originalExpenseId", id).put("transactionType","REFUND").put("date","2025-06-02")
                .put("expectedRemaining",5000).put("amount",1000);
        var line = body.putArray("items").addObject().put("itemId",item).put("amount",1000);
        var result = write(post("/api/expenses"),body).andExpect(status().isCreated()).andReturn().getResponse();
        long refundId = json.readTree(result.getContentAsByteArray()).get("data").asLong();
        write(post("/api/expenses"),body).andExpect(status().isConflict());
        write(put(path),receipt()).andExpect(status().isConflict());
        write(delete(path),null).andExpect(status().isConflict());
        write(patch(path+"/items/"+item+"/spending-type"),json.createObjectNode().put("spendingType","VARIABLE"))
                .andExpect(status().isConflict());
        mvc.perform(get(path).session(session)).andExpect(jsonPath("$.data.items[0].adjustedAmount").value(1000))
                .andExpect(jsonPath("$.data.adjustments[0].date").value("2025-06-02"))
                .andExpect(jsonPath("$.data.adjustments[0].amount").value(1000));
        mvc.perform(get("/api/expenses/spending-types?month=2025-06").session(session))
                .andExpect(jsonPath("$.data[0].amount").value(-1000));
        mvc.perform(get("/api/expenses?month=2025-06").session(session))
                .andExpect(jsonPath("$.data[0].fixedItemAmount").value(1000))
                .andExpect(jsonPath("$.data[0].transactionType").value("REFUND"));
        line.put("amount",2001);
        write(post("/api/expenses"),body.put("expectedRemaining",4000).put("amount",2001)).andExpect(status().isBadRequest());
        write(delete(adjustments+"/"+refundId),null).andExpect(status().isOk());
        var cancel = json.createObjectNode().put("originalExpenseId", id).put("transactionType","CANCEL").put("amount",5000).put("expectedRemaining",5000);
        cancel.putArray("items");
        write(post("/api/expenses"),cancel).andExpect(status().isCreated());
        mvc.perform(get(path).session(session)).andExpect(jsonPath("$.data.expense.cancelled").value(true));
        write(post("/api/expenses"),cancel).andExpect(status().isConflict());
    }

    @Test
    void registrationRequiresAnUnambiguousOriginalPaymentForAdjustments() throws Exception {
        var body = json.createObjectNode().put("transactionType", "REFUND").put("date", "2025-06-02")
                .put("expectedRemaining", 5000).put("amount", 1000);
        body.putArray("items");
        write(post("/api/expenses"), body).andExpect(status().isBadRequest());
        write(post("/api/expenses"), body.put("originalExpenseId", 1.5)).andExpect(status().isBadRequest());
        send(session, payment("MANUAL").put("transactionType", "UNKNOWN")).andExpect(status().isBadRequest());
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM expenses WHERE user_id=?", Integer.class, owner));
    }

    @Test
    void manualPaymentAllowsMultipleRefundsOnlyWithinBalance() throws Exception {
        var response = send(session, payment("MANUAL")).andReturn().getResponse();
        var id = json.readTree(response.getContentAsByteArray()).at("/data/expenseId").asLong();
        String path = "/api/expenses";
        var body = json.createObjectNode().put("originalExpenseId", id).put("transactionType","REFUND").put("date","2025-04-30")
                .put("expectedRemaining",5000).put("amount",1000);
        body.putArray("items");
        write(post(path),body).andExpect(status().isBadRequest());
        write(post(path),body.put("date","2025-05-01")).andExpect(status().isCreated());
        write(post(path),body.put("expectedRemaining",4000).put("amount",4001)).andExpect(status().isBadRequest());
        write(post(path),body.put("amount",4000)).andExpect(status().isCreated());
    }

    @Test
    void monthCountsEachReceiptOnceAndDetailPreservesDiscount() throws Exception {
        send(session, payment("MANUAL").put("spentAt", "2025-05-01T00:00:00")).andExpect(status().isCreated());
        send(session, payment("CARD").put("spentAt", "2025-06-01T00:00:00")).andExpect(status().isCreated());
        send(session, receipt()).andExpect(status().isCreated());
        var response = mvc.perform(get("/api/expenses?month=2025-05").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].totalAmount").value(5000))
                .andExpect(jsonPath("$.data[0].itemCount").value(2))
                .andExpect(jsonPath("$.data[0].fixedCount").value(1))
                .andExpect(jsonPath("$.data[0].fixedItemAmount").value(3000))
                .andExpect(jsonPath("$.data[1].categoryName").value("외식"))
                .andReturn().getResponse();
        var rows = json.readTree(response.getContentAsByteArray()).get("data");
        mvc.perform(get("/api/expenses/{id}", rows.at("/0/expenseId").asLong()).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.expense.sourceType").value("RECEIPT"))
                .andExpect(jsonPath("$.data.items[0].unitPrice").value(1600))
                .andExpect(jsonPath("$.data.items[0].itemAmount").value(3000))
                .andExpect(jsonPath("$.data.items[1].quantity").value(0.5))
                .andExpect(jsonPath("$.data.items[1].spendingType").value("VARIABLE"));
        mvc.perform(get("/api/expenses/{id}", rows.at("/1/expenseId").asLong()).session(session))
                .andExpect(jsonPath("$.data.expense.spendingType").value("FIXED"))
                .andExpect(jsonPath("$.data.items").isEmpty());
    }

    @Test
    void dashboardRanksNetParentTotalsAndKeepsTiesAndZeroRows() throws Exception {
        String url = "/api/dashboard/categories?year=2026&month=12";
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(get(url).session(session)).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get("/api/dashboard/categories?year=2026&month=13").session(session))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_MONTH"));

        db.update("INSERT INTO users(login_id,password_hash) VALUES ('categoryOther','x')");
        long other = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        categoryExpense(owner, "외식", 4000, "PAYMENT");
        categoryExpense(owner, "카페·음료", 1000, "PAYMENT");
        categoryExpense(owner, "의류", 6000, "PAYMENT");
        categoryExpense(owner, "의류", 1000, "REFUND");
        categoryExpense(owner, "대중교통", 2500, "PAYMENT");
        categoryExpense(other, "대중교통", 90000, "PAYMENT");
        // 같은 테스트 트랜잭션에서 JDBC로 넣은 데이터는 MyBatis의 조회 캐시를 갱신하지 않는다.
        sqlSession.clearCache();
        mvc.perform(get(url).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].amount").value(5000))
                .andExpect(jsonPath("$.data[0].spendingRank").value(1))
                .andExpect(jsonPath("$.data[1].spendingRank").value(1))
                .andExpect(jsonPath("$.data[1].sharePercent").value(40.0))
                .andExpect(jsonPath("$.data[2].categoryName").value("교통"))
                .andExpect(jsonPath("$.data[2].spendingRank").value(3))
                .andExpect(jsonPath("$.data[2].sharePercent").value(20.0));
        categoryExpense(owner, "대중교통", 2500, "CANCEL");
        sqlSession.clearCache();
        mvc.perform(get(url).session(session))
                .andExpect(jsonPath("$.data[2].amount").value(0))
                .andExpect(jsonPath("$.data[2].spendingRank").isEmpty());
    }

    private void categoryExpense(long user, String name, int amount, String type) {
        assertEquals(1, db.update("""
                INSERT INTO expenses(user_id,merchant_name,spent_at,total_amount,transaction_type,category_id,source_type)
                SELECT ?, '순위 테스트', '2026-12-01', ?, ?, category_id, 'MANUAL'
                FROM categories WHERE user_id IS NULL AND name=?
                """, user, amount, type, name));
    }

    @Test
    void recentExpensesUseRegistrationTimeAcrossMonthsAndOnlyMyAccount() throws Exception {
        String recent = "/api/expenses?sort=createdAt,desc&size=5";
        mvc.perform(get(recent)).andExpect(status().isUnauthorized());
        mvc.perform(get(recent).session(session)).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get(recent + "&month=2025-01").session(session)).andExpect(status().isBadRequest());
        db.update("INSERT INTO users (login_id,password_hash) VALUES ('recentOther','x')");
        db.update("""
                INSERT INTO expenses(user_id,merchant_name,spent_at,total_amount,source_type,created_at)
                SELECT user_id,'other','2025-01-01',1,'MANUAL','2025-12-31' FROM users WHERE login_id='recentOther'
                """);
        for (int i = 1; i <= 6; i++) {
            db.update("""
                    INSERT INTO expenses(user_id,merchant_name,spent_at,total_amount,source_type,created_at)
                    VALUES (?, ?, ?, 1000, 'MANUAL', ?)
                    """, owner, "row" + i, "2025-0" + i + "-01", "2025-07-0" + (i == 1 ? 6 : i));
        }
        sqlSession.clearCache();
        mvc.perform(get(recent).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(5))
                .andExpect(jsonPath("$.data[0].merchantName").value("row6"))
                .andExpect(jsonPath("$.data[1].merchantName").value("row1"))
                .andExpect(jsonPath("$.data[1].spentAt").value("2025-01-01T00:00:00"))
                .andExpect(jsonPath("$.data[1].createdAt").value("2025-07-06T00:00:00"))
                .andExpect(jsonPath("$.data[4].merchantName").value("row3"));
        mvc.perform(get("/api/expenses?sort=createdAt,desc&size=1").session(session))
                .andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(get("/api/expenses?sort=unknown&size=5").session(session)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/expenses?sort=createdAt,desc&size=0").session(session)).andExpect(status().isBadRequest());
    }

    @Test
    void readsRequireLoginAndHideOtherOwners() throws Exception {
        mvc.perform(get("/api/expenses?month=2025-05")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/expenses/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/expenses?month=2025-13").session(session)).andExpect(status().isBadRequest());
        db.update("INSERT INTO users (login_id,password_hash) VALUES ('otherReader','x')");
        db.update("""
                INSERT INTO expenses(user_id,merchant_name,spent_at,total_amount,source_type)
                SELECT user_id,'비공개','2025-05-10',1000,'MANUAL' FROM users WHERE login_id='otherReader'
                """);
        long id = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        write(put("/api/expenses/"+id),payment("MANUAL")).andExpect(status().isNotFound());
        write(delete("/api/expenses/"+id),null).andExpect(status().isNotFound());
        var cancel = json.createObjectNode().put("originalExpenseId", id).put("transactionType","CANCEL").put("amount",1000).put("expectedRemaining",1000);
        cancel.putArray("items");
        write(post("/api/expenses"),cancel).andExpect(status().isNotFound());
        mvc.perform(get("/api/expenses?month=2025-05").session(session)).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get("/api/expenses/{id}", id).session(session)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EXPENSE_NOT_FOUND"));
    }

    @Test
    void replayReturnsOriginalReceiptAndRejectsChangedBody() throws Exception {
        String key = UUID.randomUUID().toString();
        var first = send(session, receipt(), key).andExpect(status().isCreated()).andReturn().getResponse();
        var replay = send(session, receipt(), key).andExpect(status().isCreated()).andReturn().getResponse();
        assertEquals(first.getContentAsString(), replay.getContentAsString());
        var modified = receipt();
        ((ObjectNode) modified.at("/items/0")).put("itemName", "다른 상품");
        send(session, modified, key).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertEquals(2, db.queryForObject("""
                SELECT COUNT(*) FROM expense_items i JOIN expenses e ON i.expense_id=e.expense_id
                WHERE e.user_id=?
                """, Integer.class, owner));
        send(session, receipt()).andExpect(status().isCreated());
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM expenses WHERE user_id=?", Integer.class, owner));
    }

    @Test
    void validatesKeyAndOnlyConsumesItOnSuccess() throws Exception {
        send(session, receipt(), null).andExpect(status().isBadRequest());
        send(session, receipt(), "invalid").andExpect(status().isBadRequest());
        String key = UUID.randomUUID().toString();
        send(session, receipt().put("totalAmount", 4999), key).andExpect(status().isBadRequest());
        send(session, receipt(), key).andExpect(status().isCreated());
    }

    @Test
    void itemNameAndPriceBoundaries() throws Exception {
        var body = receipt();
        var item = (ObjectNode) body.at("/items/0");
        item.remove("unitPrice");
        send(session, body).andExpect(status().isBadRequest());
        item.put("unitPrice", -1);
        send(session, body).andExpect(status().isBadRequest());
        item.put("unitPrice", 1600).put("itemName", "가".repeat(201));
        send(session, body).andExpect(status().isBadRequest());
        item.put("itemName", "가".repeat(200));
        send(session, body).andExpect(status().isCreated());
        assertEquals(200, db.queryForObject("""
                SELECT MAX(CHAR_LENGTH(i.item_name)) FROM expense_items i
                JOIN expenses e ON e.expense_id=i.expense_id WHERE e.user_id=?
                """, Integer.class, owner));
    }

    @Test
    void manualPaymentUsesFinalTagWithoutChangingPersonalCategory() throws Exception {
        db.update("""
                INSERT INTO categories(user_id,parent_id,name,default_spending_type)
                VALUES (?,?,'내 간식','FIXED')
                """, owner, parent);
        long personal = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        var body = payment("MANUAL");
        ((ObjectNode) body.get("category")).put("categoryId", personal).put("spendingType", "VARIABLE");
        body.putArray("items");
        String key = UUID.randomUUID().toString();
        var response = send(session, body, key).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.itemCount").value(0)).andReturn().getResponse();
        var retry = send(session, body, key).andExpect(status().isCreated()).andReturn().getResponse();
        assertEquals(response.getContentAsString(), retry.getContentAsString());
        assertEquals(1, db.queryForObject("""
                SELECT COUNT(*) FROM expenses e JOIN categories c ON c.category_id=e.category_id
                LEFT JOIN expense_items i ON i.expense_id=e.expense_id
                WHERE e.user_id=? AND c.category_id=? AND e.source_type='MANUAL'
                AND e.spending_type='VARIABLE' AND c.default_spending_type='FIXED' AND i.item_id IS NULL
                """, Integer.class, owner, personal));
        mvc.perform(get("/api/expenses/spending-types?month=2025-05").session(session))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].categoryName").value("내 간식"))
                .andExpect(jsonPath("$.data[0].amount").value(5000));
    }

    @Test
    void manualPaymentRequiresTransactionCategoryWithoutItems() throws Exception {
        var missing = payment("MANUAL");
        missing.remove("category");
        send(session, missing).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CATEGORY_REQUIRED"));
        send(session, receipt().put("sourceType", "MANUAL")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_EXPENSE_STRUCTURE"));
    }

    @Test
    void transactionUsesSessionAndDoesNotCreateItems() throws Exception {
        for (String source : new String[]{"MANUAL", "SMS", "CARD", "RECEIPT"}) {
            var response = send(session, payment(source).put("userId", -1)).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.itemCount").value(0)).andReturn().getResponse();
            long id = json.readTree(response.getContentAsByteArray()).at("/data/expenseId").asLong();
            assertEquals(1, db.queryForObject("""
                    SELECT COUNT(*) FROM expenses WHERE expense_id=? AND user_id=? AND category_id=?
                    AND spending_type='FIXED' AND transaction_type='PAYMENT' AND source_type=?
                    """, Integer.class, id, owner, child, source));
        }
    }

    @Test
    void receiptUsesOnlyItemCategoriesAndPreservesDiscount() throws Exception {
        var response = send(session, receipt()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.itemCount").value(2)).andReturn().getResponse();
        long id = json.readTree(response.getContentAsByteArray()).at("/data/expenseId").asLong();
        assertEquals(1, db.queryForObject("""
                SELECT COUNT(*) FROM expenses WHERE expense_id=? AND category_id IS NULL
                AND spending_type IS NULL AND total_amount=5000
                """, Integer.class, id));
        assertEquals(5000, db.queryForObject(
                "SELECT SUM(item_amount) FROM expense_items WHERE expense_id=?", Integer.class, id));
        mvc.perform(get("/api/expenses/spending-types?month=2025-05").session(session))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].amount").value(3000))
                .andExpect(jsonPath("$.data[1].spendingType").value("VARIABLE"));
    }

    @Test
    void rejectsInvalidInputsBeforeWriting() throws Exception {
        var missing = payment("MANUAL");
        missing.remove("confirmed");
        var badTag = receipt();
        ((ObjectNode) badTag.at("/items/1/category")).put("spendingType", "OTHER");
        var parentOnly = payment("SMS");
        ((ObjectNode) parentOnly.get("category")).put("categoryId", parent);
        var fractional = payment("CARD");
        ((ObjectNode) fractional.get("category")).put("categoryId", child + 0.1);
        var mixed = receipt();
        mixed.set("category", payment("CARD").get("category"));
        var badQuantity = receipt();
        ((ObjectNode) badQuantity.at("/items/0")).put("quantity", 0);
        for (var body : new ObjectNode[]{missing, badTag, parentOnly, fractional, mixed, badQuantity,
                receipt().put("confirmed", false), payment("MANUAL").put("totalAmount", 0),
                payment("SMS").put("totalAmount", 1.1), payment("SMS").put("transactionType", "REFUND"),
                payment("CARD").put("spentAt", "2025-02-30T12:00:00"),
                payment("CARD").put("spentAt", "9999-01-01T00:00:00"), receipt().put("sourceType", "CARD")}) {
            send(session, body).andExpect(status().isBadRequest());
        }
        send(session, receipt().put("totalAmount", 4999)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ITEM_TOTAL_MISMATCH"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM expenses WHERE user_id=?", Integer.class, owner));
    }

    @Test
    void validatesLoginCsrfAndItemOwnership() throws Exception {
        send(new MockHttpSession(), payment("CARD")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/expenses").session(session).contentType("application/json")
                .content(payment("CARD").toString())).andExpect(status().isForbidden());
        db.update("INSERT INTO users (login_id,password_hash) VALUES ('anotherWriter','x')");
        db.update("""
                INSERT INTO categories(user_id,parent_id,name,default_spending_type)
                SELECT user_id,?,'개인 상품','FIXED' FROM users WHERE login_id='anotherWriter'
                """, parent);
        long foreign = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        var body = receipt();
        ((ObjectNode) body.at("/items/1/category")).put("categoryId", foreign);
        send(session, body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CATEGORY"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM expenses WHERE user_id=?", Integer.class, owner));
    }
}
