package com.ssafy.sobok.service;

import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.time.ZoneId;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.sobok.domain.User;
import com.ssafy.sobok.dto.UserDtos.SignupRequest;
import com.ssafy.sobok.dto.UserDtos.SignupResponse;
import com.ssafy.sobok.dto.UserDtos.UserResponse;
import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.mapper.GoalMapper;
import com.ssafy.sobok.mapper.UserMapper;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserMapper userMapper;
    private final GoalMapper goalMapper;
    private final PasswordEncoder passwordEncoder;

    @Transactional(readOnly = true)
    public boolean isLoginIdAvailable(String loginId) {
        if (loginId == null || !loginId.matches("^[A-Za-z0-9_]{4,50}$")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_LOGIN_ID",
                    "아이디는 영문, 숫자, _를 사용한 4~50자여야 합니다.");
        }
        return userMapper.findByLoginId(loginId) == null;
    }

    // 회원가입
    @Transactional
    public SignupResponse signup(SignupRequest request) {

        // 1. 비밀번호 확인
        if (!request.password().equals(
                request.passwordConfirm())) {

            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "PASSWORD_MISMATCH",
                "비밀번호가 일치하지 않습니다."
            );
        }

        // 2. BCrypt 입력 길이 검사
        validatePasswordLength(request.password());

        // 3. 아이디 중복 확인
        if (userMapper.findByLoginId(request.loginId()) != null) {
            throw duplicateId();
        }

        // 4. 회원 객체 생성
        User user = new User();

        user.setLoginId(request.loginId());

        // 비밀번호 해시 처리
        user.setPasswordHash(
            passwordEncoder.encode(request.password())
        );

        user.setAge(request.age());

        // 5. 회원정보 저장
        try {

            if (userMapper.insertUser(user) != 1
                    || user.getUserId() == null) {

                throw new IllegalStateException(
                    "회원 저장에 실패했습니다."
                );
            }

        } catch (DuplicateKeyException e) {
            throw duplicateId();
        }

        // 6. 한국 시간 기준 현재 월
        YearMonth month = YearMonth.now(
            ZoneId.of("Asia/Seoul")
        );

        // 7. 최초 목표 지출액 저장
        int result = goalMapper.insertInitialGoal(
            user.getUserId(),
            month.atDay(1),
            request.targetAmount()
        );

        if (result != 1) {
            throw new IllegalStateException(
                "최초 목표 저장에 실패했습니다."
            );
        }

        // 8. 응답 데이터 반환
        return new SignupResponse(
            user.getUserId(),
            user.getLoginId(),
            user.getAge(),
            month.toString(),
            request.targetAmount()
        );
    }

    // 로그인한 회원정보 조회
    @Transactional(readOnly = true)
    public UserResponse getMe(Long userId) {

        User user = userMapper.findById(userId);

        if (user == null) {

            throw new ApiException(
                HttpStatus.NOT_FOUND,
                "USER_NOT_FOUND",
                "회원정보를 찾을 수 없습니다."
            );
        }

        return new UserResponse(
            user.getUserId(),
            user.getLoginId(),
            user.getAge()
        );
    }

    // 아이디 중복 예외
    private ApiException duplicateId() {

        return new ApiException(
            HttpStatus.CONFLICT,
            "DUPLICATE_LOGIN_ID",
            "이미 사용 중인 아이디입니다."
        );
    }

    // BCrypt 비밀번호 길이 검사
    public void validatePasswordLength(String password) {

        if (password.getBytes(
                StandardCharsets.UTF_8).length > 72) {

            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "PASSWORD_TOO_LONG",
                "비밀번호는 UTF-8 기준 72바이트 이하여야 합니다."
            );
        }
    }
}