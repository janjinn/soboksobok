package com.ssafy.sobok.service;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.mapper.WithdrawalMapper;

@Service
public class WithdrawalService {
    private final WithdrawalMapper mapper;
    private final PasswordEncoder passwords;
    public WithdrawalService(WithdrawalMapper mapper, PasswordEncoder passwords) {
        this.mapper = mapper;
        this.passwords = passwords;
    }
    @Transactional
    public void withdraw(Long userId, String password, Boolean confirmed) {
        if (!Boolean.TRUE.equals(confirmed)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "WITHDRAWAL_NOT_CONFIRMED", "데이터 삭제에 동의해주세요.");
        }
        var user = mapper.lockUser(userId);
        if (user == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "이미 탈퇴했거나 로그인이 만료되었습니다.");
        if (password == null || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72
                || !passwords.matches(password, user.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_WITHDRAWAL_PASSWORD", "현재 비밀번호가 일치하지 않습니다.");
        }
        mapper.deleteSaveRequests(userId);
        mapper.unlinkItems(userId);
        mapper.deleteItems(userId);
        mapper.unlinkExpenses(userId);
        mapper.deleteExpenses(userId);
        mapper.deletePreferences(userId);
        mapper.unlinkCategories(userId);
        mapper.deleteCategories(userId);
        mapper.deleteGoals(userId);
        if (mapper.deleteUser(userId) != 1) throw new IllegalStateException("회원 탈퇴 처리에 실패했습니다.");
    }
}
