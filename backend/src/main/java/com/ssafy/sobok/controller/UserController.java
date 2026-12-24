package com.ssafy.sobok.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

import com.ssafy.sobok.dto.ApiResponse;
import com.ssafy.sobok.dto.UserDtos.*;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.UserService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
@Tag(
    name = "회원 및 인증",
    description = "회원가입, 로그인, 로그아웃 API"
)
public class UserController {

    private final UserService userService;
    private final com.ssafy.sobok.service.WithdrawalService withdrawalService;
    private final AuthenticationManager authenticationManager;

    private final HttpSessionSecurityContextRepository
            securityContextRepository;

    private final SessionAuthenticationStrategy
            sessionAuthenticationStrategy;

    public record LoginIdAvailability(boolean available) {}

    @Operation(summary = "아이디 중복 확인", description = "가입 전 아이디 사용 가능 여부를 확인합니다. 가입 시 중복 여부를 다시 검사합니다.")
    @GetMapping("/availability")
    public ResponseEntity<ApiResponse<LoginIdAvailability>> availability(@RequestParam String loginId) {
        boolean available = userService.isLoginIdAvailable(loginId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok(available ? "사용 가능한 아이디입니다." : "이미 사용 중인 아이디입니다.",
                        new LoginIdAvailability(available)));
    }

    // 1. 회원가입
    @Operation(
        summary = "회원가입",
        description = "[U001, U006] 회원 및 최초 월 목표 지출액을 저장합니다."
    )
    @Parameter(
        name = "X-CSRF-TOKEN",
        in = ParameterIn.HEADER,
        required = true,
        description = "CSRF 토큰 조회 API에서 발급받은 값"
    )
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "201",
            description = "회원가입 성공"
        ),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "400",
            description = "입력값 검증 실패"
        ),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "403",
            description = "CSRF 검증 실패"
        ),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "409",
            description = "아이디 중복"
        )
    })
    @PostMapping
    public ResponseEntity<ApiResponse<SignupResponse>> signup(
            @Valid @RequestBody SignupRequest request) {

        SignupResponse result = userService.signup(request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.ok(
                    "회원가입이 완료되었습니다.",
                    result
                ));
    }

    // 2. 로그인
    @Operation(
        summary = "로그인",
        description = "[U002] 회원 인증 및 세션 생성"
    )
    @Parameter(
        name = "X-CSRF-TOKEN",
        in = ParameterIn.HEADER,
        required = true
    )
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "200",
            description = "로그인 성공"
        ),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "400",
            description = "입력값 검증 실패"
        ),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "401",
            description = "아이디 또는 비밀번호 불일치"
        ),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "403",
            description = "CSRF 검증 실패"
        )
    })
    @PostMapping("/login")
    public ResponseEntity<ApiResponse<UserResponse>> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {

        userService.validatePasswordLength(request.password());

        // 아이디 및 비밀번호 검증
        Authentication authentication =
            authenticationManager.authenticate(

                UsernamePasswordAuthenticationToken
                    .unauthenticated(
                        request.loginId(),
                        request.password()
                    )
            );

        // 인증된 사용자 정보 조회
        SobokPrincipal principal =
            (SobokPrincipal) authentication.getPrincipal();

        UserResponse user =
            userService.getMe(principal.getUserId());

        // 세션 ID 변경 및 CSRF 토큰 초기화
        sessionAuthenticationStrategy.onAuthentication(
            authentication,
            httpRequest,
            httpResponse
        );

        // 인증 컨텍스트 생성
        SecurityContext context =
            SecurityContextHolder.createEmptyContext();

        context.setAuthentication(authentication);

        SecurityContextHolder.setContext(context);

        // 세션에 인증 정보 저장
        securityContextRepository.saveContext(
            context,
            httpRequest,
            httpResponse
        );

        return ResponseEntity.ok(
            ApiResponse.ok(
                "로그인에 성공했습니다.",
                user
            )
        );
    }

    // 3. 로그아웃
    @Operation(
        summary = "로그아웃",
        description = "[U003] 현재 세션 및 인증 상태를 종료합니다."
    )
    @Parameter(
        name = "X-CSRF-TOKEN",
        in = ParameterIn.HEADER,
        required = true
    )
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "204",
            description = "로그아웃 성공"
        ),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "401",
            description = "인증되지 않은 사용자"
        ),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "403",
            description = "CSRF 검증 실패"
        )
    })
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication) {

        SecurityContextLogoutHandler handler =
            new SecurityContextLogoutHandler();

        handler.setSecurityContextRepository(
            securityContextRepository
        );

        // 서버 세션 및 인증 정보 제거
        handler.logout(
            request,
            response,
            authentication
        );

        // 브라우저 세션 쿠키 제거
        new CookieClearingLogoutHandler("JSESSIONID")
            .logout(
                request,
                response,
                authentication
            );

        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "회원 탈퇴", description = "[U005] 비밀번호 확인 후 본인의 거래·목표·개인 카테고리를 영구 삭제합니다.")
    @DeleteMapping("/me")
    public ResponseEntity<Void> withdraw(
            @AuthenticationPrincipal SobokPrincipal principal,
            @Valid @RequestBody WithdrawalRequest body,
            HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        withdrawalService.withdraw(principal.getUserId(), body.password(), body.confirmed());
        return logout(request, response, authentication);
    }

    // 4. 내 회원정보 조회
    @Operation(
        summary = "내 회원정보 조회",
        description = "현재 로그인한 사용자의 정보를 조회합니다."
    )
    @GetMapping("/me")
    public ResponseEntity<ApiResponse<UserResponse>> me(
            @Parameter(hidden = true)
            @AuthenticationPrincipal SobokPrincipal principal) {

        UserResponse result =
            userService.getMe(principal.getUserId());

        return ResponseEntity.ok(
            ApiResponse.ok(
                "회원정보 조회 성공",
                result
            )
        );
    }

    // 5. CSRF 토큰 조회
    @Operation(
        summary = "CSRF 토큰 조회",
        description = "POST, PUT, PATCH, DELETE 요청에 필요한 CSRF 토큰"
    )
    @GetMapping("/csrf")
    public ResponseEntity<ApiResponse<CsrfResponse>> csrf(
            @Parameter(hidden = true)
            CsrfToken csrfToken) {

        CsrfResponse result = new CsrfResponse(
            csrfToken.getHeaderName(),
            csrfToken.getToken()
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok(
                    "CSRF 토큰 발급 성공",
                    result
                ));
    }
}