package com.ssafy.sobok.security;

import java.io.IOException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.sobok.dto.ApiResponse;
import com.ssafy.sobok.mapper.UserMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;

// 다른 브라우저의 기존 세션도 탈퇴 후 요청에서는 사용할 수 없다.
public class ActiveAccountFilter extends OncePerRequestFilter {
    private final UserMapper users;
    private final ObjectMapper json;
    public ActiveAccountFilter(UserMapper users, ObjectMapper json) { this.users = users; this.json = json; }
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof SobokPrincipal principal
                && users.findById(principal.getUserId()) == null) {
            new SecurityContextLogoutHandler().logout(request, response, authentication);
            new CookieClearingLogoutHandler("JSESSIONID").logout(request, response, authentication);
            response.setStatus(401);
            response.setContentType("application/json;charset=UTF-8");
            response.setHeader("Cache-Control", "no-store");
            json.writeValue(response.getWriter(), ApiResponse.fail("ACCOUNT_WITHDRAWN", "탈퇴한 계정입니다. 다시 로그인해주세요."));
            return;
        }
        chain.doFilter(request, response);
    }
}
