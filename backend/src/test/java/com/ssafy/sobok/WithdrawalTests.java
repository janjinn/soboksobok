package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.sobok.domain.User;
import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.mapper.UserMapper;
import com.ssafy.sobok.mapper.WithdrawalMapper;
import com.ssafy.sobok.security.ActiveAccountFilter;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.WithdrawalService;

class WithdrawalTests {
    private final WithdrawalMapper mapper = mock(WithdrawalMapper.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final WithdrawalService service = new WithdrawalService(mapper, encoder);
    private void credentials(boolean valid) {
        var user = new User();
        user.setPasswordHash("stored-hash");
        when(mapper.lockUser(7L)).thenReturn(user);
        when(encoder.matches("password", "stored-hash")).thenReturn(valid);
        when(mapper.deleteUser(7L)).thenReturn(1);
    }
    @Test
    void mapperRegistersEveryWithdrawalQueryWithoutAnXmlResource() {
        var configuration = new org.apache.ibatis.session.Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(WithdrawalMapper.class);
        for (var method : WithdrawalMapper.class.getDeclaredMethods()) {
            String id = WithdrawalMapper.class.getName() + "." + method.getName();
            assertTrue(configuration.hasStatement(id), id);
            var sql = configuration.getMappedStatement(id).getBoundSql(java.util.Map.of("userId", 7L));
            assertTrue(sql.getSql().contains("user_id"));
            assertEquals("userId", sql.getParameterMappings().get(0).getProperty());
        }
    }

    @Test
    void validatesPasswordThenDeletesOnlyTheOwnersDataInForeignKeyOrder() {
        credentials(true);
        service.withdraw(7L, "password", true);
        var order = inOrder(mapper, encoder);
        order.verify(mapper).lockUser(7L);
        order.verify(encoder).matches("password", "stored-hash");
        order.verify(mapper).deleteSaveRequests(7L);
        order.verify(mapper).unlinkItems(7L);
        order.verify(mapper).deleteItems(7L);
        order.verify(mapper).unlinkExpenses(7L);
        order.verify(mapper).deleteExpenses(7L);
        order.verify(mapper).deletePreferences(7L);
        order.verify(mapper).unlinkCategories(7L);
        order.verify(mapper).deleteCategories(7L);
        order.verify(mapper).deleteGoals(7L);
        order.verify(mapper).deleteUser(7L);
        order.verifyNoMoreInteractions();
    }
    @Test
    void wrongPasswordDoesNotDeleteAnything() {
        credentials(false);
        assertEquals("INVALID_WITHDRAWAL_PASSWORD", assertThrows(ApiException.class,
                () -> service.withdraw(7L, "password", true)).getCode());
        verify(mapper).lockUser(7L);
        verifyNoMoreInteractions(mapper);
    }
    @Test
    void requiresExplicitConfirmationBeforeAccessingData() {
        assertThrows(ApiException.class, () -> service.withdraw(7L, "password", false));
        assertThrows(ApiException.class, () -> service.withdraw(7L, "password", null));
        verifyNoInteractions(mapper, encoder);
    }
    @Test
    void missingUserCannotDeleteAnyData() {
        assertThrows(ApiException.class, () -> service.withdraw(7L, "password", true));
        verify(mapper).lockUser(7L);
        verifyNoMoreInteractions(mapper);
        verifyNoInteractions(encoder);
    }
    @Test
    void anotherSessionOfADeletedAccountIsRejectedAndInvalidated() throws Exception {
        var users = mock(UserMapper.class);
        var request = new MockHttpServletRequest();
        var session = new MockHttpSession();
        request.setSession(session);
        var response = new MockHttpServletResponse();
        var chain = mock(jakarta.servlet.FilterChain.class);
        var principal = new SobokPrincipal(7L, "testuser", "hash");
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        try {
            new ActiveAccountFilter(users, new ObjectMapper()).doFilter(request, response, chain);
            assertEquals(401, response.getStatus());
            assertTrue(response.getContentAsString().contains("ACCOUNT_WITHDRAWN"));
            assertTrue(session.isInvalid());
            assertNull(SecurityContextHolder.getContext().getAuthentication());
            verifyNoInteractions(chain);
        } finally { SecurityContextHolder.clearContext(); }
    }
}
