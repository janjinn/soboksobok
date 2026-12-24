package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.ssafy.sobok.ai.ReportNumberEvidence;
import com.ssafy.sobok.dto.SavingsReportDtos.Allocation;
import com.ssafy.sobok.service.SavingsReportPolicy;

class ReportNumberEvidenceTests {
    @Test void categoryFeedbackUsesOnlyRatedTransactionsAndHandlesTiesAndNoRatings() throws Exception {
        var feedback=List.of(
            new com.ssafy.sobok.dto.SavingsReportDtos.Reflection(10,"A","SATISFIED",10000,1),
            new com.ssafy.sobok.dto.SavingsReportDtos.Reflection(10,"B","REGRETTED",1000,2));
        var category=new com.ssafy.sobok.dto.SavingsReportDtos.CategoryComparison(10,50000,null,feedback);
        var summary=category.feedbackSummary();
        assertEquals(new java.math.BigDecimal("66.7"),summary.regrettedPercent());
        assertEquals("후회하는 소비가 많은 카테고리입니다.",summary.label());
        var empty=new com.ssafy.sobok.dto.SavingsReportDtos.CategoryComparison(10,50000,null,List.of());
        assertNull(empty.feedbackSummary().satisfiedPercent());
        var tied=new com.ssafy.sobok.dto.SavingsReportDtos.CategoryComparison(10,50000,null,List.of(
            feedback.getFirst(),new com.ssafy.sobok.dto.SavingsReportDtos.Reflection(10,"C","ESSENTIAL",100,1)));
        assertTrue(tied.feedbackSummary().label().contains("동률"));
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        assertEquals(summary,mapper.readValue(mapper.writeValueAsString(category),
            com.ssafy.sobok.dto.SavingsReportDtos.CategoryComparison.class).feedbackSummary());
    }
    @Test void numericRepairRetainsOnlyCompleteVerifiedSentencesAndDoesNotRewriteNumbersOrSplitCommas() {
        var s=SavingsReportAgentsTests.snapshot();var e=ReportNumberEvidence.category(s,s.candidates().get(0),List.of());
        assertEquals("직접 준비한 식사와 비교해요.",e.verifiedSentences("주 7회 줄여요. 직접 준비한 식사와 비교해요."));
        assertEquals("",e.verifiedSentences("9,999원 절약하려면, 주 7회 주문하지 마세요."));
        assertEquals("60,000.0원이에요. 선택 식사만 바꿔요.",e.verifiedSentences("60,000.0원이에요. 선택 식사만 바꿔요."));
    }
    @Test void equivalentWonFormatsAndServerComputedPercentAndPostReductionAmountAreAccepted() {
        var s=SavingsReportAgentsTests.snapshot();
        var scenarios=new SavingsReportPolicy().simulate(s,List.of(new Allocation(11,20)));
        var e=ReportNumberEvidence.category(s,s.candidates().get(0),scenarios);
        for(String text:List.of("60,000원", "6만원", "6만 원", "60000.0원", "+10,000원", "20%", "20.0퍼센트", "5만원으로 조정", "1.2만원", "2025년 2월 계획")) assertTrue(e.verifies(text),text);
    }
    @Test void unverifiedNumbersWrongUnitsIdsAndMalformedFormatsAreRejected() {
        var s=SavingsReportAgentsTests.snapshot();
        var scenarios=new SavingsReportPolicy().simulate(s,List.of(new Allocation(11,20)));
        var e=ReportNumberEvidence.category(s,s.candidates().get(0),scenarios);
        for(String text:List.of("9,999원", "21%", "20원", "60,000%", "11원", "200원", "1,00원", "1e4원", "2회 줄이기", "10000", "2025년 3월", "-60,000원", "S1 적용")) assertFalse(e.verifies(text),text);
    }
    @Test void anotherCategoryOrAlternativeCannotSupplyNumbersForAnIndividualAction() {
        var s=SavingsReportAgentsTests.snapshot();
        var scenarios=new SavingsReportPolicy().simulate(s,List.of(new Allocation(11,20),new Allocation(12,20)));
        var category=ReportNumberEvidence.category(s,s.candidates().get(0),scenarios);
        var action=ReportNumberEvidence.scenario(s,scenarios.get(0),s.candidates(),scenarios);
        assertFalse(category.verifies("쇼핑 40,000원"));assertFalse(action.verifies("8,000원 절약"));
        assertTrue(ReportNumberEvidence.report(s,s.candidates(),scenarios).verifies("총 18,000원 조정"));
        assertTrue(ReportNumberEvidence.scenario(s,scenarios.get(2),s.candidates(),scenarios).verifies("배달 5만원과 쇼핑 32,000원으로 비교"));
    }
    @Test void cappedSavingsAreValidatedAgainstTheActualCalculationRatherThanTheNominalPercent() {
        var s=SavingsReportAgentsTests.snapshot();
        var scenarios=new SavingsReportPolicy().simulate(s,List.of(new Allocation(11,30)));
        var e=ReportNumberEvidence.category(s,s.candidates().get(0),scenarios);
        assertTrue(e.verifies("30% 조정 가정, 실제 검토액은 12,000원, 배달 예산은 48,000원"));
        assertFalse(e.verifies("18,000원 절약"));assertFalse(e.verifies("배달 예산은 42,000원"));
    }
}
