package com.ssafy.sobok.config;

import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.sobok.domain.User;
import com.ssafy.sobok.dto.ApiResponse;
import com.ssafy.sobok.mapper.UserMapper;
import com.ssafy.sobok.security.SobokPrincipal;

@Configuration
public class SecurityConfig {

    // 1. BCrypt 비밀번호 해시 처리
    @Bean
    public PasswordEncoder passwordEncoder() {

        return new BCryptPasswordEncoder();
    }

    // 2. MyBatis를 통한 회원정보 조회
    @Bean
    public UserDetailsService userDetailsService(
            UserMapper userMapper) {

        return loginId -> {

            User user = userMapper.findByLoginId(loginId);

            if (user == null) {
                throw new UsernameNotFoundException(
                    "존재하지 않는 사용자입니다."
                );
            }

            return new SobokPrincipal(
                user.getUserId(),
                user.getLoginId(),
                user.getPasswordHash()
            );
        };
    }

    // 3. 로그인 인증 관리자
    @Bean
    public AuthenticationManager authenticationManager(
            UserDetailsService userDetailsService,
            PasswordEncoder passwordEncoder) {

        DaoAuthenticationProvider provider =
                new DaoAuthenticationProvider(
                    userDetailsService
                );

        provider.setPasswordEncoder(passwordEncoder);

        return new ProviderManager(provider);
    }

    // 4. 인증 정보를 세션에 저장
    @Bean
    public HttpSessionSecurityContextRepository
            securityContextRepository() {

        return new HttpSessionSecurityContextRepository();
    }

    // 5. CSRF 토큰 관리
    @Bean
    public HttpSessionCsrfTokenRepository csrfTokenRepository() {

        return new HttpSessionCsrfTokenRepository();
    }

    // 6. 로그인 성공 시 세션 ID 변경 및 CSRF 갱신
    @Bean
    public SessionAuthenticationStrategy
            sessionAuthenticationStrategy(
                HttpSessionCsrfTokenRepository csrfRepository) {

        return new CompositeSessionAuthenticationStrategy(
            List.of(
                new ChangeSessionIdAuthenticationStrategy(),
                new CsrfAuthenticationStrategy(csrfRepository)
            )
        );
    }

    // 7. 접근 권한 및 보안 설정
    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            HttpSessionSecurityContextRepository contextRepository,
            HttpSessionCsrfTokenRepository csrfRepository,
            ObjectMapper objectMapper, UserMapper userMapper) throws Exception {

        http.addFilterBefore(new com.ssafy.sobok.security.ActiveAccountFilter(userMapper, objectMapper),
                org.springframework.security.web.access.intercept.AuthorizationFilter.class);

        http

            // Spring 기본 HTML 로그인 화면 사용 안 함
            .formLogin(AbstractHttpConfigurer::disable)

            // HTTP Basic 인증 사용 안 함
            .httpBasic(AbstractHttpConfigurer::disable)

            // Controller에서 로그아웃 구현
            .logout(AbstractHttpConfigurer::disable)

            .requestCache(AbstractHttpConfigurer::disable)

            // CSRF 보호 설정
            .csrf(csrf -> csrf
                .csrfTokenRepository(csrfRepository)
            )

            // 인증 정보 저장 방식
            .securityContext(context -> context
                .securityContextRepository(contextRepository)
                .requireExplicitSave(true)
            )

            // 필요한 경우 세션 생성
            .sessionManagement(session -> session
                .sessionCreationPolicy(
                    SessionCreationPolicy.IF_REQUIRED
                )
            )

            // API 접근 권한
            .authorizeHttpRequests(auth -> auth

                // 회원가입 및 로그인은 인증 없이 접근
                .requestMatchers(
                    HttpMethod.POST,
                    "/api/users",
                    "/api/users/login"
                ).permitAll()

                // CSRF 토큰은 로그인 전에도 조회 가능
                .requestMatchers(
                    HttpMethod.GET,
                    "/api/users/csrf",
                    "/api/users/availability"
                ).permitAll()

                // Swagger 개발 환경 접근 허용
                .requestMatchers(
                    "/swagger-ui.html",
                    "/swagger-ui/**",
                    "/v3/api-docs",
                    "/v3/api-docs/**",
                    "/v3/api-docs.yaml"
                ).permitAll()

                // 나머지 요청은 로그인 필수
                .anyRequest().authenticated()
            )

            // 인증 및 인가 실패 처리
            .exceptionHandling(exception -> exception

                .authenticationEntryPoint(
                    (request, response, e) -> {

                        response.setStatus(401);
                        response.setContentType(
                            "application/json"
                        );
                        response.setCharacterEncoding("UTF-8");

                        objectMapper.writeValue(
                            response.getWriter(),
                            ApiResponse.fail(
                                "UNAUTHORIZED",
                                "로그인이 필요합니다."
                            )
                        );
                    }
                )

                .accessDeniedHandler(
                    (request, response, e) -> {

                        response.setStatus(403);
                        response.setContentType(
                            "application/json"
                        );
                        response.setCharacterEncoding("UTF-8");

                        objectMapper.writeValue(
                            response.getWriter(),
                            ApiResponse.fail(
                                "FORBIDDEN",
                                "접근 권한 또는 CSRF 토큰을 확인해주세요."
                            )
                        );
                    }
                )
            );

        return http.build();
    }
}