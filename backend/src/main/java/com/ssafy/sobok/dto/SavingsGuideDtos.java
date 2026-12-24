package com.ssafy.sobok.dto;

import java.math.BigDecimal;
import java.util.List;

public final class SavingsGuideDtos {
    private SavingsGuideDtos() {}

    public record Rule(String parentName, String categoryName, int variablePercent,
                       int fixedPercent, String advice) {}

    public record Recommendation(int rank, Long categoryId, String parentName, String categoryName,
                                 String spendingType, long spendingAmount, int reductionPercent,
                                 long capacity, long recommendedAmount, BigDecimal priorityScore,
                                 BigDecimal changePercent, String reason, String advice) {}

    public record Excluded(Long categoryId, String parentName, String categoryName, long amount, String reason) {}

    public record Guide(String yearMonth, String periodState, String status, boolean hasCurrentData,
                        boolean hasPreviousData, Long targetAmount, String goalSourceMonth,
                        boolean inheritedGoal, long totalAmount, Long requiredSaving,
                        long potentialSaving, long recommendedSaving, Long uncoveredAmount,
                        List<Recommendation> recommendations, List<Excluded> excluded,
                        String policyVersion, List<Rule> rules) {}
}
