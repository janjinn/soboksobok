package com.ssafy.sobok.service;

import java.time.DateTimeException;
import java.time.YearMonth;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.sobok.domain.MonthlyGoal;
import com.ssafy.sobok.dto.GoalDtos.GoalResponse;
import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.mapper.GoalMapper;

@Service
public class GoalService {
    private final GoalMapper goalMapper;

    public GoalService(GoalMapper goalMapper) {
        this.goalMapper = goalMapper;
    }

    @Transactional(readOnly = true)
    public GoalResponse getGoal(Long userId, String yearMonth) {
        YearMonth month = parseMonth(yearMonth);
        MonthlyGoal goal = goalMapper.findEffectiveGoal(userId, month.atDay(1));
        if (goal == null) {
            return new GoalResponse(month.toString(), 1_000_000L, false, null);
        }
        boolean explicit = goal.getGoalMonth().equals(month.atDay(1));
        return new GoalResponse(month.toString(), goal.getTargetAmount(), explicit,
                explicit ? null : YearMonth.from(goal.getGoalMonth()).toString());
    }

    @Transactional(readOnly = true)
    public List<GoalResponse> getHistory(Long userId) {
        return goalMapper.findAllByUserId(userId).stream()
                .map(goal -> new GoalResponse(
                        YearMonth.from(goal.getGoalMonth()).toString(),
                        goal.getTargetAmount(), true, null))
                .toList();
    }

    @Transactional
    public GoalResponse putGoal(Long userId, String yearMonth, Long targetAmount) {
        YearMonth month = parseMonth(yearMonth);
        if (targetAmount == null || targetAmount <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TARGET_AMOUNT",
                    "목표 지출액은 1원 이상이어야 합니다.");
        }
        goalMapper.upsertGoal(userId, month.atDay(1), targetAmount);
        return new GoalResponse(month.toString(), targetAmount, true, null);
    }

    private YearMonth parseMonth(String value) {
        if (value == null || !value.matches("(?!0000)\\d{4}-(0[1-9]|1[0-2])")) {
            throw invalidMonth();
        }
        try {
            return YearMonth.parse(value);
        } catch (DateTimeException exception) {
            throw invalidMonth();
        }
    }

    private ApiException invalidMonth() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_GOAL_MONTH",
                "조회 월은 YYYY-MM 형식으로 입력해주세요.");
    }
}
