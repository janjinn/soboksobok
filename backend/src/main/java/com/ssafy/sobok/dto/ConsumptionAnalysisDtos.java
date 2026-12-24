package com.ssafy.sobok.dto;

import java.math.BigDecimal;
import java.util.List;

public final class ConsumptionAnalysisDtos {
    private ConsumptionAnalysisDtos() {}

    public record ClassifiedTotal(String period, Long parentId, String parentName,
                                  Long categoryId, String categoryName, String spendingType,
                                  long amount, long lineCount) {}

    // children의 비중은 해당 상위 카테고리 금액을 분모로 한다.
    public record CategoryPattern(Long categoryId, String categoryName, long amount,
                                  BigDecimal sharePercent, Long previousAmount, Long changeAmount,
                                  BigDecimal changePercent, long fixedAmount, long variableAmount,
                                  long unclassifiedAmount, boolean currentActivity,
                                  boolean previousActivity, List<CategoryPattern> children) {}

    public record TypePattern(String spendingType, long amount, BigDecimal sharePercent,
                              Long previousAmount, Long changeAmount, BigDecimal changePercent) {}

    public record MonthlyPattern(String yearMonth, long totalAmount, Long previousTotalAmount,
                                 Long changeAmount, BigDecimal changePercent, boolean hasCurrentData,
                                 boolean hasPreviousData, List<CategoryPattern> categories,
                                 List<TypePattern> spendingTypes) {}
}
