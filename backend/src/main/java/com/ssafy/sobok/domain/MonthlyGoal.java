package com.ssafy.sobok.domain;

import java.time.LocalDate;

public class MonthlyGoal {
    private Long goalId;
    private LocalDate goalMonth;
    private Long targetAmount;

    public Long getGoalId() { return goalId; }
    public void setGoalId(Long goalId) { this.goalId = goalId; }
    public LocalDate getGoalMonth() { return goalMonth; }
    public void setGoalMonth(LocalDate goalMonth) { this.goalMonth = goalMonth; }
    public Long getTargetAmount() { return targetAmount; }
    public void setTargetAmount(Long targetAmount) { this.targetAmount = targetAmount; }
}
