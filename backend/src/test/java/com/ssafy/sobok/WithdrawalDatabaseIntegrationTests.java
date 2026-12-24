package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import java.sql.Statement;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.sobok.security.SobokPrincipal;

/** Real MySQL + real withdrawal transaction. No AI beans and no outer rollback transaction. */
@EnabledIfSystemProperty(named = "sobok.mysql.it", matches = "true")
class WithdrawalDatabaseIntegrationTests {
    private static final String PASSWORD = "FixturePassword123!";
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private JdbcTemplate db;
    private ObjectMapper json;
    private Fixture owner, other;
    private record Fixture(long userId, String loginId, MockHttpSession session) {}

    @BeforeEach void setup() throws Exception {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        // Reuse the already verified, test-only datasource/MVC configuration; no application scanning.
        context.register(TransactionAggregationIntegrationTests.TestConfig.class);
        context.refresh();
        assertTrue(context.getBeansOfType(com.ssafy.sobok.ai.ExpenseAiClient.class).isEmpty());
        assertTrue(context.getBeansOfType(org.springframework.ai.chat.model.ChatModel.class).isEmpty());
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        db = context.getBean(JdbcTemplate.class);
        json = context.getBean(ObjectMapper.class);
        owner = fixture();
        other = fixture();
        assertNotEquals(owner.userId(), other.userId());
    }
    @AfterEach void close() { if (context != null) context.close(); }

