package com.ssafy.sobok.dto;

import java.time.LocalDateTime;
import java.util.List;
import jakarta.validation.constraints.*;
import com.ssafy.sobok.dto.MonthlyReportDtos.MonthlyReport;

public final class SavingsReportDtos {
    private SavingsReportDtos() {}
    public record GenerateRequest(@NotBlank @Pattern(regexp="[1-9][0-9]{3}-(0[1-9]|1[0-2])") String month) {}
    public record AnswerRequest(@NotBlank @Pattern(regexp="SATISFIED|REGRETTED|ESSENTIAL") String choice) {}
    public record TradeLine(long expenseId, String merchantName, LocalDateTime spentAt, long netAmount,
                            Long categoryId, long categoryAmount, String itemNames) {
        @org.apache.ibatis.annotations.AutomapConstructor
        public TradeLine {}
        public TradeLine(long expenseId,String merchantName,LocalDateTime spentAt,long netAmount,Long categoryId,long categoryAmount) {
            this(expenseId,merchantName,spentAt,netAmount,categoryId,categoryAmount,null);
        }
    }
    public record MerchantDetail(String name,long amount,int count,boolean protectedExpense) {}
    public record PurchaseDetail(String merchant,String date,long amount,String items,String timeBand) {
        public PurchaseDetail(String merchant,String date,long amount,String items) { this(merchant,date,amount,items,null); }
    }
    public record TimePattern(String label,int count,long amount) {}
    public record DateRegularity(String kind,Integer intervalDays) {}
    public record PaymentPattern(int activeDays,List<TimePattern> times,DateRegularity dateRegularity) {
        public PaymentPattern(int activeDays,List<TimePattern> times) { this(activeDays,times,null); }
    }
    public record CategoryDetail(long categoryId,int purchaseCount,long observedAmount,
                                 List<MerchantDetail> merchants,List<PurchaseDetail> purchases,PaymentPattern pattern) {
        public CategoryDetail(long categoryId,int purchaseCount,long observedAmount,List<MerchantDetail> merchants,List<PurchaseDetail> purchases) {
            this(categoryId,purchaseCount,observedAmount,merchants,purchases,null);
        }
    }
    public record Reflection(long categoryId, String merchantName, String choice, long amount, long count,String sourceMonth) {
        @org.apache.ibatis.annotations.AutomapConstructor public Reflection {}
        public Reflection(long categoryId,String merchantName,String choice,long amount,long count) { this(categoryId,merchantName,choice,amount,count,null); }
    }
    public record CategoryComparison(long categoryId,long referenceAmount,CategoryDetail reference,List<Reflection> feedback) {
        @com.fasterxml.jackson.annotation.JsonProperty(access=com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY) public long satisfiedCount() { return feedbackCount("SATISFIED"); }
        @com.fasterxml.jackson.annotation.JsonProperty(access=com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY) public long regrettedCount() { return feedbackCount("REGRETTED"); }
        @com.fasterxml.jackson.annotation.JsonProperty(access=com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY)
        public FeedbackSummary feedbackSummary() {
            long satisfied=feedbackCount("SATISFIED"),regretted=feedbackCount("REGRETTED"),essential=feedbackCount("ESSENTIAL");
            long total=satisfied+regretted+essential;
            if(total==0)return new FeedbackSummary(null,null,null,"아직 평가한 소비가 없습니다.");
            long largest=Math.max(satisfied,Math.max(regretted,essential));
            int leaders=(satisfied==largest?1:0)+(regretted==largest?1:0)+(essential==largest?1:0);
            String label=leaders>1?"만족·후회·필수 평가 중 가장 높은 비율이 동률입니다.":
                satisfied==largest?"만족하는 소비가 많은 카테고리입니다.":
                regretted==largest?"후회하는 소비가 많은 카테고리입니다.":"필수로 평가한 소비가 많은 카테고리입니다.";
            return new FeedbackSummary(percent(satisfied,total),percent(regretted,total),percent(essential,total),label);
        }
        private java.math.BigDecimal percent(long count,long total) {
            return java.math.BigDecimal.valueOf(count).multiply(java.math.BigDecimal.valueOf(100))
                .divide(java.math.BigDecimal.valueOf(total),1,java.math.RoundingMode.HALF_UP);
        }
        private long feedbackCount(String choice) {
            return feedback==null?0:feedback.stream().filter(f -> choice.equals(f.choice())).mapToLong(Reflection::count).sum();
        }
    }
    public record FeedbackSummary(java.math.BigDecimal satisfiedPercent,java.math.BigDecimal regrettedPercent,java.math.BigDecimal essentialPercent,String label) {}
    public record ComparisonContext(String mode,String referenceMonth,Long referenceTotal,boolean partialCurrentMonth,
                                    String notice,List<CategoryComparison> categories) {}
    public record Candidate(long categoryId, String name, long amount, Long changeAmount,
                            long capacity, long protectedAmount, int satisfied, int regretted, int essential) {}
    public record Allocation(long categoryId, long amount) {}
    public record Question(String id, String merchant, long amount, int count, String reason,
                           List<Long> expenseIds, String choice) {}
    public record PriorAdvice(Long categoryId,String title,String how) {}
    public record PreviousReport(String month,String status,List<Finding> analysis,List<PriorAdvice> advice) {}
    public record Snapshot(MonthlyReport baseline, List<Candidate> candidates, List<Question> quiz,
                           List<Reflection> reflections, String version, List<CategoryDetail> details,ComparisonContext comparison,PreviousReport previousReport) {
        public Snapshot { details=details==null?List.of():List.copyOf(details); }
        public Snapshot(MonthlyReport baseline,List<Candidate> candidates,List<Question> quiz,List<Reflection> reflections,String version,List<CategoryDetail> details,ComparisonContext comparison) {
            this(baseline,candidates,quiz,reflections,version,details,comparison,null);
        }
        public Snapshot(MonthlyReport baseline,List<Candidate> candidates,List<Question> quiz,List<Reflection> reflections,String version,List<CategoryDetail> details) {
            this(baseline,candidates,quiz,reflections,version,details,null);
        }
        public Snapshot(MonthlyReport baseline,List<Candidate> candidates,List<Question> quiz,List<Reflection> reflections,String version) {
            this(baseline,candidates,quiz,reflections,version,List.of());
        }
    }
    public record Finding(long categoryId, String text) {}
    public record Scenario(String id, Long categoryId, String name, int reductionPercent, long saving,
                           long afterAmount, Long remainingBudget, String assumption) {}
    public record Action(String scenarioId, String title, String how) {}
    public record Narrative(String summary, List<Finding> analysis, List<Action> actions) {}
    public record Trace(String role, String tool, List<Long> categoryIds, String outcome) {}
    public record Result(String summary, List<Finding> analysis, List<Scenario> simulations,
                         List<Action> actions, List<Trace> trace, String model,
                         int calls, int inputTokens, int outputTokens, String notice) {}
    public record Job(String id, Long userId, String reportMonth, String inputHash, String status,
                      String snapshotJson, String resultJson, String quizJson, String errorCode,
                      LocalDateTime createdAt) {}
    public record SavedAnswer(long expenseId, String choice) {}
    public record Availability(String id, String month, String status, boolean changed, LocalDateTime createdAt) {}
    public record View(String id, String month, String status, boolean cached, MonthlyReport baseline,
                       Result result, List<Question> questions, int requiredAnswers, int answered,
                       String reflectionAppliesFrom, LocalDateTime createdAt, String errorCode, List<CategoryDetail> details,ComparisonContext comparison,PreviousReport previousReport) {}
}
