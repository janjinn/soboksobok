package com.ssafy.sobok.security;

import java.util.List;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

public class SobokPrincipal extends User {

    private final Long userId;

    public SobokPrincipal(
            Long userId,
            String loginId,
            String passwordHash) {

        super(
            loginId,
            passwordHash,
            List.of(
                new SimpleGrantedAuthority("ROLE_USER")
            )
        );

        this.userId = userId;
    }

    public Long getUserId() {
        return userId;
    }
}