    private long insert(String sql, Object... parameters) {
        var key = new GeneratedKeyHolder();
        db.update(connection -> {
            var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int index = 0; index < parameters.length; index++) statement.setObject(index + 1, parameters[index]);
            return statement;
        }, key);
        assertNotNull(key.getKey(), "Fixture INSERT did not return its generated ID");
        long id = key.getKey().longValue();
        assertTrue(id > 0);
        return id;
    }
    private MockHttpSession session(long userId, String loginId) {
        var principal = new SobokPrincipal(userId, loginId, "session-fixture");
        var authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        var session = new MockHttpSession();
        session.setAttribute(SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(authentication));
        return session;
    }
    private Fixture fixture() throws Exception {
        String loginId = "wd_" + UUID.randomUUID().toString().replace("-", "");
        String hash = context.getBean(PasswordEncoder.class).encode(PASSWORD);
        long userId = insert("INSERT INTO users(login_id,password_hash,age) VALUES (?,?,25)", loginId, hash);
        assertEquals(loginId, db.queryForObject("SELECT login_id FROM users WHERE user_id=?", String.class, userId));
        var current = new Fixture(userId, loginId, session(userId, loginId));
        long parent = insert("INSERT INTO categories(user_id,name) VALUES (?,'탈퇴 검사 상위')", userId);
        long child = insert("INSERT INTO categories(user_id,parent_id,name,default_spending_type) VALUES (?,?,'탈퇴 검사 하위','VARIABLE')", userId, parent);
        long publicChild = db.queryForObject("SELECT category_id FROM categories WHERE user_id IS NULL AND name='배달'", Long.class);
        db.update("INSERT INTO category_preferences(user_id,category_id,default_spending_type) VALUES (?,?,'FIXED'),(?,?,'VARIABLE')",
                userId, child, userId, publicChild);
        for (String month : List.of("2024-01", "2024-02"))
            write(current.session(), put("/api/goals/" + month), json.createObjectNode().put("targetAmount", 100000), null, 200);
        var receipt = payment("RECEIPT", 10000, publicChild);
        receipt.remove("category");
        var items = receipt.putArray("items");
        items.addObject().put("itemName", "개인 분류 상품").put("quantity", 2).put("unitPrice", 4000).put("itemAmount", 6000)
                .putObject("category").put("categoryId", child).put("spendingType", "VARIABLE");
        items.addObject().put("itemName", "공통 분류 상품").put("quantity", 1).put("unitPrice", 4000).put("itemAmount", 4000)
                .putObject("category").put("categoryId", publicChild).put("spendingType", "FIXED");
        long original = create(current, receipt);
        long item = read(current.session(), "/api/expenses/" + original).at("/items/0/itemId").asLong();
        assertTrue(item > 0);
        var refund = json.createObjectNode().put("originalExpenseId", original).put("transactionType", "REFUND").put("date", "2024-02-11")
                .put("amount", 2000).put("expectedRemaining", 10000);
        refund.putArray("items").addObject().put("itemId", item).put("amount", 2000);
        write(current.session(), post("/api/expenses"), refund, null, 201);
        long cancelled = create(current, receipt);
        var cancel = json.createObjectNode().put("originalExpenseId", cancelled).put("transactionType", "CANCEL").put("amount", 10000).put("expectedRemaining", 10000);
        cancel.putArray("items");
        write(current.session(), post("/api/expenses"), cancel, null, 201);
        create(current, payment("MANUAL", 5000, publicChild));
        var snapshot = snapshot(userId);
        assertEquals(5, snapshot.get("expenses").size());
        assertEquals(7, snapshot.get("items").size());
        assertEquals(3, snapshot.get("requests").size());
        assertEquals(2, snapshot.get("categories").size());
        assertEquals(2, snapshot.get("goals").size());
        assertEquals(2, snapshot.get("preferences").size());
        return current;
    }
    private ObjectNode payment(String source, long amount, long category) {
        var body = json.createObjectNode().put("sourceType", source).put("confirmed", true)
                .put("merchantName", "탈퇴 검사 거래").put("spentAt", "2024-02-10T12:00:00").put("totalAmount", amount);
        body.putObject("category").put("categoryId", category).put("spendingType", "VARIABLE");
        body.putArray("items"); return body;
    }
    private long create(Fixture fixture, ObjectNode body) throws Exception {
        return data(write(fixture.session(), post("/api/expenses"), body, UUID.randomUUID().toString(), 201)).get("expenseId").asLong();
    }
    private JsonNode data(MockHttpServletResponse response) throws Exception { return json.readTree(response.getContentAsByteArray()).get("data"); }
    private JsonNode read(MockHttpSession session, String url) throws Exception {
        var response = mvc.perform(get(url).session(session)).andReturn().getResponse();
        assertEquals(200, response.getStatus(), "GET " + url + " -> " + response.getContentAsString());
        return data(response);
    }
    private MockHttpServletRequestBuilder authorized(MockHttpSession session, MockHttpServletRequestBuilder request, ObjectNode body, String key) throws Exception {
        var csrf = read(session, "/api/users/csrf");
        request.session(session).header(csrf.get("headerName").asText(), csrf.get("token").asText());
        if (body != null) request.contentType("application/json").content(body.toString());
        if (key != null) request.header("Idempotency-Key", key);
        return request;
    }
    private MockHttpServletResponse write(MockHttpSession session, MockHttpServletRequestBuilder request, ObjectNode body, String key, int expectedStatus) throws Exception {
        var response = mvc.perform(authorized(session, request, body, key)).andReturn().getResponse();
        assertEquals(expectedStatus, response.getStatus(), "Write response -> " + response.getContentAsString());
        return response;
    }
    private ObjectNode withdrawal(String password, boolean confirmed) {
        return json.createObjectNode().put("password", password).put("confirmed", confirmed);
    }
    private Map<String, List<Map<String, Object>>> snapshot(long userId) {
        var result = new LinkedHashMap<String, List<Map<String, Object>>>();
        result.put("users", db.queryForList("SELECT * FROM users WHERE user_id=?", userId));
        result.put("goals", db.queryForList("SELECT * FROM monthly_goals WHERE user_id=? ORDER BY goal_id", userId));
        result.put("categories", db.queryForList("SELECT * FROM categories WHERE user_id=? ORDER BY category_id", userId));
        result.put("preferences", db.queryForList("SELECT * FROM category_preferences WHERE user_id=? ORDER BY category_id", userId));
        result.put("expenses", db.queryForList("SELECT * FROM expenses WHERE user_id=? ORDER BY expense_id", userId));
        result.put("items", db.queryForList("SELECT i.* FROM expense_items i JOIN expenses e ON e.expense_id=i.expense_id WHERE e.user_id=? ORDER BY i.item_id", userId));
        result.put("requests", db.queryForList("SELECT * FROM expense_save_requests WHERE user_id=? ORDER BY request_key", userId));
        return result;
    }
    private List<Map<String, Object>> commonCategories() {
        return db.queryForList("SELECT * FROM categories WHERE user_id IS NULL ORDER BY category_id");
    }
    private void assertEmptyAccount(long userId) {
        snapshot(userId).forEach((table, rows) -> assertTrue(rows.isEmpty(), table + " was not deleted"));
    }

    @Test void successfulWithdrawalDeletesAllOwnedDataPreservesOthersAndInvalidatesSessions() throws Exception {
        var oldOwner = snapshot(owner.userId());
        var otherBefore = snapshot(other.userId());
        var commonBefore = commonCategories();
        var anotherOwnerSession = session(owner.userId(), owner.loginId());
        var response = write(owner.session(), delete("/api/users/me"), withdrawal(PASSWORD, true), null, 204);
        assertTrue(owner.session().isInvalid());
        assertNotNull(response.getCookie("JSESSIONID"));
        assertEquals(0, response.getCookie("JSESSIONID").getMaxAge());
        assertEmptyAccount(owner.userId());
        // Check original item IDs directly as well, so an orphan cannot hide behind the join.
        for (var row : oldOwner.get("items"))
            assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM expense_items WHERE item_id=?", Integer.class, row.get("item_id")));
        assertEquals(otherBefore, snapshot(other.userId()));
        assertEquals(commonBefore, commonCategories());
        assertEquals(other.loginId(), read(other.session(), "/api/users/me").get("loginId").asText());
        var denied = mvc.perform(get("/api/users/me").session(anotherOwnerSession)).andReturn().getResponse();
        assertEquals(401, denied.getStatus());
        assertEquals("ACCOUNT_WITHDRAWN", json.readTree(denied.getContentAsByteArray()).get("code").asText());
        assertTrue(anotherOwnerSession.isInvalid());
        // Real authentication rejects the deleted account, then signup creates an empty new account.
        var anonymous = new MockHttpSession();
        write(anonymous, post("/api/users/login"), json.createObjectNode().put("loginId", owner.loginId()).put("password", PASSWORD), null, 401);
        var signup = json.createObjectNode().put("loginId", owner.loginId()).put("password", PASSWORD)
                .put("passwordConfirm", PASSWORD).put("age", 25).put("targetAmount", 100000);
        long newUser = data(write(anonymous, post("/api/users"), signup, null, 201)).get("userId").asLong();
        assertNotEquals(owner.userId(), newUser);
        var newData = snapshot(newUser);
        for (String table : List.of("expenses", "items", "requests", "categories", "preferences"))
            assertTrue(newData.get(table).isEmpty(), table + " was restored unexpectedly");
        assertEquals(1, newData.get("goals").size(), "Only the new signup goal should exist");
        assertEquals(otherBefore, snapshot(other.userId()));
    }
    @Test void wrongPasswordLeavesEveryRowAndSessionUnchanged() throws Exception {
        var before = snapshot(owner.userId());
        var otherBefore = snapshot(other.userId());
        var commonBefore = commonCategories();
        var response = write(owner.session(), delete("/api/users/me"), withdrawal("wrong-password", true), null, 400);
        assertEquals("INVALID_WITHDRAWAL_PASSWORD", json.readTree(response.getContentAsByteArray()).get("code").asText());
        assertEquals(before, snapshot(owner.userId()));
        assertEquals(otherBefore, snapshot(other.userId()));
        assertEquals(commonBefore, commonCategories());
        assertFalse(owner.session().isInvalid());
        read(owner.session(), "/api/users/me");
    }
    @Test void missingCsrfOrDeletionConsentCannotChangeAnyRows() throws Exception {
        var before = snapshot(owner.userId());
        var otherBefore = snapshot(other.userId());
        var response = mvc.perform(delete("/api/users/me").session(owner.session()).contentType("application/json")
                .content(withdrawal(PASSWORD, true).toString())).andReturn().getResponse();
        assertEquals(403, response.getStatus());
        assertEquals(before, snapshot(owner.userId()));
        write(owner.session(), delete("/api/users/me"), withdrawal(PASSWORD, false), null, 400);
        assertEquals(before, snapshot(owner.userId()));
        assertEquals(otherBefore, snapshot(other.userId()));
        assertFalse(owner.session().isInvalid());
    }
    @Test void failureAtTheFinalUserDeleteRollsBackAllEarlierDeletesAndReferenceUpdates() throws Exception {
        var before = snapshot(owner.userId());
        var otherBefore = snapshot(other.userId());
        var commonBefore = commonCategories();
        String trigger = "withdrawal_fail_" + owner.userId();
        db.execute("CREATE TRIGGER " + trigger + " BEFORE DELETE ON users FOR EACH ROW BEGIN "
                + "IF OLD.user_id = " + owner.userId() + " THEN SIGNAL SQLSTATE '45000' "
                + "SET MESSAGE_TEXT = 'forced withdrawal rollback'; END IF; END");
        try {
            var request = authorized(owner.session(), delete("/api/users/me"), withdrawal(PASSWORD, true), null);
            var failure = assertThrows(jakarta.servlet.ServletException.class, () -> mvc.perform(request));
            Throwable root = failure;
            while (root.getCause() != null) root = root.getCause();
            assertTrue(root instanceof java.sql.SQLException, root.toString());
            assertEquals("45000", ((java.sql.SQLException) root).getSQLState());
            assertTrue(root.getMessage().contains("forced withdrawal rollback"));
            assertEquals(before, snapshot(owner.userId()), "All rows, links and timestamps must be restored");
            assertEquals(otherBefore, snapshot(other.userId()));
            assertEquals(commonBefore, commonCategories());
            assertFalse(owner.session().isInvalid(), "Failed withdrawal must not log out the user");
            read(owner.session(), "/api/users/me");
        } finally {
            db.execute("DROP TRIGGER IF EXISTS " + trigger);
        }
        // After removing the test-only failure, the same account can withdraw normally.
        write(owner.session(), delete("/api/users/me"), withdrawal(PASSWORD, true), null, 204);
        assertEmptyAccount(owner.userId());
        assertEquals(otherBefore, snapshot(other.userId()));
    }
}
