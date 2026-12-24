package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.sobok.config.SecurityConfig;
import com.ssafy.sobok.controller.UserController;
import com.ssafy.sobok.domain.User;
import com.ssafy.sobok.exception.GlobalExceptionHandler;
import com.ssafy.sobok.mapper.UserMapper;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.UserService;
import com.ssafy.sobok.service.WithdrawalService;

// 실제 보안 필터 + MVC 계약 검사. 서비스와 Mapper만 대체해 DB/AI를 호출하지 않는다.
class AccountSecurityIntegrationTests {
    @Configuration
    @EnableWebSecurity
    @EnableWebMvc
    static class TestConfig {
        @Bean UserMapper users() { return mock(UserMapper.class); }
        @Bean UserService userService() { return mock(UserService.class); }
        @Bean WithdrawalService withdrawalService() { return mock(WithdrawalService.class); }
        @Bean ObjectMapper objectMapper() { return new ObjectMapper(); }
    }
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private UserMapper users;
    private UserService service;
    private WithdrawalService withdrawals;
    private ObjectMapper json;
    @BeforeEach
    void setup() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(TestConfig.class, SecurityConfig.class, UserController.class, GlobalExceptionHandler.class);
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        users = context.getBean(UserMapper.class);
        service = context.getBean(UserService.class);
        withdrawals = context.getBean(WithdrawalService.class);
        json = context.getBean(ObjectMapper.class);
    }
    @AfterEach void cleanup() { if (context != null) context.close(); }
    private MockHttpSession session() {
        var principal = new SobokPrincipal(7L, "owner", "hash");
        var auth = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        var session = new MockHttpSession();
        session.setAttribute(SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(auth));
        when(users.findById(7L)).thenReturn(new User());
        return session;
    }
    @Test
    void availabilityIsPublicButAccountDetailsRequireLogin() throws Exception {
        when(service.isLoginIdAvailable("new_user")).thenReturn(true);
        mvc.perform(get("/api/users/availability").param("loginId", "new_user"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.available").value(true))
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
        verify(service).isLoginIdAvailable("new_user");
        verifyNoMoreInteractions(service);
    }
    @Test
    void missingCsrfCannotDeleteAnAuthenticatedAccount() throws Exception {
        mvc.perform(delete("/api/users/me").session(session()).contentType("application/json")
                .content("{\"password\":\"password123\",\"confirmed\":true}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(withdrawals);
    }
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder deleteWithCsrf(
            MockHttpSession session, boolean confirmed) throws Exception {
        var tokenResponse = mvc.perform(get("/api/users/csrf").session(session))
                .andExpect(status().isOk()).andReturn().getResponse();
        var token = json.readTree(tokenResponse.getContentAsByteArray()).get("data");
        return delete("/api/users/me").session(session)
                .header(token.get("headerName").asText(), token.get("token").asText())
                .contentType("application/json")
                .content("{\"password\":\"password123\",\"confirmed\":" + confirmed + "}");
    }
    @Test
    void confirmedWithdrawalEndsTheSessionAfterCallingOnlyTheAuthenticatedOwner() throws Exception {
        var session = session();
        mvc.perform(deleteWithCsrf(session, true)).andExpect(status().isNoContent())
                .andExpect(cookie().maxAge("JSESSIONID", 0));
        verify(withdrawals).withdraw(7L, "password123", true);
        assertTrue(session.isInvalid());
    }
    @Test
    void missingDeletionConsentDoesNotReachTheService() throws Exception {
        mvc.perform(deleteWithCsrf(session(), false)).andExpect(status().isBadRequest());
        verifyNoInteractions(withdrawals);
    }
    @Test
    void deletedAccountsCannotUseAnotherExistingSession() throws Exception {
        var session = session();
        when(users.findById(7L)).thenReturn(null);
        mvc.perform(get("/api/users/me").session(session)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_WITHDRAWN"));
        assertTrue(session.isInvalid());
        verifyNoInteractions(service, withdrawals);
    }
}
