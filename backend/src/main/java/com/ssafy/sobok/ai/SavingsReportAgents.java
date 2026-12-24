package com.ssafy.sobok.ai;

import java.util.*;
import org.springframework.ai.chat.model.*;
import org.springframework.ai.chat.messages.*;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.ResponseFormat;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import com.fasterxml.jackson.databind.*;
import com.ssafy.sobok.dto.SavingsReportDtos.*;
import com.ssafy.sobok.service.SavingsReportPolicy;
import com.ssafy.sobok.exception.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClientResponseException;

/** Native tool calls with caller-controlled execution: exactly three model calls at most. */
@Component
public class SavingsReportAgents {
    private static final Logger log=LoggerFactory.getLogger(SavingsReportAgents.class);
    private final ChatModel model;
    private final ObjectMapper json;
    private final AiAvailability availability;
    private final SavingsReportPolicy policy;
    private final String modelName, analysisModel;
    private final int planTokens,workerTokens,writeTokens;
    private static final String COMMON=SavingsReportPrompts.COMMON;
    public SavingsReportAgents(ChatModel model,ObjectMapper json,AiAvailability availability,SavingsReportPolicy policy,
            @Value("${sobok.reports.model:gpt-4.1-mini}") String modelName,
            @Value("${sobok.reports.analysis-model:${sobok.reports.model:gpt-4.1-mini}}") String analysisModel,
            @Value("${sobok.reports.plan-tokens:120}") int planTokens,
            @Value("${sobok.reports.analysis-tokens:420}") int workerTokens,
            @Value("${sobok.reports.write-tokens:850}") int writeTokens) {
        this.model=model;this.json=json;this.availability=availability;this.policy=policy;this.modelName=modelName;this.analysisModel=analysisModel;
        this.planTokens=Math.max(32,Math.min(200,planTokens));this.workerTokens=Math.max(64,Math.min(800,workerTokens));this.writeTokens=Math.max(128,Math.min(1800,writeTokens));
    }
    private String modelDescription() {
        return modelName.equals(analysisModel) ? modelName : "기획·작성 "+modelName+" / 전문 분석 "+analysisModel;
    }
    public String configurationVersion() { return modelName+":"+analysisModel+":"+planTokens+":"+workerTokens+":"+writeTokens+":"+availability.getStatus().available()+":"+SavingsReportPolicy.VERSION; }
    public record Outcome(Result result,boolean fallback,String errorCode) {}
    private static class Budget { int calls,input,output,numericRepairs; String stage="CONFIGURATION"; List<Trace> trace=new ArrayList<>(); }
    private static final class ReportFailure extends IllegalArgumentException {
        final String code;
        ReportFailure(String code) { super(code);this.code=code; }
    }
    public Outcome generate(Snapshot snapshot) {
        var budget=new Budget();
        try {
            availability.requireAvailable();
            if(snapshot.candidates().isEmpty()) throw new IllegalArgumentException("NO_ANALYSIS_DATA");
            var root=Map.of("month",snapshot.baseline().yearMonth(),"period",snapshot.baseline().savings().periodState(),
                "total",snapshot.baseline().overview().totalAmount(),"target",Objects.toString(snapshot.baseline().overview().targetAmount(),"unknown"),
                "categories",snapshot.candidates().stream().map(c -> Map.of(
                    "id",c.categoryId(),"name",c.name(),"spend",c.amount(),"cap",c.capacity(),"regret",c.regretted(),
                    "count",snapshot.details().stream().filter(d -> d.categoryId()==c.categoryId()).mapToInt(CategoryDetail::purchaseCount).sum())).toList(),"comparison",comparisonHeader(snapshot.comparison()),
                "previousReportMonth",snapshot.previousReport()==null?"none":snapshot.previousReport().month(),"calendar",calendarContext(snapshot));
            String overview=encode(root);
            var delegate=tool("analyze_and_simulate","분석할 카테고리를 최대 세 개 선택해 전문 에이전트에 위임한다.","""
                {"type":"object","properties":{"categoryIds":{"type":"array","minItems":1,"maxItems":3,"items":{"type":"integer"}},"focus":{"type":"string","maxLength":100}},"required":["categoryIds","focus"],"additionalProperties":false}
                """);
            var managerMessages=new ArrayList<Message>(List.of(new SystemMessage(COMMON+SavingsReportPrompts.PLAN),new UserMessage(overview)));
            budget.stage="ORCHESTRATOR_PLAN";
            var plan=call(modelName,managerMessages,delegate,planTokens,budget,false);
            var delegation=oneTool(plan,"analyze_and_simulate");
            var args=read(delegation.arguments());
            var chosen=new LinkedHashSet<Long>();
            if(!args.path("categoryIds").isArray() || args.path("categoryIds").isEmpty() || args.path("categoryIds").size()>3) throw new IllegalArgumentException("INVALID_DELEGATION");
            for(var id:args.path("categoryIds")) {
                if(!id.isIntegralNumber() || snapshot.candidates().stream().noneMatch(c -> c.categoryId()==id.longValue()) || !chosen.add(id.longValue())) throw new IllegalArgumentException("INVALID_CATEGORY");
            }
            String focus=args.path("focus").asText(""); if(focus.length()>100) throw new IllegalArgumentException("INVALID_FOCUS");
            budget.trace.add(new Trace("ORCHESTRATOR","analyze_and_simulate",List.copyOf(chosen),"전문 AI에 분석 과제 위임"));
            var selected=snapshot.candidates().stream().filter(c -> chosen.contains(c.categoryId())).toList();
            var worker=tool("simulate_savings","분석 근거와 최대 두 개 카테고리의 감축 비율을 제출한다. 서버가 계산한다. 조정안이 없으면 scenarios를 비운다.","""
                {"type":"object","properties":{"findings":{"type":"array","maxItems":3,"items":{"type":"object","properties":{"categoryId":{"type":"integer"},"text":{"type":"string","maxLength":360}},"required":["categoryId","text"],"additionalProperties":false}},"scenarios":{"type":"array","maxItems":2,"items":{"type":"object","properties":{"categoryId":{"type":"integer"},"percent":{"type":"integer","minimum":1,"maximum":30}},"required":["categoryId","percent"],"additionalProperties":false}}},"required":["findings","scenarios"],"additionalProperties":false}
                """);
            budget.stage="SPECIALIST_ANALYSIS";
            var analysis=call(analysisModel,List.of(new SystemMessage(COMMON+SavingsReportPrompts.ANALYZE),
                new UserMessage(encode(Map.of("budgetBalance",Objects.toString(snapshot.baseline().overview().remainingBudget(),"unknown"),"task",focus,"categories",selected.stream().map(this::compactCandidate).toList(),
                    "evidence",snapshot.details().stream().filter(d -> chosen.contains(d.categoryId())).map(this::compactDetail).toList(),
                    "comparison",comparisonHeader(snapshot.comparison()),"reference",snapshot.comparison()==null?List.of():snapshot.comparison().categories().stream().filter(c -> chosen.contains(c.categoryId())).map(this::compactComparison).toList(),
                    "previousReport",compactPreviousReport(snapshot.previousReport(),chosen,true),"calendar",calendarContext(snapshot))))),worker,workerTokens,budget,false);
            var simulationCall=oneTool(analysis,"simulate_savings");
            var proposal=read(simulationCall.arguments());
            var requests=new ArrayList<Allocation>();
            var proposedCategories=new HashSet<Long>();
            var simulations=proposal.path("scenarios");
            if(!simulations.isArray() || simulations.size()>2) throw new IllegalArgumentException("INVALID_SCENARIOS");
            for(var row:simulations) {
                long category=row.path("categoryId").asLong(-1);
                if(!chosen.contains(category) || !row.path("percent").isIntegralNumber()) throw new IllegalArgumentException("INVALID_SCENARIO_CATEGORY");
                long percent=row.path("percent").longValue();
                if(percent<1 || percent>30 || !proposedCategories.add(category)) throw new IllegalArgumentException("INVALID_SCENARIO_RANGE");
                if(policy.singleObservedPurchase(snapshot,category)) {
                    budget.trace.add(new Trace("SPECIALIST_VALIDATION","single_purchase_caution",List.of(category),"선택 월 한 건의 소비는 반복 감축 가정에서 제외하고 예산·재구매 유의 안내로 처리"));
                } else requests.add(new Allocation(category,percent));
            }
            budget.stage="SIMULATION";
            var scenarios=requests.isEmpty()?List.<Scenario>of():policy.simulate(snapshot,requests);
            budget.stage="SPECIALIST_VALIDATION";
            var findings=findings(proposal.path("findings"),chosen,snapshot,selected,scenarios,budget);
            if(findings.isEmpty()) throw new IllegalArgumentException("MISSING_FINDINGS");
            budget.trace.add(new Trace("SPECIALIST","simulate_savings",requests.stream().map(Allocation::categoryId).toList(),"서버가 비율·필수 보호·중복·금액을 검증하고 계산"));
            var writeMessages=new ArrayList<Message>(managerMessages);
            // Retain the delegation history without asking the writer to delegate again.
            writeMessages.set(0,new SystemMessage(COMMON));
            writeMessages.set(1,new UserMessage(encode(Map.of("calendar",calendarContext(snapshot),
                "budgetBalance",Objects.toString(snapshot.baseline().overview().remainingBudget(),"unknown"),
                "partialMonth",snapshot.comparison()!=null && snapshot.comparison().partialCurrentMonth(),
                "categories",selected.stream().map(c -> List.of(c.categoryId(),c.name())).toList()))));
            writeMessages.add(plan.getResult().getOutput());
            writeMessages.add(ToolResponseMessage.builder().responses(List.of(new ToolResponseMessage.ToolResponse(delegation.id(),delegation.name(),encode(Map.of("findings",findings,"scenarios",scenarios.stream().map(this::compactScenario).toList(),"previousReport",compactPreviousReport(snapshot.previousReport(),chosen,false),"evidence",snapshot.details().stream().filter(d -> chosen.contains(d.categoryId())).map(this::compactDetail).toList()))))).build());
            writeMessages.add(new UserMessage(SavingsReportPrompts.WRITE));
            budget.stage="ORCHESTRATOR_WRITE";
            var finalResponse=call(modelName,writeMessages,null,writeTokens,budget,true);
            budget.stage="NARRATIVE_VALIDATION";
            Narrative narrative;
            try { narrative=json.readValue(finalResponse.getResult().getOutput().getText(),Narrative.class); }
            catch(Exception e) { throw new ReportFailure("REPORT_INVALID_NARRATIVE"); }
            narrative=validateAndRepair(narrative,chosen,scenarios,snapshot,selected,findings,budget);
            budget.trace.add(new Trace("ORCHESTRATOR","compose_report",List.copyOf(chosen),"분석·계산 결과를 채택하고 다음 달 계획 작성"));
            return new Outcome(new Result(narrative.summary(),narrative.analysis(),scenarios,narrative.actions(),List.copyOf(budget.trace),
                    modelDescription(),budget.calls,budget.input,budget.output,(budget.numericRepairs>0?"확인되지 않은 숫자가 포함된 문장만 제외하고, 검증된 소비 분석과 실천 방법은 유지했습니다. 필요한 설명은 실제 거래 근거로 보완했습니다. ":"")
                    +"시뮬레이션은 가정이며 절약을 보장하지 않습니다. 진행 중인 달은 현재까지 등록된 거래 기준입니다."),false,null);
        } catch(RuntimeException error) {
            String code=failureCode(error,budget.stage);
            String reason=failureNotice(code);
            log.warn("AI report fallback | stage={} | reason={} | calls={} | input={} | output={} | type={}",
                budget.stage,code,budget.calls,budget.input,budget.output,error.getClass().getSimpleName());
            budget.trace.add(new Trace(budget.stage,"fallback",List.of(),reason));
            var fallback=policy.fallback(snapshot,reason+" 검증된 규칙 기반 리포트를 대신 제공합니다. 자동으로 AI를 재호출하지 않습니다.");
            return new Outcome(new Result(fallback.summary(),fallback.analysis(),fallback.simulations(),fallback.actions(),List.copyOf(budget.trace),
                modelDescription(),budget.calls,budget.input,budget.output,fallback.notice()),true,code);
        }
    }
    private Map<String,Object> calendarContext(Snapshot snapshot) {
        var month=java.time.YearMonth.parse(snapshot.baseline().yearMonth());
        String season=switch(month.getMonthValue()) {
            case 3,4,5 -> "봄";
            case 6,7,8 -> "여름";
            case 9,10,11 -> "가을";
            default -> "겨울";
        };
        return Map.of("month",month.toString(),"season",season,"basis","한국의 월 기준 참고 계절; 실제 지역·기온·날씨·생활 일정은 미확인");
    }
    private Map<String,Object> compactCandidate(Candidate c) {
        long base=c.amount()-c.protectedAmount();
        long maxPct=base<=0 || c.capacity()<=0?0:java.math.BigDecimal.valueOf(c.capacity()).multiply(java.math.BigDecimal.valueOf(100))
            .divide(java.math.BigDecimal.valueOf(base),0,java.math.RoundingMode.UP).min(java.math.BigDecimal.valueOf(30)).longValueExact();
        return Map.of("guide",SavingsReportPrompts.categoryGuide(c.name()),"id",c.categoryId(),"name",c.name(),"spend",c.amount(),"change",Objects.toString(c.changeAmount(),"unknown"),
            "cap",c.capacity(),"protected",c.protectedAmount(),"maxPct",maxPct,"recentFeedback",List.of(c.satisfied(),c.regretted(),c.essential()));
    }
    private Map<String,Object> compactDetail(CategoryDetail d) {
        return Map.of("id",d.categoryId(),"count",d.purchaseCount(),"observed",d.observedAmount(),
            "purchaseType",d.purchaseCount()==1?"SINGLE_OBSERVED":d.purchaseCount()>1?"REPEATED_OBSERVED":"NO_OBSERVED_PURCHASE",
            "merchants",d.merchants().stream().map(m -> Map.of("name",clip(m.name(),40),"amount",m.amount(),"count",m.count(),"essential",m.protectedExpense())).toList(),
            "largest",d.purchases().stream().map(p -> Map.of("shop",clip(p.merchant(),40),"time",Objects.toString(p.timeBand(),"미상"),"amount",p.amount(),"items",clip(p.items(),80))).toList(),"pattern",compactPattern(d.pattern()));
    }
    private Map<String,Object> compactPattern(PaymentPattern pattern) {
        return pattern==null?Map.of():Map.of("activeDays",pattern.activeDays(),"times",pattern.times().stream().limit(2).map(t -> List.of(t.label(),t.count(),t.amount())).toList(),
            "dateRegularity",pattern.dateRegularity()==null?new DateRegularity("INSUFFICIENT_DATES",null):pattern.dateRegularity());
    }
    private Map<String,Object> compactPreviousReport(PreviousReport previous,Set<Long> chosen,boolean includeAnalysis) {
        if(previous==null)return Map.of();
        return Map.of("month",previous.month(),"status",previous.status(),
            "analysis",includeAnalysis?previous.analysis().stream().filter(f -> chosen.contains(f.categoryId())).limit(3).toList():List.of(),
            "advice",previous.advice().stream().filter(a -> a.categoryId()==null || chosen.contains(a.categoryId())).limit(3).toList());
    }
    private Map<String,Object> comparisonHeader(ComparisonContext c) {
        return c==null?Map.of():Map.of("mode",c.mode(),"month",Objects.toString(c.referenceMonth(),"none"),"total",Objects.toString(c.referenceTotal(),"unknown"),"partialMonth",c.partialCurrentMonth());
    }
    private Map<String,Object> compactComparison(CategoryComparison c) {
        var feedback=c.feedback();
        var counts=List.of("SATISFIED","REGRETTED","ESSENTIAL").stream().map(choice -> feedback.stream().filter(f -> f.choice().equals(choice)).mapToLong(Reflection::count).sum()).toList();
        return Map.of("id",c.categoryId(),"spend",c.referenceAmount(),"evidence",compactDetail(c.reference()),"feedbackCounts",counts,
            "referenceFeedback",feedback.stream().sorted(Comparator.comparingLong(Reflection::amount).reversed()).limit(3).map(f -> List.of(clip(f.merchantName(),40),f.choice(),f.amount(),f.count())).toList());
    }
    private Map<String,Object> compactScenario(Scenario s) {
        return Map.of("id",s.id(),"categoryId",Objects.toString(s.categoryId(),"combined"),"name",s.name(),"percent",s.reductionPercent(),
            "saving",s.saving(),"after",s.afterAmount(),"remaining",Objects.toString(s.remainingBudget(),"unknown"));
    }
    private String clip(String value,int max) { return value==null?"":value.length()<=max?value:value.substring(0,max); }
    private ChatResponse call(String stageModel,List<Message> messages,ToolCallback tool,int tokens,Budget b,boolean jsonOutput) {
        if(++b.calls>3) throw new IllegalStateException("CALL_BUDGET");
        var builder=OpenAiChatOptions.builder().model(stageModel).temperature(0.0).maxCompletionTokens(tokens).N(1).internalToolExecutionEnabled(false);
        if(tool!=null) {
            var function=Map.of("name",tool.getToolDefinition().name());
            builder.toolCallbacks(List.of(tool))
                .toolChoice(Map.of("type","function","function",function))
                .parallelToolCalls(false);
        }
        if(jsonOutput) builder.responseFormat(new ResponseFormat(ResponseFormat.Type.JSON_OBJECT,null));
        var response=model.call(new Prompt(messages,builder.build()));
        if(response!=null && response.getMetadata()!=null && response.getMetadata().getUsage()!=null) {
            var usage=response.getMetadata().getUsage(); b.input+=usage.getPromptTokens(); b.output+=usage.getCompletionTokens();
        }
        if(response==null || response.getResult()==null || response.getResult().getOutput()==null) throw new ReportFailure("REPORT_EMPTY_RESPONSE");
        String finish=response.getResult().getMetadata().getFinishReason();
        if("length".equalsIgnoreCase(finish)) throw new ReportFailure("REPORT_OUTPUT_LIMIT");
        if("content_filter".equalsIgnoreCase(finish)) throw new ReportFailure("REPORT_CONTENT_FILTER");
        return response;
    }
    private AssistantMessage.ToolCall oneTool(ChatResponse response,String name) {
        var calls=response.getResult().getOutput().getToolCalls();
        if(calls==null || calls.isEmpty()) throw new ReportFailure("REPORT_TOOL_NOT_CALLED");
        if(calls.size()!=1 || !name.equals(calls.get(0).name())) {
            log.warn("AI report tool mismatch | expected={} | count={} | matching={}", name, calls.size(),
                calls.stream().filter(call -> name.equals(call.name())).count());
            throw new ReportFailure("REPORT_UNEXPECTED_TOOL");
        }
        return calls.get(0);
    }
    private ToolCallback tool(String name,String description,String schema) {
        return new ToolCallback() {
            public ToolDefinition getToolDefinition() { return ToolDefinition.builder().name(name).description(description).inputSchema(schema).build(); }
            public String call(String arguments) { throw new IllegalStateException("Caller controlled execution only"); }
        };
    }
    private List<Finding> findings(JsonNode node,Set<Long> allowed,Snapshot snapshot,List<Candidate> selected,List<Scenario> scenarios,Budget budget) {
        if(!node.isArray() || node.size()>3) throw new IllegalArgumentException("INVALID_FINDINGS");
        var result=new ArrayList<Finding>(); var used=new HashSet<Long>();
        for(var row:node) {
            long id=row.path("categoryId").asLong(-1);String text=row.path("text").asText("");
            if(!allowed.contains(id) || !used.add(id)) throw new IllegalArgumentException("INVALID_FINDING_ID");
            var candidate=selected.stream().filter(c -> c.categoryId()==id).findFirst().orElseThrow();
            text=checkedText(text,360,ReportNumberEvidence.category(snapshot,candidate,scenarios),
                categoryText(snapshot,candidate,scenarios),budget,List.of(id));
            result.add(new Finding(id,text));
        }
        return List.copyOf(result);
    }
    private Narrative validateAndRepair(Narrative n,Set<Long> allowed,List<Scenario> scenarios,Snapshot snapshot,List<Candidate> selected,List<Finding> findings,Budget budget) {
        if(n==null) throw new IllegalArgumentException("EMPTY_NARRATIVE");
        String summary=checkedText(n.summary(),300,ReportNumberEvidence.report(snapshot,selected,scenarios),
            "등록된 순지출은 "+won(snapshot.baseline().overview().totalAmount())+"입니다. 계산된 시나리오를 비교해 다음 달 예산을 설정하는 방안을 제안합니다.",budget,List.copyOf(allowed));
        if(n.analysis()==null || n.analysis().isEmpty() || n.analysis().size()>3 || n.actions()==null || n.actions().size()>3) throw new IllegalArgumentException("NARRATIVE_SIZE");
        var seen=new HashSet<Long>();
        var analysis=new ArrayList<Finding>();
        for(var f:n.analysis()) {
            if(f==null || !allowed.contains(f.categoryId()) || !seen.add(f.categoryId())) throw new IllegalArgumentException("NARRATIVE_ID");
            var candidate=selected.stream().filter(c -> c.categoryId()==f.categoryId()).findFirst().orElseThrow();
            var specialist=findings.stream().filter(x -> x.categoryId()==f.categoryId()).map(Finding::text).findFirst();
            String narrative=checkedText(f.text(),600,ReportNumberEvidence.category(snapshot,candidate,scenarios),
                specialist.orElseGet(() -> categoryText(snapshot,candidate,scenarios)),budget,List.of(f.categoryId()));
            // Keep the specialist's concrete observation if synthesis loses every shop and item.
            var detail=snapshot.details().stream().filter(d -> d.categoryId()==f.categoryId()).findFirst();
            if(detail.isPresent() && specialist.isPresent() && mentionsPurchase(specialist.get(),detail.get())
                    && !mentionsPurchase(narrative,detail.get())) {
                narrative=specialist.get();
            }
            analysis.add(new Finding(f.categoryId(),narrative));
        }
        var actionIds=new HashSet<String>();
        var actions=new ArrayList<Action>();
        for(var a:n.actions()) {
            if(a==null || !actionIds.add(a.scenarioId()) || scenarios.stream().noneMatch(s -> s.id().equals(a.scenarioId()))) throw new IllegalArgumentException("ACTION_ID");
            var scenario=scenarios.stream().filter(s -> s.id().equals(a.scenarioId())).findFirst().orElseThrow();
            var evidence=ReportNumberEvidence.scenario(snapshot,scenario,selected,scenarios);
            var ids=scenario.categoryId()==null?List.copyOf(allowed):List.of(scenario.categoryId());
            String title=checkedText(a.title(),60,evidence,scenario.name()+" 조정 실천",budget,ids);
            String how=checkedText(a.how(),240,evidence,actionText(scenario,selected,scenarios),budget,ids);
            actions.add(new Action(a.scenarioId(),title,how));
        }
        if(actionIds.contains("COMBINED") && actionIds.size()>1) throw new IllegalArgumentException("OVERLAPPING_ACTIONS");
        if(!scenarios.isEmpty() && n.actions().isEmpty()) throw new IllegalArgumentException("MISSING_ACTION");
        analysis.sort(Comparator.<Finding>comparingLong(f -> scenarios.stream().filter(s -> Objects.equals(s.categoryId(),f.categoryId())).mapToLong(Scenario::saving).max().orElse(0L)).reversed());
        actions.sort(Comparator.<Action>comparingLong(a -> scenarios.stream().filter(s -> s.id().equals(a.scenarioId())).mapToLong(Scenario::saving).findFirst().orElse(0L)).reversed());
        return new Narrative(summary,List.copyOf(analysis),List.copyOf(actions));
    }
    private boolean mentionsPurchase(String text,CategoryDetail detail) {
        var shops=detail.merchants().stream().map(MerchantDetail::name);
        var items=detail.purchases().stream().map(PurchaseDetail::items).filter(Objects::nonNull)
            .flatMap(names -> Arrays.stream(names.split(" / ")));
        return java.util.stream.Stream.concat(shops,items).anyMatch(name -> name!=null && !name.isBlank() && text.contains(name));
    }
    private String won(long value) { return String.format(Locale.KOREA,"%,d원",value); }
    private String alternative(String name) {
        if(name.contains("배달")) return "선택 주문은 직접 준비할 식사로 대체하는 방안을 제안합니다.";
        if(name.contains("카페") || name.contains("음료")) return "음료와 디저트를 함께 주문하는 대신 필요한 메뉴만 선택하는 방안을 제안합니다.";
        if(name.contains("의류") || name.contains("쇼핑") || name.contains("잡화")) return "보유 제품과 겹치는 구매는 미루고 필요한 품목부터 선택하는 방안을 제안합니다.";
        if(name.contains("교통") || name.contains("택시")) return "이동 시간에 여유가 있는 일정부터 대중교통과 비교하는 방안을 제안합니다.";
        if(name.contains("구독")) return "이용하지 않는 서비스의 갱신을 중단할 수 있는지 확인을 권장합니다.";
        return "같은 용도로 이미 보유한 것이 있다면 추가 구매를 미루는 방안을 제안합니다.";
    }
    private String actionText(Scenario scenario,List<Candidate> selected,List<Scenario> allScenarios) {
        var categories=selected.stream().filter(c -> c.capacity()>0 && (scenario.categoryId()==null
            ? allScenarios.stream().anyMatch(s -> Objects.equals(s.categoryId(),c.categoryId()))
            : Objects.equals(c.categoryId(),scenario.categoryId()))).limit(2).toList();
        // Category-specific alternatives remain useful even if the entire AI sentence contains unsupported numbers.
        return categories.stream().map(c -> (scenario.categoryId()==null?"":clip(c.name(),40)+": ")+alternative(c.name())).distinct()
            .collect(java.util.stream.Collectors.joining(" "))+" 필수 소비는 유지합니다.";
    }
    private String categoryText(Snapshot snapshot,Candidate category,List<Scenario> scenarios) {
        if(policy.singleObservedPurchase(snapshot,category.categoryId()))
            return category.name()+"은 선택 월에 한 건 확인된 소비입니다. 필요한 목적의 구매인지 확인하고, 같은 지출이 매달 이어진다고 가정하기보다 다음 달 예산과 추가 구매에 유의하는 방안을 제안합니다.";
        var merchant=snapshot.details().stream().filter(d -> d.categoryId()==category.categoryId()).flatMap(d -> d.merchants().stream()).filter(m -> !m.protectedExpense()).findFirst();
        String evidence=merchant.map(m -> clip(m.name(),40)+"의 누적 "+won(m.amount())+"("+m.count()+"회)를 먼저 확인을 권장합니다. ").orElse("");
        if(snapshot.comparison()!=null && snapshot.comparison().referenceMonth()!=null) {
            var previous=snapshot.comparison().categories().stream().filter(c -> c.categoryId()==category.categoryId()).findFirst();
            if(previous.isPresent()) {
                String history="비교 월 "+won(previous.get().referenceAmount())+"에서 이번 "+won(category.amount())+"로 변화했습니다. ";
                String feedback=previous.get().feedback().stream().anyMatch(f -> f.choice().equals("ESSENTIAL"))?"필수 평가 소비는 유지하고, ":
                    previous.get().feedback().stream().anyMatch(f -> f.choice().equals("SATISFIED"))?"만족 소비는 무리하게 줄이지 말고, ":
                    previous.get().feedback().stream().anyMatch(f -> f.choice().equals("REGRETTED"))?"후회한 선택 지출부터 비교해, ":"";
                String advice=feedback+alternative(category.name());
                String detail=history+evidence+advice;
                return detail.length()<=180?detail:history+advice;
            }
        }
        var scenario=scenarios.stream().filter(s -> Objects.equals(s.categoryId(),category.categoryId())).findFirst();
        if(scenario.isEmpty()) return evidence+"이 항목의 등록 지출은 "+won(category.amount())+"입니다. 필수 소비는 유지합니다.";
        var item=snapshot.details().stream().filter(d -> d.categoryId()==category.categoryId()).flatMap(d -> d.purchases().stream())
            .filter(p -> merchant.isPresent() && Objects.equals(p.merchant(),merchant.get().name()) && p.items()!=null && !p.items().isBlank())
            .map(p -> p.items().split(" / ")[0]).findFirst();
        String detail=item.map(i -> "주요 품목은 "+i+"입니다. ").orElse("");
        String result=evidence+detail+alternative(category.name());
        return result.length()<=180?result:evidence+alternative(category.name());
    }
    private String checkedText(String original,int max,ReportNumberEvidence evidence,String replacement,Budget budget,List<Long> ids) {
        try { text(original,max,evidence);return original; }
        catch(ReportFailure error) {
            if(!error.code.equals("REPORT_UNVERIFIED_NUMBERS")) throw error;
            // Preserve whole verified sentences, never strip numeric tokens out of an unverified claim.
            String kept=evidence.verifiedSentences(original);
            String repaired=kept.isBlank()?replacement:kept;
            text(repaired,max,evidence);
            budget.numericRepairs++;
            budget.trace.add(new Trace(budget.stage,"repair_numeric_text",ids,kept.isBlank()?"실제 거래·카테고리에 맞는 설명으로 보완":"확인되지 않은 숫자의 문장만 제외하고 검증된 문장과 실천 방법 유지"));
            log.info("AI report numeric repair | stage={} | repairs={}",budget.stage,budget.numericRepairs);
            return repaired;
        }
    }
    private void text(String value,int max,ReportNumberEvidence evidence) {
        if(value==null || value.isBlank()) throw new ReportFailure("REPORT_EMPTY_TEXT");
        if(value.length()>max) throw new ReportFailure("REPORT_TEXT_TOO_LONG");
        if(!evidence.verifies(value)) throw new ReportFailure("REPORT_UNVERIFIED_NUMBERS");
    }
    private JsonNode read(String value) { try { return json.readTree(value); } catch(Exception e) { throw new ReportFailure("REPORT_INVALID_TOOL_JSON"); } }
    private String failureCode(RuntimeException error,String stage) {
        if(error instanceof ReportFailure failure) return failure.code;
        if(error instanceof ApiException api) return api.getCode();
        for(Throwable cause=error;cause!=null;cause=cause.getCause()) if(cause instanceof RestClientResponseException http) {
            return switch(http.getStatusCode().value()) {
                case 401,403 -> "REPORT_AI_AUTH_FAILED";
                case 429 -> "REPORT_AI_RATE_LIMIT";
                case 400,404,422 -> "REPORT_AI_REQUEST_REJECTED";
                default -> "REPORT_AI_CONNECTION_FAILED";
            };
        }
        if(error instanceof IllegalArgumentException) return stage.equals("SIMULATION")?"REPORT_INVALID_SCENARIO":"REPORT_VALIDATION_FAILED";
        return "REPORT_AI_REQUEST_FAILED";
    }
    private String failureNotice(String code) {
        return switch(code) {
            case "REPORT_OUTPUT_LIMIT" -> "AI 응답이 해당 단계의 출력 토큰 상한에 도달해 잘렸습니다.";
            case "REPORT_TOOL_NOT_CALLED" -> "AI가 필요한 분석 도구를 호출하지 않고 응답했습니다.";
            case "REPORT_UNEXPECTED_TOOL" -> "AI가 허용된 방식과 다른 도구 호출을 반환했습니다.";
            case "REPORT_UNVERIFIED_NUMBERS" -> "AI 설명에 서버 검증을 거치지 않은 숫자가 포함돼 문장 검증에서 제외했습니다.";
            case "REPORT_TEXT_TOO_LONG" -> "AI 설명이 허용된 문장 길이를 초과했습니다.";
            case "REPORT_EMPTY_RESPONSE","REPORT_EMPTY_TEXT" -> "AI가 필요한 응답 내용을 반환하지 않았습니다.";
            case "REPORT_INVALID_TOOL_JSON","REPORT_INVALID_NARRATIVE" -> "AI 응답의 구조를 정상적으로 처리하지 못했습니다.";
            case "REPORT_INVALID_SCENARIO" -> "AI가 제안한 시뮬레이션 조건이 계산 가능한 범위를 벗어났습니다.";
            case "REPORT_VALIDATION_FAILED" -> "AI가 반환한 분석 대상이나 계획이 제공된 근거와 일치하지 않았습니다.";
            case "REPORT_AI_AUTH_FAILED" -> "GMS 인증에 실패했습니다. 서버의 API 키와 접근 권한 확인이 필요합니다.";
            case "REPORT_AI_RATE_LIMIT" -> "GMS 호출 한도 또는 요청 제한에 도달했습니다.";
            case "REPORT_AI_REQUEST_REJECTED" -> "GMS가 요청을 거절했습니다. 모델·API 경로·도구 호출 지원 여부를 확인해야 합니다.";
            case "AI_NOT_CONFIGURED","AI_DISABLED" -> "서버에서 AI 사용 설정을 확인하지 못했습니다.";
            case "REPORT_CONTENT_FILTER" -> "AI 응답이 제공자의 콘텐츠 필터로 중단됐습니다.";
            default -> "AI 요청을 정상적으로 완료하지 못했습니다. 서버의 실패 단계와 오류 코드를 확인해야 합니다.";
        };
    }
    private String encode(Object value) { try { return json.writeValueAsString(value); } catch(Exception e) { throw new IllegalStateException(e); } }
}
