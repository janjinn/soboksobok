package com.ssafy.sobok.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import com.ssafy.sobok.dto.ConsumptionAnalysisDtos.MonthlyPattern;
import com.ssafy.sobok.dto.SavingsGuideDtos.Guide;

public final class MonthlyReportDtos {
    private MonthlyReportDtos() {}

    public record Overview(long totalAmount, Long targetAmount, Long remainingBudget, BigDecimal spendingRate) {}

    public record MonthlyReport(String yearMonth, String title, LocalDateTime generatedAt,
                                Overview overview, List<String> summaryLines,
                                MonthlyPattern analysis, Guide savings) {}
}
