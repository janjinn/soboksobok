package com.ssafy.sobok.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;
import com.fasterxml.jackson.databind.*;
import com.ssafy.sobok.ai.SavingsReportAgents;
import com.ssafy.sobok.dto.SavingsReportDtos.*;
import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.mapper.*;

@Service
public class SavingsReportOrchestrator {
    private final MonthlyReportService reports;
    private final SavingsReportMapper store;
    private final CategoryMapper owners;
    private final SavingsReportPolicy policy;
    private final SavingsReportAgents agents;
    private final ObjectMapper json;
    private final Executor executor;
    public SavingsReportOrchestrator(MonthlyReportService reports,SavingsReportMapper store,CategoryMapper owners,
        SavingsReportPolicy policy,SavingsReportAgents agents,ObjectMapper json,@Qualifier("savingsReportExecutor") Executor executor) {
        this.reports=reports;this.store=store;this.owners=owners;this.policy=policy;this.agents=agents;this.json=json;this.executor=executor;
    }
    private static LocalDateTime now() { return LocalDateTime.now(ZoneId.of("Asia/Seoul")); }
    public YearMonth month(String value) {
        try {
            if(value==null || !value.matches("[1-9][0-9]{3}-(0[1-9]|1[0-2])") || value.compareTo("9999-01")>=0) throw new IllegalArgumentException();
            return YearMonth.parse(value);
        } catch(Exception e) { throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REPORT_MONTH","올바른 조회 연월을 선택해주세요."); }
    }
    @Transactional
    public View generate(Long userId,String selected) {
        var month=month(selected);
        if(owners.lockOwner(userId)==null) throw new ApiException(HttpStatus.UNAUTHORIZED,"USER_NOT_FOUND","다시 로그인해주세요.");
        var active=store.active(userId);
        if(active!=null) {
            var existing=view(userId,active,true);
            if(existing.status().equals("RUNNING")) {
                if(existing.month().equals(selected)) return existing;
                throw new ApiException(HttpStatus.CONFLICT,"REPORT_ALREADY_RUNNING","다른 달의 리포트를 생성 중입니다. 완료 후 다시 시도해주세요.");
            }
        }
        var answered=store.answers(userId,selected).stream().map(SavedAnswer::expenseId).collect(Collectors.toSet());
        var prepared=prepare(userId,month,answered,true);
        var snapshot=prepared.snapshot();var baseline=snapshot.baseline();var candidates=snapshot.candidates();
        String fingerprint=fingerprint(snapshot,prepared.trades());
        var cached=store.cached(userId,selected,fingerprint);
        if(cached!=null) return view(userId,cached,true);
        String id=UUID.randomUUID().toString();
        boolean usable=baseline.analysis().hasCurrentData() && baseline.overview().totalAmount()>0 && !candidates.isEmpty()
            && month.compareTo(YearMonth.now(ZoneId.of("Asia/Seoul")))<=0;
        var fallback=policy.fallback(snapshot,usable?"AI 리포트 생성이 완료되지 않아 규칙 기반 검토안을 제공합니다.":"분석할 변동지출이 없거나 예정 월이어서 AI 호출 없이 기본 리포트를 제공합니다.");
        var job=new Job(id,userId,selected,fingerprint,usable?"RUNNING":"FALLBACK",encode(snapshot),encode(fallback),encode(snapshot.quiz()),null,now());
        store.insert(job);
        if(usable) {
            Runnable launch=() -> {
                try { executor.execute(() -> run(userId,id,snapshot)); }
                catch(RuntimeException rejected) { store.finish(userId,id,"FALLBACK",encode(fallback),"REPORT_QUEUE_FULL"); }
            };
            if(TransactionSynchronizationManager.isSynchronizationActive()) TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() { @Override public void afterCommit() { launch.run(); } });
            else launch.run();
        }
        return view(userId,job,false);
    }
    private void run(Long userId,String id,Snapshot snapshot) {
        var outcome=agents.generate(snapshot);
        // CAS prevents a late model result from replacing a timed-out fallback or deleted account.
        store.finish(userId,id,outcome.fallback()?"FALLBACK":"READY",encode(outcome.result()),outcome.errorCode());
    }
    @Transactional(readOnly=true)
    public Availability latest(Long userId,String selected) {
        var month=month(selected);
        var job=store.latest(userId,selected);
        if(job==null) return null;
        var prepared=prepare(userId,month,Set.of(),false);
        // Only metadata is returned until the user explicitly requests the saved report.
        return new Availability(job.id(),selected,job.status(),!job.inputHash().equals(fingerprint(prepared.snapshot(),prepared.trades())),job.createdAt());
    }
    private record Prepared(Snapshot snapshot,List<TradeLine> trades) {}
    private Prepared prepare(Long userId,YearMonth month,Set<Long> answered,boolean includeQuiz) {
        var baseline=reports.report(userId,month);
        var trades=store.trades(userId,month.atDay(1).atStartOfDay(),month.plusMonths(1).atDay(1).atStartOfDay());
        // Never compare with future records or borrow another user's history.
        String referenceMonth=store.latestPriorMonth(userId,month.atDay(1).atStartOfDay());
        var reference=referenceMonth==null?null:reports.report(userId,YearMonth.parse(referenceMonth));
        var earlier=referenceMonth==null?List.<TradeLine>of():store.trades(userId,YearMonth.parse(referenceMonth).atDay(1).atStartOfDay(),YearMonth.parse(referenceMonth).plusMonths(1).atDay(1).atStartOfDay());
        String since=month.minusMonths(3).toString();
        if(referenceMonth!=null && referenceMonth.compareTo(since)<0)since=referenceMonth;
        // Answers to this month's quiz still affect only subsequent months.
        var feedback=store.reflections(userId,month.toString(),since);
        var candidates=policy.comparedCandidates(policy.candidates(baseline,trades,feedback),reference);
        var comparison=policy.comparison(baseline,reference,earlier,candidates,feedback);
        var snapshot=new Snapshot(baseline,candidates,includeQuiz?policy.questions(trades,answered):List.of(),feedback,SavingsReportPolicy.VERSION,policy.details(trades,candidates,feedback),comparison,previousReport(userId,month.toString()));
        return new Prepared(snapshot,trades);
    }
    private PreviousReport previousReport(Long userId,String month) {
        var previous=store.previousCompleted(userId,month);
        if(previous==null)return null;
        var result=decode(previous.resultJson(),Result.class);
        var analysis=result.analysis()==null?List.<Finding>of():result.analysis().stream().limit(3)
            .map(f -> new Finding(f.categoryId(),referenceText(f.text(),180))).toList();
        var scenarios=result.simulations()==null?List.<Scenario>of():result.simulations();
        var advice=result.actions()==null?List.<PriorAdvice>of():result.actions().stream().limit(3)
            .filter(a -> scenarios.stream().anyMatch(s -> s.id().equals(a.scenarioId())))
            .map(a -> new PriorAdvice(scenarios.stream().filter(s -> s.id().equals(a.scenarioId())).findFirst().orElseThrow().categoryId(),referenceText(a.title(),40),referenceText(a.how(),140))).toList();
        return new PreviousReport(previous.reportMonth(),previous.status(),analysis,advice);
    }
    private String referenceText(String value,int limit) {
        if(value==null)return "";
        String text=value.strip().replaceAll("\\s+"," ");
        return text.substring(0,Math.min(limit,text.length()));
    }
    public View get(Long userId,String id) { return view(userId,require(userId,id),false); }
    private Job require(Long userId,String id) {
        var job=store.find(userId,id);
        if(job==null) throw new ApiException(HttpStatus.NOT_FOUND,"REPORT_NOT_FOUND","리포트를 찾을 수 없습니다.");
        return job;
    }
    @Transactional
    public View answer(Long userId,String id,String questionId,String choice) {
        if(!Set.of("SATISFIED","REGRETTED","ESSENTIAL").contains(choice)) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REFLECTION","선택한 소비 평가를 확인해주세요.");
        if(owners.lockOwner(userId)==null) throw new ApiException(HttpStatus.UNAUTHORIZED,"USER_NOT_FOUND","다시 로그인해주세요.");
        var job=require(userId,id);var s=decode(job.snapshotJson(),Snapshot.class);
        var question=s.quiz().stream().filter(q -> q.id().equals(questionId)).findFirst()
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,"QUESTION_NOT_FOUND","이 리포트의 회고 질문이 아닙니다."));
        for(long expenseId:question.expenseIds()) {
            if(store.answer(userId,expenseId,job.reportMonth(),YearMonth.parse(job.reportMonth()).plusMonths(1).toString(),choice)==0
                && store.answers(userId,job.reportMonth()).stream().noneMatch(a -> a.expenseId()==expenseId && a.choice().equals(choice)))
                throw new ApiException(HttpStatus.CONFLICT,"REFLECTION_EXPENSE_CHANGED","거래가 삭제되거나 변경됐습니다. 리포트를 다시 조회해주세요.");
        }
        return view(userId,job,false);
    }
    private View view(Long userId,Job original,boolean cached) {
        var job=original;
        if(job.status().equals("RUNNING") && job.createdAt().isBefore(now().minusMinutes(3))) {
            store.finish(userId,job.id(),"FALLBACK",job.resultJson(),"REPORT_TIMEOUT");
            job=require(userId,job.id());
        }
        var snapshot=decode(job.snapshotJson(),Snapshot.class);
        var answerMap=store.answers(userId,job.reportMonth()).stream().collect(Collectors.toMap(SavedAnswer::expenseId,SavedAnswer::choice));
        var questions=snapshot.quiz().stream().map(q -> {
            String firstChoice=answerMap.get(q.expenseIds().get(0));
            String choice=firstChoice!=null && q.expenseIds().stream().allMatch(id -> firstChoice.equals(answerMap.get(id)))?firstChoice:null;
            return new Question(q.id(),q.merchant(),q.amount(),q.count(),q.reason(),q.expenseIds(),choice);
        }).toList();
        int required=Math.min(3,questions.size());
        int answered=(int)questions.stream().filter(q -> q.choice()!=null).count();
        return new View(job.id(),job.reportMonth(),job.status(),cached,snapshot.baseline(),
            job.status().equals("RUNNING")?null:decode(job.resultJson(),Result.class),questions,required,answered,
            YearMonth.parse(job.reportMonth()).plusMonths(1).toString(),job.createdAt(),job.errorCode(),snapshot.details(),snapshot.comparison(),snapshot.previousReport());
    }
    private String fingerprint(Snapshot snapshot,List<TradeLine> trades) {
        try {
            var baseline=json.valueToTree(snapshot.baseline());((com.fasterxml.jackson.databind.node.ObjectNode)baseline).remove("generatedAt");
            String material=encode(Arrays.asList(baseline,snapshot.candidates(),snapshot.reflections(),trades,snapshot.comparison(),snapshot.previousReport(),agents.configurationVersion()));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(material.getBytes(StandardCharsets.UTF_8)));
        } catch(Exception e) { throw new IllegalStateException(e); }
    }
    private String encode(Object value) { try { return json.writeValueAsString(value); } catch(Exception e) { throw new IllegalStateException(e); } }
    private <T> T decode(String value,Class<T> type) { try { return json.readValue(value,type); } catch(Exception e) { throw new IllegalStateException("Stored report format invalid",e); } }
}
