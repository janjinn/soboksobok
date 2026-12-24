package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.Statement;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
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

/** Real concurrent HTTP handlers and separate DB transactions. No outer test transaction or AI. */
@EnabledIfSystemProperty(named = "sobok.mysql.it", matches = "true")
class ConcurrentTransactionIntegrationTests {
    private static final String PASSWORD = "ConcurrencyFixture123!";
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private JdbcTemplate db;
    private ObjectMapper json;
    private DataSource dataSource;
    private long owner, other, child;
    private Map<String, List<Map<String, Object>>> otherBefore;
    private List<Map<String, Object>> commonBefore;
    private record Result(int status, JsonNode body) {
        long expenseId() { return body.at("/data/expenseId").asLong(); }
        String code() { return body.path("code").asText(); }
    }
    @BeforeEach void setup() throws Exception {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(TransactionAggregationIntegrationTests.TestConfig.class);
        context.refresh();
        assertTrue(context.getBeansOfType(com.ssafy.sobok.ai.ExpenseAiClient.class).isEmpty());
        assertTrue(context.getBeansOfType(org.springframework.ai.chat.model.ChatModel.class).isEmpty());
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class), new DiscardResponseAfterCommit()).build();
        db = context.getBean(JdbcTemplate.class);
        json = context.getBean(ObjectMapper.class);
        dataSource = context.getBean(DataSource.class);
        owner = addUser(); other = addUser();
        child = db.queryForObject("SELECT category_id FROM categories WHERE user_id IS NULL AND name='배달'", Long.class);
        var otherResult = perform(prepare(other, post("/api/expenses"), payment(1111), UUID.randomUUID().toString()));
        assertEquals(201, otherResult.status());
        assertEquals(1, db.queryForObject("SELECT @@performance_schema", Integer.class), "The isolated server must enable performance_schema");
        otherBefore = snapshot(other);
        commonBefore = db.queryForList("SELECT * FROM categories WHERE user_id IS NULL ORDER BY category_id");
    }
    @AfterEach void close() { if (context != null) context.close(); }
    private long addUser() {
        var key = new GeneratedKeyHolder();
        String login = "cc_" + UUID.randomUUID().toString().replace("-", "");
        String hash = context.getBean(PasswordEncoder.class).encode(PASSWORD);
        db.update(connection -> {
            var statement = connection.prepareStatement("INSERT INTO users(login_id,password_hash) VALUES (?,?)", Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, login); statement.setString(2, hash); return statement;
        }, key);
        assertNotNull(key.getKey());
        long id = key.getKey().longValue();
        assertTrue(id > 0);
        assertEquals(login, db.queryForObject("SELECT login_id FROM users WHERE user_id=?", String.class, id));
        return id;
    }
    private MockHttpSession session(long userId) {
        var principal = new SobokPrincipal(userId, "fixture", "session-only");
        var authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        var session = new MockHttpSession();
        session.setAttribute(SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(authentication));
        return session;
    }
    private Result perform(MockHttpServletRequestBuilder request) throws Exception {
        var response = mvc.perform(request).andReturn().getResponse();
        return new Result(response.getStatus(), response.getContentAsByteArray().length == 0
                ? json.nullNode() : json.readTree(response.getContentAsByteArray()));
    }
    private MockHttpServletRequestBuilder prepare(long userId, MockHttpServletRequestBuilder request, ObjectNode body, String key) throws Exception {
        // Separate session/token/builder for every worker, all prepared before racing with withdrawal.
        var session = session(userId);
        var token = perform(get("/api/users/csrf").session(session));
        assertEquals(200, token.status());
        var csrf = token.body().get("data");
        request.session(session).header(csrf.get("headerName").asText(), csrf.get("token").asText());
        if (body != null) request.contentType("application/json").content(body.toString());
        if (key != null) request.header("Idempotency-Key", key);
        return request;
    }
    private ObjectNode payment(long amount) {
        var body = json.createObjectNode().put("sourceType", "MANUAL").put("confirmed", true)
                .put("merchantName", "동시성 검사").put("spentAt", "2024-02-10T12:00:00").put("totalAmount", amount);
        body.putObject("category").put("categoryId", child).put("spendingType", "VARIABLE");
        body.putArray("items"); return body;
    }
    private ObjectNode receipt() {
        var body = payment(10000); body.put("sourceType", "RECEIPT"); body.remove("category");
        var items = body.putArray("items");
        items.addObject().put("itemName", "상품 A").put("quantity", 2).put("unitPrice", 4000).put("itemAmount", 6000)
                .putObject("category").put("categoryId", child).put("spendingType", "VARIABLE");
        items.addObject().put("itemName", "상품 B").put("quantity", 1).put("unitPrice", 4000).put("itemAmount", 4000)
                .putObject("category").put("categoryId", child).put("spendingType", "FIXED");
        return body;
    }
    private MockHttpServletRequestBuilder save(String key, ObjectNode body) throws Exception {
        return prepare(owner, post("/api/expenses"), body, key);
    }
    private MockHttpServletRequestBuilder withdraw() throws Exception {
        return prepare(owner, delete("/api/users/me"), json.createObjectNode().put("password", PASSWORD).put("confirmed", true), null);
    }
    private ObjectNode refund(long id, long amount, long remaining) {
        var body = json.createObjectNode().put("originalExpenseId", id).put("transactionType", "REFUND").put("amount", amount)
                .put("expectedRemaining", remaining).put("date", "2024-02-11");
        body.putArray("items"); return body;
    }
    private long create(ObjectNode body) throws Exception {
        var result = perform(save(UUID.randomUUID().toString(), body));
        assertEquals(201, result.status(), result.body().toString());
        assertTrue(result.expenseId() > 0); return result.expenseId();
    }

    /** Hold a real row lock until every worker is observably blocked on that same account. */
    private List<Result> race(List<MockHttpServletRequestBuilder> requests) throws Exception {
        var executor = Executors.newFixedThreadPool(requests.size(), task -> {
            var thread = new Thread(task, "sobok-it-worker");
            thread.setDaemon(true); // A failed timeout assertion must not leave the test JVM hanging.
            return thread;
        });
        var futures = new ArrayList<Future<Result>>();
        try (var gate = dataSource.getConnection()) {
            gate.setAutoCommit(false);
            try {
                long connectionId;
                try (var statement = gate.createStatement(); var rs = statement.executeQuery("SELECT CONNECTION_ID()")) {
                    assertTrue(rs.next()); connectionId = rs.getLong(1);
                }
                long threadId = db.queryForObject("SELECT THREAD_ID FROM performance_schema.threads WHERE PROCESSLIST_ID=?", Long.class, connectionId);
                try (var lock = gate.prepareStatement("SELECT user_id FROM users WHERE user_id=? FOR UPDATE")) {
                    lock.setLong(1, owner);
                    try (var rs = lock.executeQuery()) { assertTrue(rs.next()); }
                }
                var start = new CyclicBarrier(requests.size() + 1);
                for (var request : requests) futures.add(executor.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return perform(request);
                }));
                start.await(10, TimeUnit.SECONDS);
                long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
                long waiting = 0;
                do {
                    waiting = db.queryForObject("SELECT COUNT(DISTINCT REQUESTING_THREAD_ID) FROM performance_schema.data_lock_waits WHERE BLOCKING_THREAD_ID=?", Long.class, threadId);
                    if (waiting >= requests.size()) break;
                    if (futures.stream().anyMatch(Future::isDone)) {
                        var early = new ArrayList<Result>();
                        for (var future : futures) if (future.isDone()) early.add(future.get());
                        fail("A worker finished before joining the database lock race: " + early);
                    }
                    Thread.sleep(20);
                } while (System.nanoTime() < deadline);
                assertTrue(waiting >= requests.size(), "Workers must overlap on actual MySQL row locks; observed=" + waiting);
                gate.commit();
                var results = new ArrayList<Result>();
                deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
                for (var future : futures) {
                    long remaining = deadline - System.nanoTime();
                    assertTrue(remaining > 0, "Concurrent requests timed out");
                    results.add(future.get(remaining, TimeUnit.NANOSECONDS));
                }
                return results;
            } finally {
                gate.rollback(); // Also release locks if an assertion or worker fails.
            }
        } finally {
            for (var future : futures) if (!future.isDone()) future.cancel(true);
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS), "Concurrent workers did not stop");
        }
    }
    private long count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE user_id=?", Long.class, owner);
    }
    private long itemCount() {
        return db.queryForObject("SELECT COUNT(*) FROM expense_items i JOIN expenses e ON e.expense_id=i.expense_id WHERE e.user_id=?", Long.class, owner);
    }
    private void assertNet(long expected) throws Exception {
        var result = perform(get("/api/dashboard/summary?year=2024&month=2").session(session(owner)));
        assertEquals(200, result.status(), result.body().toString());
        assertEquals(expected, result.body().at("/data/totalAmount").asLong());
    }
    private Map<String, List<Map<String, Object>>> snapshot(long userId) {
        var result = new LinkedHashMap<String, List<Map<String, Object>>>();
        result.put("user", db.queryForList("SELECT * FROM users WHERE user_id=?", userId));
        result.put("expenses", db.queryForList("SELECT * FROM expenses WHERE user_id=? ORDER BY expense_id", userId));
        result.put("items", db.queryForList("SELECT i.* FROM expense_items i JOIN expenses e ON e.expense_id=i.expense_id WHERE e.user_id=? ORDER BY i.item_id", userId));
        result.put("requests", db.queryForList("SELECT * FROM expense_save_requests WHERE user_id=? ORDER BY request_key", userId));
        result.put("categories", db.queryForList("SELECT * FROM categories WHERE user_id=? ORDER BY category_id", userId));
        result.put("preferences", db.queryForList("SELECT * FROM category_preferences WHERE user_id=? ORDER BY category_id", userId));
        result.put("goals", db.queryForList("SELECT * FROM monthly_goals WHERE user_id=? ORDER BY goal_id", userId));
        return result;
    }
    private void assertOthersAndReferencesUnchanged() {
        assertEquals(otherBefore, snapshot(other));
        assertEquals(commonBefore, db.queryForList("SELECT * FROM categories WHERE user_id IS NULL ORDER BY category_id"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM expense_items i LEFT JOIN expenses e ON e.expense_id=i.expense_id WHERE e.expense_id IS NULL", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM expenses e LEFT JOIN users u ON u.user_id=e.user_id WHERE u.user_id IS NULL", Integer.class));
    }
    private void assertWithdrawn() throws Exception {
        snapshot(owner).forEach((name, rows) -> assertTrue(rows.isEmpty(), name + " survived withdrawal"));
        var response = perform(get("/api/users/me").session(session(owner)));
        assertEquals(401, response.status());
        assertEquals("ACCOUNT_WITHDRAWN", response.code());
        assertOthersAndReferencesUnchanged();
    }
    private void assertOneSuccessOneConflict(List<Result> results, int successStatus) {
        assertEquals(1, results.stream().filter(r -> r.status() == successStatus).count(), results.toString());
        assertEquals(1, results.stream().filter(r -> r.status() == 409).count(), results.toString());
    }
    @Test void fourIdenticalSavesCreateOneReceiptIncludingUppercaseKeyRetry() throws Exception {
        String key = UUID.randomUUID().toString();
        var requests = new ArrayList<MockHttpServletRequestBuilder>();
        for (int i = 0; i < 4; i++) requests.add(save(i % 2 == 0 ? key : key.toUpperCase(Locale.ROOT), receipt()));
        var results = race(requests);
        for (var result : results) assertEquals(201, result.status(), result.body().toString());
        assertEquals(1, results.stream().map(Result::expenseId).distinct().count());
        assertEquals(1, count("expenses")); assertEquals(1, count("expense_save_requests")); assertEquals(2, itemCount());
        assertNet(10000); assertOthersAndReferencesUnchanged();
    }
    @Test void sameKeyWithDifferentBodiesHasOnlyOneWinner() throws Exception {
        String key = UUID.randomUUID().toString();
        var results = race(List.of(save(key, payment(5000)), save(key, payment(7000))));
        assertOneSuccessOneConflict(results, 201);
        var rejected = results.stream().filter(r -> r.status() == 409).findFirst().orElseThrow();
        assertEquals("IDEMPOTENCY_KEY_REUSED", rejected.code());
        assertEquals(1, count("expenses")); assertEquals(1, count("expense_save_requests"));
        assertNet(results.get(0).status() == 201 ? 5000 : 7000); assertOthersAndReferencesUnchanged();
    }
    @Test void distinctRequestKeysPreserveBothLegitimatePayments() throws Exception {
        var results = race(List.of(save(UUID.randomUUID().toString(), payment(5000)), save(UUID.randomUUID().toString(), payment(7000))));
        for (var result : results) assertEquals(201, result.status(), result.body().toString());
        assertEquals(2, results.stream().map(Result::expenseId).distinct().count());
        assertEquals(2, count("expenses")); assertEquals(2, count("expense_save_requests"));
        assertNet(12000); assertOthersAndReferencesUnchanged();
    }
    @Test void committedResponseLossThenConcurrentRetriesReturnTheOriginalReceipt() throws Exception {
        String key = UUID.randomUUID().toString();
        var request = save(key, receipt()).header("X-Test-Discard-Response", "true");
        var failure = assertThrows(Exception.class, () -> mvc.perform(request));
        Throwable cause = failure;
        while (cause.getCause() != null) cause = cause.getCause();
        assertInstanceOf(IOException.class, cause);
        assertEquals("test response discarded after commit", cause.getMessage());
        assertEquals(1, count("expenses")); assertEquals(1, count("expense_save_requests")); assertEquals(2, itemCount());
        long original = db.queryForObject("SELECT expense_id FROM expense_save_requests WHERE user_id=? AND request_key=?", Long.class, owner, key);
        var results = race(List.of(save(key, receipt()), save(key, receipt())));
        for (var result : results) { assertEquals(201, result.status()); assertEquals(original, result.expenseId()); }
        assertEquals(1, count("expenses")); assertEquals(1, count("expense_save_requests")); assertEquals(2, itemCount());
        assertNet(10000); assertOthersAndReferencesUnchanged();
    }
    @Test void simultaneousRefundsCannotExceedThePaymentBalance() throws Exception {
        long id = create(payment(10000));
        String path = "/api/expenses";
        var results = race(List.of(prepare(owner, post(path), refund(id, 7000, 10000), null), prepare(owner, post(path), refund(id, 7000, 10000), null)));
        assertOneSuccessOneConflict(results, 201);
        assertEquals("BALANCE_CHANGED", results.stream().filter(r -> r.status() == 409).findFirst().orElseThrow().code());
        assertEquals(2, count("expenses"));
        assertEquals(7000, db.queryForObject("SELECT SUM(total_amount) FROM expenses WHERE user_id=? AND transaction_type='REFUND'", Long.class, owner));
        assertNet(3000); assertOthersAndReferencesUnchanged();
    }
    @Test void concurrentSaveAndWithdrawalLeaveNoOwnedRows() throws Exception {
        var results = race(List.of(save(UUID.randomUUID().toString(), receipt()), withdraw()));
        assertEquals(204, results.get(1).status(), results.toString());
        assertTrue(results.get(0).status() == 201 || results.get(0).status() == 401, results.toString());
        assertWithdrawn();
    }
    @Test void concurrentItemRefundAndWithdrawalLeaveNoOrphanedItems() throws Exception {
        long id = create(receipt());
        long item = db.queryForObject("SELECT MIN(item_id) FROM expense_items WHERE expense_id=?", Long.class, id);
        var refund = refund(id, 2000, 10000);
        refund.withArray("items").addObject().put("itemId", item).put("amount", 2000);
        var results = race(List.of(prepare(owner, post("/api/expenses"), refund, null), withdraw()));
        assertEquals(204, results.get(1).status(), results.toString());
        assertTrue(results.get(0).status() == 201 || results.get(0).status() == 401, results.toString());
        assertWithdrawn();
    }
    @Test void concurrentWithdrawalRequestsDeleteTheAccountOnlyOnce() throws Exception {
        create(receipt());
        var results = race(List.of(withdraw(), withdraw()));
        assertEquals(1, results.stream().filter(r -> r.status() == 204).count(), results.toString());
        assertEquals(1, results.stream().filter(r -> r.status() == 401).count(), results.toString());
        assertWithdrawn();
    }

    /** Test-only transport fault: buffer the body, let the real handler/transaction finish, then lose it. */
    private static class DiscardResponseAfterCommit implements Filter {
        @Override public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws IOException, ServletException {
            var http = (HttpServletRequest) request;
            if (!"true".equals(http.getHeader("X-Test-Discard-Response"))) { chain.doFilter(request, response); return; }
            var sink = new ByteArrayOutputStream();
            var stream = new ServletOutputStream() {
                @Override public boolean isReady() { return true; }
                @Override public void setWriteListener(WriteListener listener) {}
                @Override public void write(int value) { sink.write(value); }
                @Override public void write(byte[] bytes, int offset, int length) { sink.write(bytes, offset, length); }
            };
            var wrapped = new HttpServletResponseWrapper((HttpServletResponse) response) {
                @Override public ServletOutputStream getOutputStream() { return stream; }
                @Override public PrintWriter getWriter() { return new PrintWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8)); }
            };
            chain.doFilter(request, wrapped);
            if (wrapped.getStatus() != 201) throw new ServletException("Expected a committed create before discarding the response; status=" + wrapped.getStatus());
            throw new IOException("test response discarded after commit");
        }
    }
}
