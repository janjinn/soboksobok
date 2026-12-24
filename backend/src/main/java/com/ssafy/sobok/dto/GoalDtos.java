package com.ssafy.sobok.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public final class GoalDtos {
    private GoalDtos() {}

    public record UpdateGoalRequest(@NotNull @Positive Long targetAmount) {}

    public record GoalResponse(String goalMonth, Long targetAmount,
                               boolean explicitlySet, String inheritedFrom) {}
}
