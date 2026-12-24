package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.model.*;
import org.springframework.ai.chat.messages.*;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.sobok.ai.*;
import com.ssafy.sobok.dto.SavingsReportDtos.*;
import com.ssafy.sobok.dto.MonthlyReportDtos.*;
import com.ssafy.sobok.dto.ConsumptionAnalysisDtos.*;
import com.ssafy.sobok.dto.SavingsGuideDtos.*;
import com.ssafy.sobok.service.SavingsReportPolicy;

class SavingsReportAgentsTests {
    @Test void discountCategoryNeverBecomesASavingsCandidateEvenWithPositiveActivity() {
        var child = new CategoryPattern(91L,"할인",1000,null,null,null,null,0,1000,0,true,false,List.of());
        var parent = new CategoryPattern(90L,"할인",1000,null,null,null,null,0,1000,0,true,false,List.of(child));
        var pattern = new MonthlyPattern("2025-01",1000,null,null,null,true,false,List.of(parent),List.of());
        var original = snapshot().baseline();
        var report = new MonthlyReport(original.yearMonth(),original.title(),original.generatedAt(),original.overview(),
            original.summaryLines(),pattern,original.savings());
        assertTrue(new SavingsReportPolicy().candidates(report,List.of(),List.of()).isEmpty());
    }
    static Snapshot snapshot() {
        var pattern=new MonthlyPattern("2025-01",100000,90000L,10000L,null,true,true,List.of(),List.of());
        var guide=new Guide("2025-01","COMPLETED","GUIDE_READY",true,true,90000L,"2025-01",false,100000,10000L,
            20000,10000,0L,List.of(),List.of(),"rules-v1",List.of());
        return new Snapshot(new MonthlyReport("2025-01","리포트",LocalDateTime.of(2025,2,1,0,0),
            new Overview(100000,90000L,-10000L,null),List.of(),pattern,guide),
            List.of(new Candidate(11,"배달",60000,10000L,12000,10000,1,2,1),new Candidate(12,"쇼핑",40000,0L,8000,0,0,0,0)),List.of(),List.of(),"v1");
    }
    private ChatResponse tool(String name,String args) {
        var output=AssistantMessage.builder().content("").toolCalls(List.of(new AssistantMessage.ToolCall("call-id","function",name,args))).build();
        return new ChatResponse(List.of(new Generation(output,ChatGenerationMetadata.builder().finishReason("tool_calls").build())));
    }
    private ChatResponse text(String text,String finish) { return new ChatResponse(List.of(new Generation(new AssistantMessage(text),ChatGenerationMetadata.builder().finishReason(finish).build()))); }
    private SavingsReportAgents agents(ChatModel model) {
        return new SavingsReportAgents(model,new ObjectMapper(),new AiAvailability(true,"test-key","http://localhost:1","fixture"),new SavingsReportPolicy(),"fixture","fixture-analysis",120,420,850);
    }
    @Test void comparisonFeedbackFrequencyAndTimeReachTheSpecialistWithVerifiedNumbersAndBoundedCalls() {
        var base=snapshot();
        var current=new CategoryDetail(11,4,60000,List.of(new MerchantDetail("배달상점",60000,4,false)),List.of(new PurchaseDetail("배달상점","2025-01-02",15000,"도시락")),new PaymentPattern(3,List.of(new TimePattern("늦은 밤",3,45000))));
        var previous=new CategoryDetail(11,2,20000,List.of(new MerchantDetail("배달상점",20000,2,false)),List.of(new PurchaseDetail("배달상점","2024-11-02",10000,"도시락")),new PaymentPattern(2,List.of(new TimePattern("점심",2,20000))));
        var comparison=new ComparisonContext("LATEST_AVAILABLE","2024-11",20000L,false,"최근 기록 월과 비교",List.of(new CategoryComparison(11,20000,previous,List.of(new Reflection(11,"배달상점","REGRETTED",10000,1,"2024-11")))));
        var rich=new Snapshot(base.baseline(),base.candidates(),List.of(),List.of(),base.version(),List.of(current),comparison);
        var model=mock(ChatModel.class);
        String finding="비교 월 2만원·2회에서 이번 6만원·4회로 늘었고 늦은 밤 결제가 있어요. 후회한 주문은 미리 준비한 도시락으로 대체해요.";
        when(model.call(any(Prompt.class))).thenReturn(
            tool("analyze_and_simulate","{\"categoryIds\":[11],\"focus\":\"시간대와 후회 소비 비교\"}"),
            tool("simulate_savings","{\"findings\":[{\"categoryId\":11,\"text\":\""+finding+"\"}],\"scenarios\":[{\"categoryId\":11,\"percent\":20}]}"),
            text("{\"summary\":\"반복 주문의 대체 식사를 준비해요\",\"analysis\":[{\"categoryId\":11,\"text\":\""+finding+"\"}],\"actions\":[{\"scenarioId\":\"S1\",\"title\":\"도시락 미리 준비\",\"how\":\"필수 식사는 유지하고 늦은 밤 주문을 미리 준비한 식사로 대체해요\"}]}","stop"));
        var outcome=agents(model).generate(rich);assertFalse(outcome.fallback());assertEquals(finding,outcome.result().analysis().get(0).text());
        assertFalse(outcome.result().trace().stream().anyMatch(t -> t.tool().equals("repair_numeric_text")));
        var prompts=ArgumentCaptor.forClass(Prompt.class);verify(model,times(3)).call(prompts.capture());
        String worker=prompts.getAllValues().get(1).getInstructions().stream().map(m -> m.getText()).reduce("",String::concat);
        for(String term:List.of("2024-11","20000","늦은 밤","점심","REGRETTED","도시락","activeDays","LATEST_AVAILABLE"))assertTrue(worker.contains(term),term);
        int[] caps={120,420,850};for(int i=0;i<3;i++)assertEquals(caps[i],((OpenAiChatOptions)prompts.getAllValues().get(i).getOptions()).getMaxCompletionTokens());
        assertTrue(ReportNumberEvidence.category(rich,rich.candidates().get(0),List.of()).verifies("3일 동안 결제, 비교 월 2회"));
        assertFalse(ReportNumberEvidence.category(rich,rich.candidates().get(0),List.of()).verifies("9일 동안 결제"));
    }
    @Test void priorReportAdviceIsScopedAndPassedToBothRolesWithFormalStyleAndNoAdditionalCalls() {
        var base=snapshot();
        var prior=new PreviousReport("2024-12","READY",List.of(new Finding(11,"이전 배달 분석입니다"),new Finding(12,"다른 카테고리의 과거 분석")),List.of(new PriorAdvice(11L,"도시락 준비","남은 재료를 활용하는 도시락을 제안합니다"),new PriorAdvice(12L,"전달하지 않을 조언","다른 카테고리 과거 조언")));
        var snapshot=new Snapshot(base.baseline(),base.candidates(),base.quiz(),base.reflections(),base.version(),base.details(),null,prior);
        var model=mock(ChatModel.class);String finding="이전 도시락 계획을 현재 주문과 비교했습니다. 준비 가능한 식사는 대체하는 방안을 제안합니다.";
        when(model.call(any(Prompt.class))).thenReturn(tool("analyze_and_simulate","{\"categoryIds\":[11],\"focus\":\"이전 계획 검토\"}"),
            tool("simulate_savings","{\"findings\":[{\"categoryId\":11,\"text\":\""+finding+"\"}],\"scenarios\":[{\"categoryId\":11,\"percent\":20}]}"),
            text("{\"summary\":\"선택 주문을 대체합니다\",\"analysis\":[{\"categoryId\":11,\"text\":\""+finding+"\"}],\"actions\":[{\"scenarioId\":\"S1\",\"title\":\"도시락 준비\",\"how\":\"이전 계획을 참고해 남은 재료로 식사를 준비하는 방안을 제안합니다\"}]}","stop"));
        assertFalse(agents(model).generate(snapshot).fallback());
        var captured=ArgumentCaptor.forClass(Prompt.class);verify(model,times(3)).call(captured.capture());
        for(int i:List.of(1,2)) {
            String input=captured.getAllValues().get(i).getInstructions().stream().map(m -> m instanceof ToolResponseMessage toolMessage
                ? toolMessage.getResponses().stream().map(ToolResponseMessage.ToolResponse::responseData).reduce("",String::concat):m.getText()).reduce("",String::concat);
            assertTrue(input.contains("2024-12"));assertTrue(input.contains("남은 재료"));assertFalse(input.contains("다른 카테고리 과거 조언"));
            assertTrue(input.contains("격식체"));
        }
    }
    @Test void nativeDelegationSpecialistSimulationAndFinalSynthesisUseExactlyThreeBoundedCalls() {
        var model=mock(ChatModel.class);
        when(model.call(any(Prompt.class))).thenReturn(
            tool("analyze_and_simulate","{\"categoryIds\":[11],\"focus\":\"배달 점검\"}"),
            tool("simulate_savings","{\"findings\":[{\"categoryId\":11,\"text\":\"선택적인 배달 지출을 점검해요\"}],\"scenarios\":[{\"categoryId\":11,\"percent\":20}]}"),
            text("{\"summary\":\"필수 소비를 지키면서 배달 예산을 점검해요\",\"analysis\":[{\"categoryId\":11,\"text\":\"배달 지출이 늘었어요\"}],\"actions\":[{\"scenarioId\":\"S1\",\"title\":\"배달 예산 정하기\",\"how\":\"선택 가능한 배달부터 주간 예산을 정해요\"}]}","stop"));
        var result=agents(model).generate(snapshot());
        assertFalse(result.fallback());assertEquals(3,result.result().calls());
        assertEquals(10000,result.result().simulations().get(0).saving());
        assertEquals(90000,result.result().simulations().get(0).afterAmount());
        assertEquals(3,result.result().trace().size());
        var prompts=ArgumentCaptor.forClass(Prompt.class);verify(model,times(3)).call(prompts.capture());
        int[] caps={120,420,850};
        for(int i=0;i<3;i++) {
            var options=(OpenAiChatOptions)prompts.getAllValues().get(i).getOptions();
            assertEquals(i==1?"fixture-analysis":"fixture",options.getModel());
            assertEquals(caps[i],options.getMaxCompletionTokens());assertFalse(options.getInternalToolExecutionEnabled());
            if(i<2) {
                String required=i==0?"analyze_and_simulate":"simulate_savings";
                assertEquals(Map.of("type","function","function",Map.of("name",required)),options.getToolChoice());
                assertEquals(Boolean.FALSE,options.getParallelToolCalls());
            } else {
                assertNull(options.getToolChoice());
            }
        }
        assertTrue(prompts.getAllValues().get(2).getInstructions().stream().anyMatch(m -> m instanceof ToolResponseMessage));
    }
    @Test void hallucinatedCategoryAndUnexpectedToolsStopImmediatelyWithoutRetry() {
        for(var response:List.of(tool("analyze_and_simulate","{\"categoryIds\":[999],\"focus\":\"x\"}"),tool("delete_expenses","{}"))) {
            var model=mock(ChatModel.class);when(model.call(any(Prompt.class))).thenReturn(response);
            var result=agents(model).generate(snapshot());assertTrue(result.fallback());assertEquals(1,result.result().calls());verify(model,times(1)).call(any(Prompt.class));
        }
    }
    @Test void duplicateDelegationsFromProviderAreNeverExecuted() {
        String args="{\"categoryIds\":[11],\"focus\":\"반복 결제\"}";
        var output=AssistantMessage.builder().content("").toolCalls(List.of(
            new AssistantMessage.ToolCall("first","function","analyze_and_simulate",args),
            new AssistantMessage.ToolCall("second","function","analyze_and_simulate",args))).build();
        var model=mock(ChatModel.class);
        when(model.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(output))));
        var outcome=agents(model).generate(snapshot());
        assertEquals("REPORT_UNEXPECTED_TOOL",outcome.errorCode());
        verify(model,times(1)).call(any(Prompt.class));
    }
    @Test void foreignCategoryInWorkerAndFractionalPercentNeverReachTheCalculator() {
        for(String scenarios:List.of("[{\"categoryId\":12,\"percent\":20}]","[{\"categoryId\":11,\"percent\":2.5}]")) {
            var model=mock(ChatModel.class);when(model.call(any(Prompt.class))).thenReturn(
                tool("analyze_and_simulate","{\"categoryIds\":[11],\"focus\":\"배달\"}"),
                tool("simulate_savings","{\"findings\":[{\"categoryId\":11,\"text\":\"배달 점검\"}],\"scenarios\":"+scenarios+"}"));
            assertTrue(agents(model).generate(snapshot()).fallback());verify(model,times(2)).call(any(Prompt.class));
        }
    }
    @Test void truncatedResultsAndTransportFailuresDoNotRetryOrExposePartialNarrative() {
        var model=mock(ChatModel.class);when(model.call(any(Prompt.class))).thenReturn(text("{partial","length"));
        var limited=agents(model).generate(snapshot());assertTrue(limited.fallback());assertEquals("REPORT_OUTPUT_LIMIT",limited.errorCode());
        assertTrue(limited.result().notice().contains("출력 토큰 상한"));verify(model,times(1)).call(any(Prompt.class));
        reset(model);when(model.call(any(Prompt.class))).thenThrow(new RuntimeException("network"));
        assertEquals(1,agents(model).generate(snapshot()).result().calls());verify(model,times(1)).call(any(Prompt.class));
    }
    @Test void missingToolStopsButUnverifiedWorkerNumbersAreRepairedWithoutAbortingTheReport() {
        var model=mock(ChatModel.class);when(model.call(any(Prompt.class))).thenReturn(text("분석했습니다","stop"));
        var missing=agents(model).generate(snapshot());
        assertEquals("REPORT_TOOL_NOT_CALLED",missing.errorCode());
        assertEquals("ORCHESTRATOR_PLAN",missing.result().trace().get(0).role());
        reset(model);when(model.call(any(Prompt.class))).thenReturn(
            tool("analyze_and_simulate","{\"categoryIds\":[11],\"focus\":\"배달\"}"),
            tool("simulate_savings","{\"findings\":[{\"categoryId\":11,\"text\":\"20% 줄이세요\"}],\"scenarios\":[]}"),
            text("{\"summary\":\"필수 소비를 유지하며 점검해요\",\"analysis\":[{\"categoryId\":11,\"text\":\"필요한 배달인지 점검해요\"}],\"actions\":[]}","stop"));
        var repaired=agents(model).generate(snapshot());
        assertFalse(repaired.fallback());assertNull(repaired.errorCode());
        assertTrue(repaired.result().trace().stream().anyMatch(t -> t.role().equals("SPECIALIST_VALIDATION") && t.tool().equals("repair_numeric_text")));
        assertTrue(repaired.result().notice().contains("실천 방법은 유지"));
        assertEquals(3,repaired.result().calls());verify(model,times(3)).call(any(Prompt.class));
    }
    @Test void onlyInvalidNumericFieldsAreReplacedAndValidAiTextAndScenariosRemain() {
        var model=mock(ChatModel.class);
        when(model.call(any(Prompt.class))).thenReturn(
            tool("analyze_and_simulate","{\"categoryIds\":[11],\"focus\":\"배달 점검\"}"),
            tool("simulate_savings","{\"findings\":[{\"categoryId\":11,\"text\":\"999,999원을 줄이고 주 2회만 주문하세요\"}],\"scenarios\":[{\"categoryId\":11,\"percent\":20}]}"),
            text("{\"summary\":\"800,000원을 절약해요\",\"analysis\":[{\"categoryId\":11,\"text\":\"등록된 배달 지출 60,000원을 점검해요\"}],\"actions\":[{\"scenarioId\":\"S1\",\"title\":\"배달 예산 정하기\",\"how\":\"주 2회 주문하고 9,999원을 줄이세요\"}]}","stop"));
        var outcome=agents(model).generate(snapshot());
        assertFalse(outcome.fallback());assertNull(outcome.errorCode());assertEquals(3,outcome.result().calls());
        assertTrue(outcome.result().summary().contains("100,000원"));
        assertFalse(outcome.result().summary().contains("800,000"));
        assertEquals("등록된 배달 지출 60,000원을 점검해요",outcome.result().analysis().get(0).text());
        assertEquals("배달 예산 정하기",outcome.result().actions().get(0).title());
        assertTrue(outcome.result().actions().get(0).how().contains("직접 준비할 식사"));
        assertFalse(outcome.result().actions().get(0).how().contains("9,999"));
        assertEquals(10000,outcome.result().simulations().get(0).saving());
        var prompts=ArgumentCaptor.forClass(Prompt.class);verify(model,times(3)).call(prompts.capture());
        var toolMessage=prompts.getAllValues().get(2).getInstructions().stream().filter(m -> m instanceof ToolResponseMessage).findFirst().orElseThrow();
        assertFalse(toolMessage.getText().contains("999,999"));
        int[] caps={120,420,850};
        for(int i=0;i<3;i++) assertEquals(caps[i],((OpenAiChatOptions)prompts.getAllValues().get(i).getOptions()).getMaxCompletionTokens());
    }
    @Test void serverBackedMoneyAndPercentAreAcceptedInWorkerAndFinalNarrativeWithoutMoreCallsOrTokens() {
        var model=mock(ChatModel.class);
        when(model.call(any(Prompt.class))).thenReturn(
            tool("analyze_and_simulate","{\"categoryIds\":[11],\"focus\":\"배달 점검\"}"),
            tool("simulate_savings","{\"findings\":[{\"categoryId\":11,\"text\":\"6만원의 배달 소비에서 20% 조정 가정으로 1만원 줄이는 안을 비교해요\"}],\"scenarios\":[{\"categoryId\":11,\"percent\":20}]}"),
            text("{\"summary\":\"총 100,000원에서 10,000원을 조정하면 90,000원이에요\",\"analysis\":[{\"categoryId\":11,\"text\":\"배달 6만원에서 1만원 조정 후 5만원이에요\"}],\"actions\":[{\"scenarioId\":\"S1\",\"title\":\"배달 예산 5만원 점검\",\"how\":\"20% 조정 가정을 참고해 필수 소비는 유지해요\"}]}","stop"));
        var outcome=agents(model).generate(snapshot());
        assertFalse(outcome.fallback());assertNull(outcome.errorCode());assertEquals(3,outcome.result().calls());
        assertEquals(10000,outcome.result().simulations().get(0).saving());
        var prompts=ArgumentCaptor.forClass(Prompt.class);verify(model,times(3)).call(prompts.capture());
        int[] caps={120,420,850};
        for(int i=0;i<3;i++) assertEquals(caps[i],((OpenAiChatOptions)prompts.getAllValues().get(i).getOptions()).getMaxCompletionTokens());
    }
    @Test void quizHasUniquePurchasesPrioritizesAmountAndCountsDistinctPaymentsNotProductRows() {
        var policy=new SavingsReportPolicy();var day=LocalDateTime.of(2025,1,2,12,0);
        var lines=List.of(new TradeLine(1,"고액",day,50000,11L,30000),new TradeLine(1,"고액",day,50000,12L,20000),
            new TradeLine(2,"카페",day,5000,11L,5000),new TradeLine(3,"카페",day,6000,11L,6000),new TradeLine(4,"식사",day,8000,11L,8000));
        var questions=policy.questions(lines,Set.of());
        assertEquals(3,questions.size());assertEquals(50000,questions.get(0).amount());
        assertEquals(2,questions.get(1).count());assertEquals(11000,questions.get(1).amount());
        var ids=questions.stream().flatMap(q -> q.expenseIds().stream()).toList();assertEquals(ids.size(),new HashSet<>(ids).size());
        assertEquals(0,policy.questions(lines,Set.of(1L,2L,3L,4L)).size());
        assertEquals(1,policy.questions(List.of(lines.get(0)),Set.of()).size());
    }
    @Test void selectedTransactionEvidenceReachesSpecialistAndSurvivesSynthesisWithoutExtraCalls() {
        var base=snapshot();
        var rich=new Snapshot(base.baseline(),base.candidates(),base.quiz(),base.reflections(),base.version(),List.of(
            new CategoryDetail(11,3,30000,List.of(new MerchantDetail("배달상점",30000,3,false)),List.of(new PurchaseDetail("배달상점","2025-01-02",10000,"도시락"))),
            new CategoryDetail(12,1,40000,List.of(new MerchantDetail("선택되지않은가게",40000,1,false)),List.of())));
        var model=mock(ChatModel.class);
        String finding="배달상점에서 3회 결제한 30,000원을 확인해요. 도시락 주문 중 선택 가능한 소비는 직접 준비하는 대안과 비교해요";
        when(model.call(any(Prompt.class))).thenReturn(
            tool("analyze_and_simulate","{\"categoryIds\":[11],\"focus\":\"반복 배달\"}"),
            tool("simulate_savings","{\"findings\":[{\"categoryId\":11,\"text\":\""+finding+"\"}],\"scenarios\":[{\"categoryId\":11,\"percent\":24}]}"),
            text("{\"summary\":\"반복 배달부터 대체해요\",\"analysis\":[{\"categoryId\":11,\"text\":\"다음 달에는 지출을 점검해요\"}],\"actions\":[{\"scenarioId\":\"S1\",\"title\":\"선택 주문 대체\",\"how\":\"배달상점 주문 중 직접 준비 가능한 식사를 골라 바꿔요\"}]}","stop"));
        var outcome=agents(model).generate(rich);
        assertFalse(outcome.fallback());assertEquals(finding,outcome.result().analysis().get(0).text());
        assertFalse(outcome.result().trace().stream().anyMatch(t -> t.tool().equals("repair_numeric_text")));
        var captured=ArgumentCaptor.forClass(Prompt.class);verify(model,times(3)).call(captured.capture());
        String input=captured.getAllValues().get(1).getInstructions().stream().map(m -> m.getText()).reduce("",String::concat);
        assertTrue(input.contains("배달상점"));assertTrue(input.contains("도시락"));assertTrue(input.contains("\"count\":3"));
        assertFalse(input.contains("선택되지않은가게"));
    }
    @Test void numericRepairKeepsVerifiedMerchantItemAndPracticalAdviceSentencesWithoutAdditionalCalls() {
        var base=snapshot();
        var rich=new Snapshot(base.baseline(),base.candidates(),base.quiz(),base.reflections(),base.version(),List.of(
            new CategoryDetail(11,3,30000,List.of(new MerchantDetail("배달상점",30000,3,false)),List.of(new PurchaseDetail("배달상점","2025-01-02",10000,"도시락")))));
        var model=mock(ChatModel.class);
        String finding="배달상점에서 999,999원 썼어요. 도시락 주문은 직접 준비할 식사로 대체하고 필수 식사는 유지해요.";
        when(model.call(any(Prompt.class))).thenReturn(
            tool("analyze_and_simulate","{\"categoryIds\":[11],\"focus\":\"배달\"}"),
            tool("simulate_savings","{\"findings\":[{\"categoryId\":11,\"text\":\""+finding+"\"}],\"scenarios\":[{\"categoryId\":11,\"percent\":20}]}"),
            text("{\"summary\":\"999,999원 절약해요. 선택 주문을 직접 준비할 식사로 바꿔요.\",\"analysis\":[{\"categoryId\":11,\"text\":\""+finding+"\"}],\"actions\":[{\"scenarioId\":\"S1\",\"title\":\"배달 대체 실천\",\"how\":\"주 7회 줄여요. 배달상점의 도시락 주문을 직접 준비하는 식사로 바꿔요.\"}]}","stop"));
        var outcome=agents(model).generate(rich);
        assertFalse(outcome.fallback());assertEquals(3,outcome.result().calls());
        assertEquals("도시락 주문은 직접 준비할 식사로 대체하고 필수 식사는 유지해요.",outcome.result().analysis().get(0).text());
        assertEquals("배달상점의 도시락 주문을 직접 준비하는 식사로 바꿔요.",outcome.result().actions().get(0).how());
        assertFalse(outcome.result().summary().contains("999,999"));
        verify(model,times(3)).call(any(Prompt.class));
    }
    @Test void entirelyUnverifiedFieldsUseActualMerchantItemsAndCategoryAlternativesInsteadOfGenericAdvice() {
        var base=snapshot();
        var rich=new Snapshot(base.baseline(),base.candidates(),base.quiz(),base.reflections(),base.version(),List.of(
            new CategoryDetail(11,3,30000,List.of(new MerchantDetail("배달상점",30000,3,false)),List.of(new PurchaseDetail("배달상점","2025-01-02",10000,"도시락")))));
        var model=mock(ChatModel.class);
        when(model.call(any(Prompt.class))).thenReturn(
            tool("analyze_and_simulate","{\"categoryIds\":[11],\"focus\":\"배달\"}"),
            tool("simulate_savings","{\"findings\":[{\"categoryId\":11,\"text\":\"999,999원 소비를 줄여요\"}],\"scenarios\":[{\"categoryId\":11,\"percent\":20}]}"),
            text("{\"summary\":\"선택 주문부터 대체해요\",\"analysis\":[{\"categoryId\":11,\"text\":\"주 7회 주문을 줄여요\"}],\"actions\":[{\"scenarioId\":\"S1\",\"title\":\"배달 대체\",\"how\":\"주 7회 주문을 줄여요\"}]}","stop"));
        var outcome=agents(model).generate(rich);assertFalse(outcome.fallback());
        String analysis=outcome.result().analysis().get(0).text();
        assertTrue(analysis.contains("배달상점"));assertTrue(analysis.contains("도시락"));assertTrue(analysis.contains("직접 준비할 식사"));
        assertTrue(outcome.result().actions().get(0).how().contains("직접 준비할 식사"));
        assertFalse(analysis.contains("999,999"));assertEquals(3,outcome.result().calls());
    }
    @Test void comparisonNoticesDistinguishFirstBaselinePreviousMonthAndGapsWhileMarkingPartialMonths() {
        var base=snapshot().baseline();var policy=new SavingsReportPolicy();
        var guide=mock(Guide.class);when(guide.periodState()).thenReturn("IN_PROGRESS");
        var current=new MonthlyReport("2025-01",base.title(),base.generatedAt(),base.overview(),base.summaryLines(),base.analysis(),guide);
        var first=policy.comparison(current,null,List.of(),snapshot().candidates(),List.of());
        assertEquals("BASELINE",first.mode());assertTrue(first.notice().contains("첫 기준 리포트"));assertTrue(first.partialCurrentMonth());assertTrue(first.notice().contains("단순 비교"));
        var previous=new MonthlyReport("2024-12",base.title(),base.generatedAt(),base.overview(),base.summaryLines(),base.analysis(),base.savings());
        assertEquals("PREVIOUS_MONTH",policy.comparison(current,previous,List.of(),snapshot().candidates(),List.of()).mode());
        var older=new MonthlyReport("2024-09",base.title(),base.generatedAt(),base.overview(),base.summaryLines(),base.analysis(),base.savings());
        var gap=policy.comparison(current,older,List.of(),snapshot().candidates(),List.of());
        assertEquals("LATEST_AVAILABLE",gap.mode());assertTrue(gap.notice().contains("2024-09"));assertTrue(gap.notice().contains("전월 대비 수치는 아닙니다"));
    }
    @Test void detailedEvidenceGroupsDistinctPaymentsAndKeepsOnlyTopThreeSamples() {
        var policy=new SavingsReportPolicy();var day=LocalDateTime.of(2025,1,2,12,0);
        var lines=new ArrayList<TradeLine>();
        for(int i=1;i<=5;i++)lines.add(new TradeLine(i,"11번가",day,1000*i,11L,1000*i,"A6 노트"));
        lines.add(lines.get(0));
        lines.add(new TradeLine(9,"다른 업종",day,9000,12L,9000,"상품"));
        var details=policy.details(lines,snapshot().candidates(),List.of(new Reflection(11,"11번가","ESSENTIAL",1000,1)));
        var detail=details.get(0);
        assertEquals(5,detail.purchaseCount());assertEquals(15000,detail.observedAmount());
        assertEquals(5,detail.merchants().get(0).count());assertTrue(detail.merchants().get(0).protectedExpense());
        assertEquals(3,detail.purchases().size());assertEquals(5000,detail.purchases().get(0).amount());
        assertEquals(1,detail.pattern().activeDays());assertEquals(5,detail.pattern().times().get(0).count());
        var base=snapshot();var rich=new Snapshot(base.baseline(),base.candidates(),base.quiz(),base.reflections(),base.version(),details);
        var evidence=ReportNumberEvidence.category(rich,rich.candidates().get(0),List.of());
        assertTrue(evidence.verifies("11번가에서 A6 노트 등 5회 결제한 15,000원을 확인해요"));
        assertFalse(evidence.verifies("11번가에서 6회 결제했어요"));
    }
    @Test void merchantEvidenceKeepsFrequentSmallPurchasesWithinTheSameThreeSampleBudget() {
        var policy=new SavingsReportPolicy();var day=LocalDateTime.of(2025,1,2,12,0);
        var lines=new ArrayList<TradeLine>(List.of(
            new TradeLine(1,"고액 상호",day,20000,11L,20000,"상품 A"),
            new TradeLine(2,"중간 상호",day,15000,11L,15000,"상품 B"),
            new TradeLine(3,"단발 상호",day,10000,11L,10000,"상품 C")));
        for(int i=4;i<=8;i++)lines.add(new TradeLine(i,"반복 소액",day.plusDays(i),1000,11L,1000,"준비 음료"));
        lines.add(lines.getLast()); // Duplicate product rows must not inflate payment frequency.
        var details=policy.details(lines,snapshot().candidates(),List.of(new Reflection(11,"반복 소액","ESSENTIAL",1000,1)));
        var detail=details.getFirst();
        assertEquals(8,detail.purchaseCount());assertEquals(50000,detail.observedAmount());
        assertEquals(List.of("고액 상호","중간 상호","반복 소액"),detail.merchants().stream().map(MerchantDetail::name).toList());
        assertEquals(5,detail.merchants().getLast().count());assertTrue(detail.merchants().getLast().protectedExpense());
        assertEquals(3,detail.purchases().size());
        var base=snapshot();var rich=new Snapshot(base.baseline(),base.candidates(),List.of(),List.of(),base.version(),details);
        assertTrue(ReportNumberEvidence.category(rich,base.candidates().getFirst(),List.of()).verifies("반복 소액에서 5회 결제한 5,000원입니다."));
        assertEquals(detail,policy.details(lines.reversed(),base.candidates(),List.of(new Reflection(11,"반복 소액","ESSENTIAL",1000,1))).getFirst());
    }
    @Test void noAdjustmentReportPreservesSpecificAlternativesAndRequiresNoExtraModelCalls() {
        var model=mock(ChatModel.class);
        String finding="등록된 배달 소비에서 필수 식사는 유지합니다. 준비 가능한 날에는 보유 식재료를 활용하는 방안을 제안합니다.";
        when(model.call(any(Prompt.class))).thenReturn(
            tool("analyze_and_simulate","{\"categoryIds\":[11],\"focus\":\"유지할 소비와 대안\"}"),
            tool("simulate_savings","{\"findings\":[{\"categoryId\":11,\"text\":\""+finding+"\"}],\"scenarios\":[]}"),
            text("{\"summary\":\"필수 소비를 유지합니다\",\"analysis\":[{\"categoryId\":11,\"text\":\""+finding+"\"}],\"actions\":[]}","stop"));
        var result=agents(model).generate(snapshot());
        assertFalse(result.fallback());assertTrue(result.result().simulations().isEmpty());assertTrue(result.result().actions().isEmpty());
        assertEquals(finding,result.result().analysis().getFirst().text());
        var prompts=ArgumentCaptor.forClass(Prompt.class);verify(model,times(3)).call(prompts.capture());
        int[] caps={120,420,850};
        for(int i=0;i<3;i++)assertEquals(caps[i],((OpenAiChatOptions)prompts.getAllValues().get(i).getOptions()).getMaxCompletionTokens());
        String input=prompts.getAllValues().get(1).getInstructions().getFirst().getText();
        assertTrue(input.contains("상품 단서가 없으면 품목을 만들지 않는다"));
        assertTrue(input.contains("일부 거래의 평가"));
        assertTrue(prompts.getAllValues().get(2).getInstructions().getLast().getText().contains("관찰→해석→실행 가능한 대안"));
        assertTrue(prompts.getAllValues().getFirst().getInstructions().getFirst().getText().contains("analyze_and_simulate를 한 번 호출"));
        assertFalse(prompts.getAllValues().getLast().getInstructions().getFirst().getText().contains("analyze_and_simulate를 한 번 호출"));
    }
    @Test void expandedNarrativesSurviveValidationWhileOversizedOutputStillFallsBack() {
        String finding="등록된 배달 소비는 필요한 식사를 해결하는 소비와 준비 가능한 식사를 주문한 소비를 구분해서 살펴볼 필요가 있습니다. "
            +"필수 식사를 줄이는 대신 남아 있는 식재료와 준비할 여유가 있는지 먼저 확인하는 방법을 제안합니다. "
            +"조리가 가능한 상황에서는 보유 식재료를 활용하고, 직접 준비하기 어려운 상황에서는 필요한 주문을 유지합니다. "
            +"회고가 없는 거래의 만족도와 주문 이유는 단정하지 않습니다.";
        String detail=finding+" 대체 방법을 적용할 때도 식사의 목적을 유지하고, 원하지 않는 추가 구매가 발생하지 않는지 확인합니다. "
            +"다음 달에는 실제 소비 기록과 회고를 비교해 이 방법이 본인에게 맞았는지 검토하는 방안을 제안합니다.";
        String how="식사를 직접 준비할 수 있는 상황인지 먼저 확인하고, 보유한 식재료로 해결 가능한 식사부터 주문 대신 준비합니다. "
            +"별도 재료를 더 구매해야 하거나 준비하기 어려운 상황에서는 필요한 주문을 유지합니다. "
            +"만족한 소비를 무조건 줄이기보다 대체 가능한 선택을 구분해서 적용하며, 다음 달 실제 결제 기록과 회고를 바탕으로 유지 여부를 확인하는 방법을 제안합니다.";
        assertTrue(finding.length()>180 && finding.length()<=360);
        assertTrue(detail.length()>300 && detail.length()<=600);
        assertTrue(how.length()>180 && how.length()<=240);
        for(boolean oversized:List.of(false,true)) {
            var model=mock(ChatModel.class);
            String narrative=oversized?"검증된 근거로 소비를 분석합니다. ".repeat(50):detail;
            when(model.call(any(Prompt.class))).thenReturn(
                tool("analyze_and_simulate","{\"categoryIds\":[11],\"focus\":\"소비의 목적을 유지하는 대안\"}"),
                tool("simulate_savings","{\"findings\":[{\"categoryId\":11,\"text\":\""+finding+"\"}],\"scenarios\":[{\"categoryId\":11,\"percent\":20}]}"),
                text("{\"summary\":\"필수 식사는 유지하며 대체 가능한 주문을 조정합니다\",\"analysis\":[{\"categoryId\":11,\"text\":\""+narrative+"\"}],\"actions\":[{\"scenarioId\":\"S1\",\"title\":\"준비 가능한 식사부터 대체\",\"how\":\""+how+"\"}]}","stop"));
            var result=agents(model).generate(snapshot());assertEquals(oversized,result.fallback());
            if(!oversized){assertEquals(detail,result.result().analysis().getFirst().text());assertEquals(how,result.result().actions().getFirst().how());}
            else assertEquals("REPORT_TEXT_TOO_LONG",result.errorCode());
            var prompts=ArgumentCaptor.forClass(Prompt.class);verify(model,times(3)).call(prompts.capture());
            int[] caps={120,420,850};
            for(int i=0;i<3;i++)assertEquals(caps[i],((OpenAiChatOptions)prompts.getAllValues().get(i).getOptions()).getMaxCompletionTokens());
        }
    }
    @Test void calendarUsesReportMonthAndReachesBothRolesWithoutAdditionalCalls() throws Exception {
        var base=snapshot();var report=base.baseline();
        String[] seasons={"겨울","겨울","봄","봄","봄","여름","여름","여름","가을","가을","가을","겨울"};
        for(int month=1;month<=12;month++) {
            String selected=String.format("2025-%02d",month);
            var baseline=new MonthlyReport(selected,report.title(),report.generatedAt(),report.overview(),report.summaryLines(),report.analysis(),report.savings());
            var rich=new Snapshot(baseline,base.candidates(),List.of(),List.of(),base.version());
            var model=mock(ChatModel.class);
            when(model.call(any(Prompt.class))).thenReturn(
                tool("analyze_and_simulate","{\"categoryIds\":[11],\"focus\":\"계절과 필요성 검토\"}"),
                tool("simulate_savings","{\"findings\":[{\"categoryId\":11,\"text\":\"필요한 식사는 유지합니다. 준비 가능한 식사부터 대체를 검토합니다.\"}],\"scenarios\":[]}"),
                text("{\"summary\":\"목적에 맞는 소비를 유지합니다\",\"analysis\":[{\"categoryId\":11,\"text\":\"필요한 식사는 유지하고 대체 가능한 선택을 검토합니다.\"}],\"actions\":[]}","stop"));
            assertFalse(agents(model).generate(rich).fallback());
            var captured=ArgumentCaptor.forClass(Prompt.class);verify(model,times(3)).call(captured.capture());
            for(int stage:List.of(0,1,2)) {
                String input=captured.getAllValues().get(stage).getInstructions().stream().filter(m -> m instanceof UserMessage).findFirst().orElseThrow().getText();
                var calendar=new ObjectMapper().readTree(input).path("calendar");
                assertEquals(selected,calendar.path("month").asText());assertEquals(seasons[month-1],calendar.path("season").asText());
                assertTrue(calendar.path("basis").asText().contains("미확인"));
            }
        }
    }
    @Test void singlePurchaseIsCautionOnlyEvenWhenAiProposesRecurringReductionAndFallbackIsProtected() {
        var base=snapshot();
        var category=new Candidate(12,"의류",40000,0L,8000,0,0,0,0);
        var detail=new CategoryDetail(12,1,40000,List.of(new MerchantDetail("겨울옷 상점",40000,1,false)),
            List.of(new PurchaseDetail("겨울옷 상점","2025-01-02",40000,"방한 외투")),new PaymentPattern(1,List.of(new TimePattern("오후",1,40000))));
        var rich=new Snapshot(base.baseline(),List.of(category),List.of(),List.of(),base.version(),List.of(detail));
        var model=mock(ChatModel.class);String finding="방한 외투 구매가 확인되지만 실제 용도와 보유 의류는 확인되지 않았습니다. 보유품과 겹치는지 확인하고 추가 구매와 다음 달 예산에 유의하는 방안을 제안합니다.";
        when(model.call(any(Prompt.class))).thenReturn(
            tool("analyze_and_simulate","{\"categoryIds\":[12],\"focus\":\"단발 고액 구매의 목적 확인\"}"),
            tool("simulate_savings","{\"findings\":[{\"categoryId\":12,\"text\":\""+finding+"\"}],\"scenarios\":[{\"categoryId\":12,\"percent\":20}]}"),
            text("{\"summary\":\"필요 목적을 확인하고 추가 구매에 유의합니다\",\"analysis\":[{\"categoryId\":12,\"text\":\""+finding+"\"}],\"actions\":[]}","stop"));
        var result=agents(model).generate(rich);assertFalse(result.fallback());
        assertTrue(result.result().simulations().isEmpty());assertTrue(result.result().actions().isEmpty());assertEquals(finding,result.result().analysis().getFirst().text());
        var prompts=ArgumentCaptor.forClass(Prompt.class);verify(model,times(3)).call(prompts.capture());
        assertTrue(prompts.getAllValues().get(1).getInstructions().getLast().getText().contains("SINGLE_OBSERVED"));
        var response=prompts.getAllValues().get(2).getInstructions().stream().filter(m -> m instanceof ToolResponseMessage).map(m -> (ToolResponseMessage)m).findFirst().orElseThrow();
        assertTrue(response.getResponses().getFirst().responseData().contains("\"scenarios\":[]"));
        var fallback=new SavingsReportPolicy().fallback(rich,"테스트");assertTrue(fallback.simulations().isEmpty());
        assertTrue(fallback.analysis().getFirst().text().contains("추가 구매"));
    }
    @Test void repeatedGamePaymentsCarryRegretAndTimeEvidenceWhileKeepingSimulationAvailable() {
        var base=snapshot();var category=new Candidate(11,"게임 과금",60000,10000L,12000,0,0,1,0);
        var detail=new CategoryDetail(11,3,60000,List.of(new MerchantDetail("게임 상점",60000,3,false)),
            List.of(new PurchaseDetail("게임 상점","2025-01-02",20000,"게임 아이템")),new PaymentPattern(3,List.of(new TimePattern("늦은 밤",3,60000))));
        var previous=new CategoryComparison(11,20000,detail,List.of(new Reflection(11,"게임 상점","REGRETTED",20000,1,"2024-12")));
        var comparison=new ComparisonContext("PREVIOUS_MONTH","2024-12",20000L,false,"전월 비교",List.of(previous));
        var rich=new Snapshot(base.baseline(),List.of(category),List.of(),List.of(),base.version(),List.of(detail),comparison);
        String finding="게임 아이템의 반복 결제가 확인됐고 비교 월 일부 거래에 후회 평가가 있습니다. 취미 자체를 낭비로 단정하지 않고 추가 구매 전 이용 목적과 필요성을 확인하는 방안을 제안합니다.";
        var model=mock(ChatModel.class);when(model.call(any(Prompt.class))).thenReturn(
            tool("analyze_and_simulate","{\"categoryIds\":[11],\"focus\":\"반복 과금과 후회 근거 확인\"}"),
            tool("simulate_savings","{\"findings\":[{\"categoryId\":11,\"text\":\""+finding+"\"}],\"scenarios\":[{\"categoryId\":11,\"percent\":20}]}"),
            text("{\"summary\":\"추가 구매 전 필요성을 확인합니다\",\"analysis\":[{\"categoryId\":11,\"text\":\""+finding+"\"}],\"actions\":[{\"scenarioId\":\"S1\",\"title\":\"추가 과금 보류\",\"how\":\"현재 보유 아이템의 이용 여부를 확인하고 필요성이 확인되지 않은 추가 구매는 보류하는 방안을 제안합니다\"}]}","stop"));
        var result=agents(model).generate(rich);assertFalse(result.fallback());assertEquals(12000,result.result().simulations().getFirst().saving());
        var captured=ArgumentCaptor.forClass(Prompt.class);verify(model,times(3)).call(captured.capture());
        String worker=captured.getAllValues().get(1).getInstructions().getLast().getText();
        for(String fact:List.of("REPEATED_OBSERVED","게임 아이템","REGRETTED","늦은 밤"))assertTrue(worker.contains(fact),fact);
    }
    @Test void observedDateSpacingDistinguishesRepeatedPaymentsFromRegularityAndIsBackwardsCompatible() throws Exception {
        var policy=new SavingsReportPolicy();var day=LocalDateTime.of(2025,1,2,19,0);
        var lines=List.of(new TradeLine(1,"배달의민족",day,10000,11L,10000,"저녁 식사"),
            new TradeLine(2,"배달의민족",day.plusDays(7),10000,11L,10000,"저녁 식사"),
            new TradeLine(3,"배달의민족",day.plusDays(14),10000,11L,10000,"저녁 식사"),
            new TradeLine(4,"배달의민족",day.plusDays(14).plusHours(1),10000,11L,10000,"추가 주문"));
        var detail=policy.details(lines,snapshot().candidates(),List.of()).getFirst();
        assertEquals(4,detail.purchaseCount());assertEquals(3,detail.pattern().activeDays());
        assertEquals("EQUAL_DATE_INTERVALS",detail.pattern().dateRegularity().kind());assertEquals(7,detail.pattern().dateRegularity().intervalDays());
        var varied=new ArrayList<>(lines.subList(0,2));varied.add(new TradeLine(5,"배달의민족",day.plusDays(10),10000,11L,10000,"식사"));
        assertEquals("VARYING_DATE_INTERVALS",policy.details(varied,snapshot().candidates(),List.of()).getFirst().pattern().dateRegularity().kind());
        var sameDay=List.of(lines.getFirst(),new TradeLine(8,"배달의민족",day.plusHours(1),10000,11L,10000,"식사"));
        var sparse=policy.details(sameDay,snapshot().candidates(),List.of()).getFirst();
        assertEquals(2,sparse.purchaseCount());assertEquals("INSUFFICIENT_DATES",sparse.pattern().dateRegularity().kind());assertNull(sparse.pattern().dateRegularity().intervalDays());
        assertNull(new ObjectMapper().readValue("{\"activeDays\":2,\"times\":[]}",PaymentPattern.class).dateRegularity());
        var base=snapshot();var rich=new Snapshot(base.baseline(),base.candidates(),List.of(),List.of(),base.version(),List.of(detail));
        assertTrue(ReportNumberEvidence.category(rich,base.candidates().getFirst(),List.of()).verifies("관측된 결제일은 7일 간격입니다."));
        assertFalse(ReportNumberEvidence.category(rich,base.candidates().getFirst(),List.of()).verifies("관측된 결제일은 8일 간격입니다."));
    }
    @Test void finalWriterReceivesSourceEvidenceAndPurposePreservingAdviceRules() throws Exception {
        var base=snapshot();var day=LocalDateTime.of(2025,1,2,19,0);
        var lines=List.of(new TradeLine(1,"배달의민족",day,20000,11L,20000,"저녁 식사"),
            new TradeLine(2,"배달의민족",day.plusDays(2),20000,11L,20000,"저녁 식사"),
            new TradeLine(3,"배달의민족",day.plusDays(4),20000,11L,20000,"저녁 식사"));
        var details=new SavingsReportPolicy().details(lines,base.candidates(),List.of());
        var rich=new Snapshot(base.baseline(),base.candidates(),List.of(),List.of(),base.version(),details);
        String finding="저녁 식사 주문이 반복 확인됩니다. 식사 목적은 유지하고 준비 가능한 날에 직접 조리해 일부 배달을 대체하는 방안을 제안합니다.";
        var model=mock(ChatModel.class);when(model.call(any(Prompt.class))).thenReturn(
            tool("analyze_and_simulate","{\"categoryIds\":[11],\"focus\":\"식사 목적을 유지하는 대안\"}"),
            tool("simulate_savings","{\"findings\":[{\"categoryId\":11,\"text\":\""+finding+"\"}],\"scenarios\":[{\"categoryId\":11,\"percent\":20}]}"),
            text("{\"summary\":\"식사 목적을 유지하며 배달 방식을 조정합니다\",\"analysis\":[{\"categoryId\":11,\"text\":\""+finding+"\"}],\"actions\":[{\"scenarioId\":\"S1\",\"title\":\"준비 가능한 식사 직접 조리\",\"how\":\"식사 시간은 유지하고 준비 가능한 날에는 보유 식재료로 직접 조리해 일부 배달을 대체하는 방안을 제안합니다\"}]}","stop"));
        assertFalse(agents(model).generate(rich).fallback());
        var captured=ArgumentCaptor.forClass(Prompt.class);verify(model,times(3)).call(captured.capture());
        var response=captured.getAllValues().getLast().getInstructions().stream().filter(m -> m instanceof ToolResponseMessage).map(m -> (ToolResponseMessage)m).findFirst().orElseThrow();
        var evidence=new ObjectMapper().readTree(response.getResponses().getFirst().responseData()).path("evidence");
        assertEquals(1,evidence.size());assertEquals(11,evidence.get(0).path("id").asInt());
        assertEquals("EQUAL_DATE_INTERVALS",evidence.get(0).path("pattern").path("dateRegularity").path("kind").asText());
        assertTrue(evidence.toString().contains("저녁 식사"));
        for(int stage:List.of(1,2)) {
            String rules=captured.getAllValues().get(stage).getInstructions().getFirst().getText();
            assertTrue(rules.contains("다른 시간대로 옮기라는 조언은 하지 않는다"));
            assertTrue(rules.contains("일상 품목·단발 결제·계절만으로 필수 소비로 판정하지 않는다"));
        }
    }
    @Test void scenariosAreRankedByActualSavingsRegardlessOfProposalOrderAndKeepStableIds() {
        var result=new SavingsReportPolicy().simulate(snapshot(),List.of(new Allocation(12,20),new Allocation(11,30)));
        assertEquals(11L,result.get(0).categoryId());assertEquals("S2",result.get(0).id());
        assertEquals(12000,result.get(0).saving());assertEquals(8000,result.get(1).saving());
        assertEquals("COMBINED",result.get(2).id());assertEquals(20000,result.get(2).saving());
    }
    @Test void simulationProtectsEssentialSpendingRejectsDuplicatesAndCombinesWithoutDoubleCounting() {
        var policy=new SavingsReportPolicy();var result=policy.simulate(snapshot(),List.of(new Allocation(11,30),new Allocation(12,20)));
        assertEquals(12000,result.get(0).saving());assertEquals(8000,result.get(1).saving());assertEquals(20000,result.get(2).saving());
        assertEquals(80000,result.get(2).afterAmount());
        assertThrows(IllegalArgumentException.class,() -> policy.simulate(snapshot(),List.of(new Allocation(11,10),new Allocation(11,10))));
        assertThrows(IllegalArgumentException.class,() -> policy.simulate(snapshot(),List.of(new Allocation(999,10))));
        assertThrows(IllegalArgumentException.class,() -> policy.simulate(snapshot(),List.of(new Allocation(11,31))));
    }
}
