package com.ssafy.sobok.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

public final class UserDtos {

    private UserDtos() {}

    @Schema(description = "회원 탈퇴 요청")
    public record WithdrawalRequest(
        @NotBlank @Size(max = 72) String password,
        @NotNull @AssertTrue Boolean confirmed
    ) {}

    // 회원가입 요청
    @Schema(description = "회원가입 요청")
    public record SignupRequest(

        @NotBlank
        @Pattern(
            regexp = "^[A-Za-z0-9_]{4,50}$",
            message = "아이디는 영문, 숫자, _를 사용한 4~50자여야 합니다."
        )
        @Schema(
            description = "로그인 아이디",
            example = "sobok123"
        )
        String loginId,

        @NotBlank
        @Size(min = 8, max = 72)
        @Schema(
            description = "비밀번호",
            example = "Example123!"
        )
        String password,

        @NotBlank
        @Size(max = 72)
        @Schema(
            description = "비밀번호 확인",
            example = "Example123!"
        )
        String passwordConfirm,

        @Positive
        @Max(150)
        @Schema(
            description = "나이 (선택 입력)",
            example = "25"
        )
        Integer age,

        @NotNull
        @Positive
        @Schema(
            description = "최초 월 목표 지출액",
            example = "500000"
        )
        Long targetAmount

    ) {}

    // 로그인 요청
    @Schema(description = "로그인 요청")
    public record LoginRequest(

        @NotBlank
        @Size(max = 50)
        @Schema(example = "sobok123")
        String loginId,

        @NotBlank
        @Size(max = 72)
        @Schema(example = "Example123!")
        String password

    ) {}

    // 회원가입 응답
    @Schema(description = "회원가입 응답")
    public record SignupResponse(
        Long userId,
        String loginId,
        Integer age,
        String goalMonth,
        Long targetAmount
    ) {}

    // 회원정보 응답
    @Schema(description = "회원정보 응답")
    public record UserResponse(
        Long userId,
        String loginId,
        Integer age
    ) {}

    // CSRF 토큰 응답
    @Schema(description = "CSRF 토큰 응답")
    public record CsrfResponse(
        String headerName,
        String token
    ) {}
}