package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import java.sql.Statement;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.*;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.apache.ibatis.session.SqlSessionFactory;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.ssafy.sobok.config.SecurityConfig;
import com.ssafy.sobok.controller.*;
import com.ssafy.sobok.exception.GlobalExceptionHandler;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.*;

/** Explicit opt-in, test-only schema and real MySQL. AI beans are never registered. */
@EnabledIfSystemProperty(named = "sobok.mysql.it", matches = "true")
class TransactionAggregationIntegrationTests {
    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableTransactionManagement
    @MapperScan("com.ssafy.sobok.mapper")
    @Import({SecurityConfig.class, GlobalExceptionHandler.class, ExpenseController.class,
        UserController.class, GoalController.class, DashboardController.class,
        ConsumptionAnalysisController.class, SavingsGuideController.class,
        MonthlyReportController.class, GoalPerformanceController.class,
        ExpenseService.class, ExpenseSaveValidator.class, UserService.class, WithdrawalService.class,
        GoalService.class, DashboardService.class, ConsumptionAnalysisService.class,
        SavingsGuideCalculator.class, SavingsGuideService.class, MonthlyReportService.class,
        GoalPerformanceService.class})
    static class TestConfig {
        @Bean DataSource dataSource() {
            String url = System.getProperty("sobok.test.jdbc-url", System.getenv().getOrDefault("SOBOK_TEST_JDBC_URL", ""));
            if (!url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/soboksobok_test_[a-z0-9_]+(?:\\?.*)?"))
                throw new IllegalArgumentException("Only an isolated loopback soboksobok_test_* schema is allowed");
            var ds = new DriverManagerDataSource();
            ds.setDriverClassName("com.mysql.cj.jdbc.Driver");
            ds.setUrl(url);
            ds.setUsername(System.getProperty("sobok.test.username", "root"));
            ds.setPassword(System.getProperty("sobok.test.password", ""));
            return ds;
        }
        @Bean SqlSessionFactory sqlSessionFactory(DataSource ds) throws Exception {
            var configuration = new org.apache.ibatis.session.Configuration();
            configuration.setMapUnderscoreToCamelCase(true);
            var factory = new SqlSessionFactoryBean();
            factory.setDataSource(ds);
            factory.setConfiguration(configuration);
            factory.setMapperLocations(new PathMatchingResourcePatternResolver().getResources("classpath:/mapper/*.xml"));
            return factory.getObject();
        }
        @Bean DataSourceTransactionManager transactionManager(DataSource ds) { return new DataSourceTransactionManager(ds); }
        @Bean ObjectMapper objectMapper() { return new ObjectMapper().registerModule(new JavaTimeModule()); }
        @Bean JdbcTemplate jdbcTemplate(DataSource ds) { return new JdbcTemplate(ds); }
    }
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private JdbcTemplate db;
    private ObjectMapper json;
    private MockHttpSession ownerSession;
    private MockHttpSession otherSession;
    private long owner, other, dining, coffee;
    private static final String MONTH = "2024-02";
    @BeforeEach void setup() throws Exception {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(TestConfig.class);
        context.refresh();
        assertTrue(context.getBeansOfType(com.ssafy.sobok.ai.ExpenseAiClient.class).isEmpty());
        assertTrue(context.getBeansOfType(org.springframework.ai.chat.model.ChatModel.class).isEmpty());
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        db = context.getBean(JdbcTemplate.class);
        json = context.getBean(ObjectMapper.class);
        owner = addUser(); other = addUser();
        ownerSession = session(owner); otherSession = session(other);
        dining = category("배달"); coffee = category("카페·음료");
        write(ownerSession, put("/api/goals/" + MONTH), json.createObjectNode().put("targetAmount", 8000), null, 200);
        // A large transaction from another owner must never contaminate any aggregate.
        create(otherSession, manual(900000, "2024-02-03T12:00:00"));
    }
    @AfterEach void close() { if (context != null) context.close(); }
    private long addUser() {
        String loginId = "it_" + UUID.randomUUID().toString().replace("-", "");
        var key = new GeneratedKeyHolder();
        db.update(connection -> {
            var statement = connection.prepareStatement(
                    "INSERT INTO users(login_id,password_hash) VALUES (?, 'fixture-only')",
                    Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, loginId);
            return statement;
        }, key);
        assertNotNull(key.getKey(), "Fixture INSERT must return its generated user ID");
        long userId = key.getKey().longValue();
        assertTrue(userId > 0, "Fixture user ID must be positive");
        assertEquals(loginId, db.queryForObject("SELECT login_id FROM users WHERE user_id=?", String.class, userId));
        return userId;
    }
    private MockHttpSession session(long userId) {
        var principal = new SobokPrincipal(userId, "fixture", "fixture-only");
        var authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        var session = new MockHttpSession();
        session.setAttribute(SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(authentication));
        return session;
    }
    private long category(String name) {
        return db.queryForObject("SELECT category_id FROM categories WHERE user_id IS NULL AND name=?", Long.class, name);
    }
    private ObjectNode manual(long amount, String date) {
        var body = json.createObjectNode().put("sourceType", "MANUAL").put("confirmed", true)
                .put("merchantName", "통합 검사").put("spentAt", date).put("totalAmount", amount);
        body.putObject("category").put("categoryId", dining).put("spendingType", "VARIABLE");
        body.putArray("items");
        return body;
    }
    private ObjectNode receipt() {
        var body = manual(10000, "2024-02-10T12:00:00");
        body.put("sourceType", "RECEIPT"); body.remove("category");
        var items = body.putArray("items");
        items.addObject().put("itemName", "할인 배달").put("quantity", 2).put("unitPrice", 4000).put("itemAmount", 6000)
                .putObject("category").put("categoryId", dining).put("spendingType", "VARIABLE");
        items.addObject().put("itemName", "음료").put("quantity", 1).put("unitPrice", 4000).put("itemAmount", 4000)
                .putObject("category").put("categoryId", coffee).put("spendingType", "FIXED");
        return body;
    }
    private JsonNode write(MockHttpSession session, MockHttpServletRequestBuilder request, ObjectNode body, String key, int status) throws Exception {
        var csrf = read(session, "/api/users/csrf");
        request.session(session).header(csrf.get("headerName").asText(), csrf.get("token").asText());
        if (body != null) request.contentType("application/json").content(body.toString());
        if (key != null) request.header("Idempotency-Key", key);
        var response = mvc.perform(request).andExpect(status().is(status)).andReturn().getResponse();
        return response.getContentAsByteArray().length == 0 ? json.nullNode() : json.readTree(response.getContentAsByteArray()).get("data");
    }
    private JsonNode read(MockHttpSession session, String url) throws Exception {
        var response = mvc.perform(get(url).session(session)).andReturn().getResponse();
        assertEquals(200, response.getStatus(), "GET " + url + " -> " + response.getContentAsString());
        return json.readTree(response.getContentAsByteArray()).get("data");
    }
    private long create(MockHttpSession session, ObjectNode body) throws Exception {
        return write(session, post("/api/expenses"), body, UUID.randomUUID().toString(), 201).get("expenseId").asLong();
    }
    private String query(String path, String month) {
        return path + "?year=" + month.substring(0, 4) + "&month=" + Integer.parseInt(month.substring(5));
    }
    private long sum(JsonNode rows) { long sum = 0; for (var row : rows) sum += row.get("amount").asLong(); return sum; }
    private void assertAggregates(String month, long expected, long fixed, long variable) throws Exception {
        var summary = read(ownerSession, query("/api/dashboard/summary", month));
        assertEquals(expected, summary.get("totalAmount").asLong(), "dashboard " + month);
        assertEquals(expected, sum(read(ownerSession, query("/api/dashboard/daily", month))), "daily");
        assertEquals(expected, sum(read(ownerSession, query("/api/dashboard/categories", month))), "categories");
        var types = read(ownerSession, query("/api/dashboard/spending-types", month));
        assertEquals(expected, sum(types), "types");
        for (var row : types) {
            if (row.get("tag").asText().equals("FIXED")) assertEquals(fixed, row.get("amount").asLong());
            if (row.get("tag").asText().equals("VARIABLE")) assertEquals(variable, row.get("amount").asLong());
        }
        var analysis = read(ownerSession, query("/api/dashboard/analysis", month));
        assertEquals(expected, analysis.get("totalAmount").asLong(), "analysis");
        var guide = read(ownerSession, query("/api/savings/guide", month));
        assertEquals(expected, guide.get("totalAmount").asLong(), "guide");
        var report = read(ownerSession, query("/api/reports/monthly", month));
        assertEquals(expected, report.at("/overview/totalAmount").asLong(), "report overview");
        assertEquals(expected, report.at("/analysis/totalAmount").asLong(), "report analysis");
        assertEquals(expected, report.at("/savings/totalAmount").asLong(), "report guide");
        var performance = read(ownerSession, query("/api/goals/performance", month));
        var last = performance.get("months").get(11);
        assertEquals(month, last.get("yearMonth").asText());
        assertEquals(expected, last.get("totalAmount").asLong(), "performance");
        if (!month.equals(MONTH)) return;
        assertEquals(8000 - expected, summary.get("remainingBudget").asLong());
        assertEquals(Math.max(expected - 8000, 0), guide.get("requiredSaving").asLong());
        assertEquals(8000 - expected, report.at("/overview/remainingBudget").asLong());
        assertEquals(8000 - expected, last.get("remainingBudget").asLong());
        assertEquals(900000, read(otherSession, query("/api/dashboard/summary", MONTH)).get("totalAmount").asLong());
    }
    private ObjectNode adjustment(long id, String type, long amount, long remaining, String date) {
        var body = json.createObjectNode().put("originalExpenseId", id).put("transactionType", type).put("amount", amount).put("expectedRemaining", remaining);
        if (date != null) body.put("date", date);
        body.putArray("items"); return body;
    }
    @Test void manualLifecycleAndAdjustmentUndoKeepEveryAggregateConsistent() throws Exception {
        var body = manual(10000, "2024-02-10T12:00:00");
        String key = UUID.randomUUID().toString();
        long id = write(ownerSession, post("/api/expenses"), body, key, 201).get("expenseId").asLong();
        assertAggregates(MONTH, 10000, 0, 10000);
        assertEquals(id, write(ownerSession, post("/api/expenses"), body, key, 201).get("expenseId").asLong());
        assertAggregates(MONTH, 10000, 0, 10000);
        body.put("totalAmount", 12000);
        write(ownerSession, put("/api/expenses/" + id), body, null, 200);
        assertAggregates(MONTH, 12000, 0, 12000);
        var refund = adjustment(id, "REFUND", 2000, 12000, "2024-02-11");
        long refundId = write(ownerSession, post("/api/expenses"), refund, null, 201).asLong();
        assertAggregates(MONTH, 10000, 0, 10000);
        write(ownerSession, post("/api/expenses"), refund, null, 409);
        write(ownerSession, put("/api/expenses/" + id), body, null, 409);
        write(ownerSession, delete("/api/expenses/" + id), null, null, 409);
        assertAggregates(MONTH, 10000, 0, 10000);
        write(ownerSession, delete("/api/expenses/" + id + "/adjustments/" + refundId), null, null, 200);
        assertAggregates(MONTH, 12000, 0, 12000);
        long cancelId = write(ownerSession, post("/api/expenses"), adjustment(id, "CANCEL", 12000, 12000, null), null, 201).asLong();
        assertAggregates(MONTH, 0, 0, 0);
        assertTrue(read(ownerSession, "/api/dashboard/analysis?year=2024&month=2").get("hasCurrentData").asBoolean());
        write(ownerSession, delete("/api/expenses/" + id + "/adjustments/" + cancelId), null, null, 200);
        assertAggregates(MONTH, 12000, 0, 12000);
        write(ownerSession, delete("/api/expenses/" + id), null, null, 200);
        assertAggregates(MONTH, 0, 0, 0);
        assertFalse(read(ownerSession, "/api/dashboard/analysis?year=2024&month=2").get("hasCurrentData").asBoolean());
        write(ownerSession, post("/api/expenses"), manual(10000, "2024-02-10T12:00:00"), key, 410);
        assertAggregates(MONTH, 0, 0, 0);
    }
    @Test void itemRefundAcrossMonthsAndCancellationPreserveSavedTagsAndDiscounts() throws Exception {
        var body = receipt();
        long id = create(ownerSession, body);
        assertAggregates(MONTH, 10000, 4000, 6000);
        var detail = read(ownerSession, "/api/expenses/" + id);
        long item = detail.at("/items/0/itemId").asLong();
        var refund = adjustment(id, "REFUND", 2000, 10000, "2024-03-01");
        refund.withArray("items").addObject().put("itemId", item).put("amount", 2000);
        long refundId = write(ownerSession, post("/api/expenses"), refund, null, 201).asLong();
        assertAggregates(MONTH, 10000, 4000, 6000);
        assertAggregates("2024-03", -2000, 0, -2000);
        write(ownerSession, delete("/api/expenses/" + id + "/adjustments/" + refundId), null, null, 200);
        assertAggregates("2024-03", 0, 0, 0);
        long cancelId = write(ownerSession, post("/api/expenses"), adjustment(id, "CANCEL", 10000, 10000, null), null, 201).asLong();
        assertAggregates(MONTH, 0, 0, 0);
        write(ownerSession, delete("/api/expenses/" + id + "/adjustments/" + cancelId), null, null, 200);
        // Real item replacement, including saved fixed/variable changes.
        body.put("totalAmount", 9000);
        ((ObjectNode) body.at("/items/0")).put("itemAmount", 5000);
        ((ObjectNode) body.at("/items/1/category")).put("spendingType", "VARIABLE");
        write(ownerSession, put("/api/expenses/" + id), body, null, 200);
        assertAggregates(MONTH, 9000, 0, 9000);
        write(ownerSession, delete("/api/expenses/" + id), null, null, 200);
        assertAggregates(MONTH, 0, 0, 0);
    }
    @Test void movingAManualTransactionAcrossMonthBoundariesAndForeignWritesDoNotCorruptTotals() throws Exception {
        var body = manual(7000, "2024-02-29T23:59:59");
        long id = create(ownerSession, body);
        create(ownerSession, manual(3000, "2024-03-01T00:00:00"));
        assertAggregates(MONTH, 7000, 0, 7000);
        assertAggregates("2024-03", 3000, 0, 3000);
        body.put("spentAt", "2024-03-01T00:00:00");
        write(ownerSession, put("/api/expenses/" + id), body, null, 200);
        assertAggregates(MONTH, 0, 0, 0);
        assertAggregates("2024-03", 10000, 0, 10000);
        write(otherSession, put("/api/expenses/" + id), body, null, 404);
        write(otherSession, delete("/api/expenses/" + id), null, null, 404);
        write(otherSession, post("/api/expenses"), adjustment(id, "CANCEL", 7000, 7000, null), null, 404);
        assertAggregates("2024-03", 10000, 0, 10000);
    }
}
