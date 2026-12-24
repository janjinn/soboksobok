package com.ssafy.sobok;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.sobok.security.SobokPrincipal;
import com.fasterxml.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class CategoryApiTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired com.ssafy.sobok.mapper.AiCategoryMapper aiCategories;

    @Test
    @Transactional
    @EnabledIfEnvironmentVariable(named = "TEST_CATEGORY_SEED", matches = "true")
    void categoryPreferencesArePrivateAndMatchAi() throws Exception {
        var owner = sessionFor("tagOwner");
        var other = sessionFor("tagOther");
        Long ownerId = db.queryForObject("SELECT user_id FROM users WHERE login_id='tagOwner'", Long.class);
        Long id = db.queryForObject("SELECT category_id FROM categories WHERE name='외식' AND user_id IS NULL", Long.class);
        Long parent = db.queryForObject("SELECT parent_id FROM categories WHERE category_id=?", Long.class, id);
        String path = "/api/categories/{id}/preference";
        String fixed = "{\"spendingType\":\"FIXED\"}";
        String variable = "{\"spendingType\":\"VARIABLE\"}";
        String check = "$.data[*].children[?(@.name == '외식')].defaultSpendingType";
        write(owner, put(path, parent), fixed).andExpect(status().isNotFound());
        write(owner, put(path, id), "{\"spendingType\":\"OTHER\"}").andExpect(status().isBadRequest());
        write(owner, put(path, id), fixed).andExpect(status().isOk());
        mvc.perform(get("/api/categories").session(owner)).andExpect(jsonPath(check, contains("FIXED")));
        mvc.perform(get("/api/categories").session(other)).andExpect(jsonPath(check, contains("VARIABLE")));
        org.junit.jupiter.api.Assertions.assertTrue(aiCategories.findAvailableCategories(ownerId).stream()
                .anyMatch(c -> id.equals(c.categoryId()) && "FIXED".equals(c.spendingType())));
        write(owner, put(path, id), variable).andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertEquals(0, db.queryForObject(
                "SELECT COUNT(*) FROM category_preferences WHERE user_id=?", Integer.class, ownerId));
        var result = create(owner, """
                {"name":"간식","parentId":%d,"defaultSpendingType":"VARIABLE"}
                """.formatted(parent)).andReturn().getResponse();
        long own = json.readTree(result.getContentAsByteArray()).at("/data/categoryId").asLong();
        write(other, put(path, own), fixed).andExpect(status().isNotFound());
        write(owner, put(path, own), fixed).andExpect(status().isOk());
        mvc.perform(get("/api/categories").session(owner)).andExpect(jsonPath(
                "$.data[*].children[?(@.name == '간식')].defaultSpendingType", contains("FIXED")))
                .andExpect(jsonPath("$.data[*].children[?(@.name == '간식')].baseType", contains("VARIABLE")));
        write(owner, put(path, own), variable).andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertEquals(0, db.queryForObject(
                "SELECT COUNT(*) FROM category_preferences WHERE category_id=?", Integer.class, own));
        write(owner, put("/api/categories/{id}", own), """
                {"name":"개인 간식","defaultSpendingType":"FIXED"}
                """).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.baseType").value("VARIABLE"))
                .andExpect(jsonPath("$.data.defaultSpendingType").value("FIXED"));
        mvc.perform(get("/api/categories").session(owner))
                .andExpect(jsonPath("$.data[*].children[?(@.name == '개인 간식')].baseType", contains("VARIABLE")))
                .andExpect(jsonPath("$.data[*].children[?(@.name == '개인 간식')].defaultSpendingType", contains("FIXED")));
        write(owner, delete("/api/categories/{id}", own), "").andExpect(status().isOk());
    }

    @Test
    @Transactional
    @EnabledIfEnvironmentVariable(named = "TEST_CATEGORY_SEED", matches = "true")
    void savedExpenseAndItemTagsAreIndependent() throws Exception {
        var owner = sessionFor("expenseOwner");
        var other = sessionFor("expenseOther");
        Long userId = db.queryForObject("SELECT user_id FROM users WHERE login_id='expenseOwner'", Long.class);
        Long categoryId = db.queryForObject("SELECT category_id FROM categories WHERE name='외식' AND user_id IS NULL", Long.class);
        db.update("""
                INSERT INTO expenses (user_id,category_id,merchant_name,spent_at,total_amount,source_type,spending_type)
                VALUES (?,?,'카페','2026-12-01',5000,'CARD','VARIABLE'),
                       (?,NULL,'마트','2026-12-31 23:59:59',4000,'RECEIPT',NULL)
                """, userId, categoryId, userId);
        Long card = db.queryForObject("SELECT expense_id FROM expenses WHERE user_id=? AND source_type='CARD'", Long.class, userId);
        Long receipt = db.queryForObject("SELECT expense_id FROM expenses WHERE user_id=? AND source_type='RECEIPT'", Long.class, userId);
        db.update("""
                INSERT INTO expense_items (expense_id,category_id,item_name,quantity,unit_price,item_amount,spending_type)
                VALUES (?,?,'우유',1,2000,2000,'VARIABLE'), (?,?,'빵',1,2000,2000,'VARIABLE')
                """, receipt, categoryId, receipt, categoryId);
        Long item = db.queryForObject("SELECT MIN(item_id) FROM expense_items WHERE expense_id=?", Long.class, receipt);
        String path = "/api/expenses/{id}/spending-type";
        String itemPath = "/api/expenses/{id}/items/{item}/spending-type";
        String query = "/api/expenses/spending-types?month=2026-12";
        String fixed = "{\"spendingType\":\"FIXED\"}";
        write(owner, put("/api/categories/{id}/preference", categoryId), fixed).andExpect(status().isOk());
        mvc.perform(get(query).session(owner)).andExpect(jsonPath("$.data[?(@.spendingType == 'VARIABLE')]", hasSize(3)));
        mvc.perform(get(query).session(other)).andExpect(jsonPath("$.data").isEmpty());
        write(other, patch(path, card), fixed).andExpect(status().isNotFound());
        write(other, patch(itemPath, receipt, item), fixed).andExpect(status().isNotFound());
        write(owner, patch(path, receipt), fixed).andExpect(status().isNotFound());
        write(owner, patch(itemPath, card, item), fixed).andExpect(status().isNotFound());
        write(owner, patch(path, card), fixed).andExpect(status().isOk());
        write(owner, patch(itemPath, receipt, item), fixed).andExpect(status().isOk());
        mvc.perform(get(query).session(owner)).andExpect(jsonPath("$.data[*].spendingType",
                contains("FIXED", "VARIABLE", "FIXED")));
        mvc.perform(get("/api/expenses/spending-types?month=2027-01").session(owner))
                .andExpect(jsonPath("$.data").isEmpty());
    }

    private MockHttpSession sessionFor(String login) {
        db.update("INSERT INTO users (login_id,password_hash) VALUES (?, 'x')", login);
        Long id = db.queryForObject("SELECT user_id FROM users WHERE login_id=?", Long.class, login);
        var user = new SobokPrincipal(id, login, "x");
        var auth = UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
        var session = new MockHttpSession();
        session.setAttribute(SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(auth));
        return session;
    }

    private ResultActions send(MockHttpSession session, Long iconTarget, String body) throws Exception {
        return write(session, iconTarget == null ? post("/api/categories")
                : patch("/api/categories/{id}/icon", iconTarget), body);
    }

    private ResultActions write(MockHttpSession session, MockHttpServletRequestBuilder request,
                                String body) throws Exception {
        var response = mvc.perform(get("/api/users/csrf").session(session)).andReturn().getResponse();
        var csrf = json.readTree(response.getContentAsByteArray()).get("data");
        return mvc.perform(request.session(session)
                .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                .contentType("application/json").content(body));
    }

    private ResultActions create(MockHttpSession session, String body) throws Exception {
        return send(session, null, body);
    }

    @Test
    @Transactional
    @EnabledIfEnvironmentVariable(named = "TEST_CATEGORY_SEED", matches = "true")
    void deletingOwnedParentAlsoDeletesItsChildren() throws Exception {
        var owner = sessionFor("editor");
        var other = sessionFor("otherEditor");
        String url = "/api/categories/{id}";
        var parent = create(owner, "{\"name\":\"반려동물\"}").andReturn().getResponse();
        long id = json.readTree(parent.getContentAsByteArray()).at("/data/categoryId").asLong();
        var child = create(owner, """
                {"name":"사료","parentId":%d,"defaultSpendingType":"VARIABLE"}
                """.formatted(id)).andReturn().getResponse();
        long subId = json.readTree(child.getContentAsByteArray()).at("/data/categoryId").asLong();
        String edit = "{\"name\":\"우리집 강아지\",\"iconKey\":\"PAW\"}";
        long shared = db.queryForObject("SELECT MIN(category_id) FROM categories WHERE user_id IS NULL", Long.class);
        write(other, put(url, id), edit).andExpect(status().isNotFound());
        write(other, delete(url, subId), "").andExpect(status().isNotFound());
        write(owner, put(url, shared), edit).andExpect(status().isNotFound());
        write(owner, delete(url, shared), "").andExpect(status().isNotFound());
        write(owner, put(url, id), "{\"name\":\"식비\"}").andExpect(status().isConflict());
        write(owner, put(url, id), edit).andExpect(status().isOk());
        write(owner, put(url, subId), edit).andExpect(status().isBadRequest());
        write(owner, put(url, subId), "{\"name\":\"정기 배송\",\"defaultSpendingType\":\"FIXED\"}")
                .andExpect(status().isOk());
        write(other, delete(url, id), "").andExpect(status().isNotFound());
        mvc.perform(get("/api/categories").session(owner))
                .andExpect(jsonPath("$.data[?(@.name == '우리집 강아지')].iconKey", contains("PAW")))
                .andExpect(jsonPath("$.data[?(@.name == '우리집 강아지')].children[0].name", contains("정기 배송")));
        create(owner, """
                {"name":"간식","parentId":%d,"defaultSpendingType":"VARIABLE"}
                """.formatted(id)).andExpect(status().isCreated());
        write(owner, delete(url, id), "").andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertEquals(0, db.queryForObject(
                "SELECT COUNT(*) FROM categories WHERE category_id = ? OR parent_id = ?", Integer.class, id, id));
        write(owner, delete(url, id), "").andExpect(status().isNotFound());
    }

    @Test
    @Transactional
    @EnabledIfEnvironmentVariable(named = "TEST_CATEGORY_SEED", matches = "true")
    void iconsAreOnlyEditableOnOwnParents() throws Exception {
        var owner = sessionFor("iconOwner");
        var other = sessionFor("iconOther");
        var result = create(owner, "{\"name\":\"반려동물\",\"iconKey\":\"PAW\"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.iconKey").value("PAW"))
                .andReturn().getResponse();
        long id = json.readTree(result.getContentAsByteArray()).at("/data/categoryId").asLong();
        String icon = "{\"iconKey\":\"HEART\"}";
        send(other, id, icon).andExpect(status().isNotFound());
        send(owner, id, "{\"iconKey\":\"INVALID\"}").andExpect(status().isBadRequest());
        Long shared = db.queryForObject("SELECT MIN(category_id) FROM categories WHERE user_id IS NULL AND parent_id IS NULL", Long.class);
        send(owner, shared, icon).andExpect(status().isNotFound());
        create(owner, """
                {"name":"간식","parentId":%d,"defaultSpendingType":"VARIABLE","iconKey":"PAW"}
                """.formatted(id)).andExpect(status().isBadRequest());
        send(owner, id, icon).andExpect(status().isOk());
        mvc.perform(get("/api/categories").session(owner))
                .andExpect(jsonPath("$.data[?(@.name == '반려동물')].iconKey", contains("HEART")));
    }

    @Test
    void anonymousCreationIsBlocked() throws Exception {
        create(new MockHttpSession(), "{\"name\":\"개인\"}").andExpect(status().isUnauthorized());
    }

    @Test
    @Transactional
    @EnabledIfEnvironmentVariable(named = "TEST_CATEGORY_SEED", matches = "true")
    void createsOnlyTwoLevelsAndChecksOwnership() throws Exception {
        var owner = sessionFor("creator");
        var other = sessionFor("otherCreator");
        var created = create(owner, "{\"name\":\"  반려동물  \"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.name").value("반려동물"))
                .andExpect(jsonPath("$.data.custom").value(true)).andReturn().getResponse();
        long parent = json.readTree(created.getContentAsByteArray()).at("/data/categoryId").asLong();
        String child = """
                {"name":"사료","parentId":%d,"defaultSpendingType":"VARIABLE"}
                """;
        create(other, child.formatted(parent)).andExpect(status().isNotFound());
        var saved = create(owner, child.formatted(parent)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.parentId").value(parent)).andReturn().getResponse();
        long childId = json.readTree(saved.getContentAsByteArray()).at("/data/categoryId").asLong();
        create(owner, child.formatted(childId)).andExpect(status().isNotFound());
        create(owner, child.formatted(parent)).andExpect(status().isConflict());
        create(owner, "{\"name\":\"식비\"}").andExpect(status().isConflict());
        create(owner, "{\"name\":\"반려동물\"}").andExpect(status().isConflict());
        create(owner, "{\"name\":\"  \"}").andExpect(status().isBadRequest());
        create(owner, child.formatted(parent).replace("VARIABLE", "OTHER")).andExpect(status().isBadRequest());
        create(owner, "{\"name\":\"여행비\",\"defaultSpendingType\":\"FIXED\"}")
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/categories").session(other))
                .andExpect(jsonPath("$.data[?(@.name == '반려동물')]").isEmpty());
        create(other, "{\"name\":\"반려동물\"}").andExpect(status().isCreated());
    }

    @Test
    void requiresLogin() throws Exception {
        mvc.perform(get("/api/categories")).andExpect(status().isUnauthorized());
    }

    // schema.sql을 적용한 테스트 전용 DB에서만 실행한다.
    @Test
    @Transactional
    @EnabledIfEnvironmentVariable(named = "TEST_CATEGORY_SEED", matches = "true")
    void returnsHierarchyAndOnlyOwnPrivateCategories() throws Exception {
        db.update("INSERT INTO users (login_id,password_hash) VALUES ('testOwner','x'),('testOther','x')");
        Long id = db.queryForObject("SELECT user_id FROM users WHERE login_id='testOwner'", Long.class);
        db.update("""
                INSERT INTO categories(user_id, name)
                SELECT user_id, login_id FROM users WHERE login_id IN ('testOwner','testOther')
                """);
        var user = new SobokPrincipal(id, "testOwner", "x");
        var auth = UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
        mvc.perform(get("/api/categories")
                .sessionAttr(SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(auth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data", hasSize(9)))
            .andExpect(jsonPath("$.data[?(@.name == 'testOwner')].children[0]").isEmpty())
            .andExpect(jsonPath("$.data[?(@.name == 'testOwner')]", hasSize(1)))
            .andExpect(jsonPath("$.data[?(@.name == 'testOther')]").isEmpty())
            .andExpect(jsonPath("$.data[*].children[*]", hasSize(29)))
            .andExpect(jsonPath("$.data[*].children[?(@.defaultSpendingType == 'FIXED')]", hasSize(11)))
            .andExpect(jsonPath("$.data[*].children[?(@.defaultSpendingType == 'VARIABLE')]", hasSize(18)))
            .andExpect(jsonPath("$.data[?(@.name == '통신·구독')].children[*].name",
                    contains("통신비", "OTT 구독", "음악 구독", "소프트웨어 구독")));
    }
}
