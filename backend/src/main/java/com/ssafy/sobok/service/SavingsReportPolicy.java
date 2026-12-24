package com.ssafy.sobok.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import com.ssafy.sobok.dto.MonthlyReportDtos.MonthlyReport;
import com.ssafy.sobok.dto.SavingsReportDtos.*;

@Component
public class SavingsReportPolicy {
    public static final String VERSION = "agents-v17-discount-exclusion";
    public List<Candidate> candidates(MonthlyReport report, List<TradeLine> trades, List<Reflection> feedback) {
        var capacity = new HashMap<Long,Long>();
        report.savings().recommendations().stream().filter(r -> "VARIABLE".equals(r.spendingType())).forEach(r -> capacity.merge(r.categoryId(), r.capacity(), Math::addExact));
        return report.analysis().categories().stream().flatMap(p -> p.children().stream())
            .filter(c -> !"할인".equals(c.categoryName()) && c.categoryId() != null && c.currentActivity() && c.variableAmount() > 0)
            .map(c -> {
                var signals = feedback.stream().filter(f -> f.categoryId() == c.categoryId()).toList();
                var protectedMerchants = signals.stream().filter(f -> f.choice().equals("ESSENTIAL"))
                    .map(f -> normalize(f.merchantName())).collect(Collectors.toSet());
                long protectedAmount = Math.min(c.variableAmount(), trades.stream()
                    .filter(t -> Objects.equals(t.categoryId(), c.categoryId()) && protectedMerchants.contains(normalize(t.merchantName())))
                    .mapToLong(t -> Math.max(0,t.categoryAmount())).sum());
                return new Candidate(c.categoryId(), c.categoryName(), c.variableAmount(), null,
                    Math.max(0,Math.min(capacity.getOrDefault(c.categoryId(),0L),BigDecimal.valueOf(c.variableAmount()-protectedAmount).multiply(new BigDecimal("0.30")).setScale(0,RoundingMode.DOWN).longValueExact())), protectedAmount,
                    count(signals,"SATISFIED"),count(signals,"REGRETTED"),count(signals,"ESSENTIAL"));
            }).sorted(Comparator.comparingLong(Candidate::capacity).reversed().thenComparing(Comparator.comparingLong(Candidate::amount).reversed()).thenComparingLong(Candidate::categoryId))
            .limit(6).toList();
    }
    private int count(List<Reflection> rows,String choice) {
        return (int)Math.min(999,rows.stream().filter(r -> r.choice().equals(choice)).mapToLong(Reflection::count).sum());
    }
    private static String normalize(String text) { return text == null ? "" : text.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " "); }
    public List<CategoryDetail> details(List<TradeLine> lines,List<Candidate> candidates,List<Reflection> feedback) {
        var result=new ArrayList<CategoryDetail>();
        for(var candidate:candidates) {
            var rows=lines.stream().filter(t -> Objects.equals(t.categoryId(),candidate.categoryId()) && t.netAmount()>0 && t.categoryAmount()>0)
                .collect(Collectors.toMap(TradeLine::expenseId,t -> t,(a,b)->a,LinkedHashMap::new)).values().stream().toList();
            var protectedNames=feedback.stream().filter(f -> f.categoryId()==candidate.categoryId() && f.choice().equals("ESSENTIAL"))
                .map(f -> normalize(f.merchantName())).collect(Collectors.toSet());
            var merchants=rows.stream().collect(Collectors.groupingBy(t -> normalize(t.merchantName()))).entrySet().stream()
                .map(entry -> new MerchantDetail(entry.getValue().get(0).merchantName(),entry.getValue().stream().mapToLong(TradeLine::categoryAmount).sum(),
                    entry.getValue().size(),protectedNames.contains(entry.getKey())))
                .sorted(Comparator.comparingLong(MerchantDetail::amount).reversed().thenComparing(m -> Objects.toString(m.name(),""))).toList();
            merchants=representativeMerchants(merchants);
            var purchases=rows.stream().sorted(Comparator.comparingLong(TradeLine::categoryAmount).reversed().thenComparingLong(TradeLine::expenseId)).limit(3)
                .map(t -> new PurchaseDetail(t.merchantName(),t.spentAt().toLocalDate().toString(),t.categoryAmount(),t.itemNames(),timeLabel(t.spentAt().getHour()))).toList();
            var times=rows.stream().collect(Collectors.groupingBy(t -> timeLabel(t.spentAt().getHour()))).entrySet().stream()
                .map(e -> new TimePattern(e.getKey(),e.getValue().size(),e.getValue().stream().mapToLong(TradeLine::categoryAmount).sum()))
                .sorted(Comparator.comparingInt(TimePattern::count).reversed().thenComparing(TimePattern::label)).toList();
            var dates=rows.stream().map(t -> t.spentAt().toLocalDate()).distinct().sorted().toList();
            var pattern=new PaymentPattern(dates.size(),times,dateRegularity(dates));
            result.add(new CategoryDetail(candidate.categoryId(),rows.size(),rows.stream().mapToLong(TradeLine::categoryAmount).sum(),merchants,purchases,pattern));
        }
        return List.copyOf(result);
    }
    /** Only observed spacing between distinct dates; never a claim about habit or recurring billing. */
    private DateRegularity dateRegularity(List<java.time.LocalDate> dates) {
        if(dates.size()<3)return new DateRegularity("INSUFFICIENT_DATES",null);
        int gap=(int)java.time.temporal.ChronoUnit.DAYS.between(dates.get(0),dates.get(1));
        for(int i=2;i<dates.size();i++)
            if(java.time.temporal.ChronoUnit.DAYS.between(dates.get(i-1),dates.get(i))!=gap)
                return new DateRegularity("VARYING_DATE_INTERVALS",null);
        return new DateRegularity("EQUAL_DATE_INTERVALS",gap);
    }
    /** Keep the two largest merchants and one frequency leader within the existing three-row budget. */
    private List<MerchantDetail> representativeMerchants(List<MerchantDetail> byAmount) {
        if(byAmount.size()<=3)return byAmount;
        var selected=new LinkedHashSet<MerchantDetail>(byAmount.subList(0,2));
        byAmount.stream().filter(m -> !selected.contains(m))
            .sorted(Comparator.comparingInt(MerchantDetail::count).reversed()
                .thenComparing(Comparator.comparingLong(MerchantDetail::amount).reversed())
                .thenComparing(m -> Objects.toString(m.name(),"")))
            .findFirst().ifPresent(selected::add);
        return List.copyOf(selected);
    }
    private String timeLabel(int hour) {
        if(hour<6)return "새벽";
        if(hour<11)return "오전";
        if(hour<15)return "점심";
        if(hour<18)return "오후";
        if(hour<22)return "저녁";
        return "늦은 밤";
    }
    private Map<Long,Long> categoryAmounts(MonthlyReport report) {
        if(report==null)return Map.of();
        return report.analysis().categories().stream().flatMap(p -> p.children().stream()).filter(c -> c.categoryId()!=null)
            .collect(Collectors.toMap(c -> c.categoryId(),c -> c.variableAmount(),Math::addExact));
    }
    public List<Candidate> comparedCandidates(List<Candidate> candidates,MonthlyReport reference) {
        var amounts=categoryAmounts(reference);
        return candidates.stream().map(c -> new Candidate(c.categoryId(),c.name(),c.amount(),reference==null?null:c.amount()-amounts.getOrDefault(c.categoryId(),0L),
            c.capacity(),c.protectedAmount(),c.satisfied(),c.regretted(),c.essential())).toList();
    }
    public ComparisonContext comparison(MonthlyReport current,MonthlyReport reference,List<TradeLine> earlier,
            List<Candidate> candidates,List<Reflection> feedback) {
        String month=current.yearMonth(),referenceMonth=reference==null?null:reference.yearMonth();
        boolean partial=current.savings().periodState().equals("IN_PROGRESS");
        String mode=reference==null?"BASELINE":java.time.YearMonth.parse(month).minusMonths(1).toString().equals(referenceMonth)?"PREVIOUS_MONTH":"LATEST_AVAILABLE";
        String notice=reference==null
            ? (current.analysis().hasCurrentData()?"비교할 이전 소비 기록이 없어 이번 리포트가 앞으로의 소비 변화를 비교하는 첫 기준 리포트가 됩니다.":"비교할 이전 기록이 없습니다. 지출을 등록하면 첫 기준 리포트를 만들 수 있습니다.")
            : mode.equals("PREVIOUS_MONTH")?referenceMonth+" 전월 소비 기록과 비교합니다.":"전월 소비 기록이 없어 선택 월보다 앞선 가장 최근 기록 월인 "+referenceMonth+"과 비교합니다. 전월 대비 수치는 아닙니다.";
        if(partial)notice+=" 이번 달은 현재까지의 기록으로, 종료된 달의 전체 금액·횟수와 단순 비교해 증가나 감소를 단정하지 않습니다.";
        if(reference==null)return new ComparisonContext(mode,null,null,partial,notice,List.of());
        var amounts=categoryAmounts(reference);
        var previous=details(earlier,candidates,feedback);
        var comparisons=candidates.stream().map(c -> new CategoryComparison(c.categoryId(),amounts.getOrDefault(c.categoryId(),0L),
            previous.stream().filter(d -> d.categoryId()==c.categoryId()).findFirst().orElseThrow(),
            feedback.stream().filter(f -> f.categoryId()==c.categoryId() && Objects.equals(f.sourceMonth(),referenceMonth)).toList())).toList();
        return new ComparisonContext(mode,referenceMonth,reference.overview().totalAmount(),partial,notice,comparisons);
    }
    public List<Question> questions(List<TradeLine> lines, Set<Long> answered) {
        var unique = new LinkedHashMap<Long,TradeLine>();
        lines.forEach(t -> { if (!answered.contains(t.expenseId()) && t.netAmount()>0) unique.putIfAbsent(t.expenseId(),t); });
        var purchases = unique.values().stream().sorted(Comparator.comparingLong(TradeLine::netAmount).reversed().thenComparingLong(TradeLine::expenseId)).toList();
        var used = new HashSet<Long>();
        var result = new ArrayList<Question>();
        if (!purchases.isEmpty()) addQuestion(result,used,List.of(purchases.get(0)),"고액 소비");
        var groups = purchases.stream().filter(t -> !normalize(t.merchantName()).isEmpty())
            .collect(Collectors.groupingBy(t -> normalize(t.merchantName())));
        groups.values().stream().map(g -> g.stream().filter(t -> !used.contains(t.expenseId())).toList())
            .filter(g -> g.size()>=2).sorted(Comparator.<List<TradeLine>>comparingLong(g -> g.stream().mapToLong(TradeLine::netAmount).sum()).reversed())
            .limit(1).forEach(g -> addQuestion(result,used,g,"반복 소비"));
        // First diversify merchants, then fill remaining questions. Each purchase appears once.
        var seen = result.stream().map(q -> normalize(q.merchant())).collect(Collectors.toSet());
        for (var t : purchases) if(result.size()<8 && !used.contains(t.expenseId()) && seen.add(normalize(t.merchantName()))) addQuestion(result,used,List.of(t),"주요 소비");
        for (var t : purchases) if(result.size()<8 && !used.contains(t.expenseId())) addQuestion(result,used,List.of(t),"소비 돌아보기");
        return List.copyOf(result);
    }
    private void addQuestion(List<Question> result,Set<Long> used,List<TradeLine> rows,String reason) {
        var ids=rows.stream().map(TradeLine::expenseId).sorted().toList(); used.addAll(ids);
        result.add(new Question("Q"+ids.get(0),rows.get(0).merchantName(),rows.stream().mapToLong(TradeLine::netAmount).sum(),
            rows.size(),reason,ids,null));
    }
    public List<Scenario> simulate(Snapshot snapshot,List<Allocation> requests) {
        if(requests==null || requests.isEmpty() || requests.size()>2) throw new IllegalArgumentException("scenario count");
        record Plan(Candidate category,int percent,long saving,String id) {}
        var plans=new ArrayList<Plan>();var used=new HashSet<Long>();
        for(var request:requests) {
            if(!used.add(request.categoryId()) || request.amount()<1 || request.amount()>30) throw new IllegalArgumentException("scenario range");
            var c=snapshot.candidates().stream().filter(x -> x.categoryId()==request.categoryId()).findFirst().orElseThrow(() -> new IllegalArgumentException("unknown category"));
            long base=Math.max(0,c.amount()-c.protectedAmount());
            long saving=Math.min(c.capacity(),BigDecimal.valueOf(base).multiply(BigDecimal.valueOf(request.amount())).divide(BigDecimal.valueOf(100),0,RoundingMode.DOWN).longValueExact());
            if(saving<=0) throw new IllegalArgumentException("no safe capacity");
            plans.add(new Plan(c,(int)request.amount(),saving,"S"+(plans.size()+1)));
        }
        plans.sort(Comparator.comparingLong(Plan::saving).reversed().thenComparingLong(p -> p.category().categoryId()));
        var result=new ArrayList<Scenario>();long remaining=Math.max(0,snapshot.baseline().overview().totalAmount());
        for(var plan:plans) {
            if(remaining==0)break;
            long saving=Math.min(remaining,plan.saving());
            remaining-=saving;
            result.add(scenario(snapshot,plan.id(),plan.category().categoryId(),plan.category().name(),plan.percent(),saving));
        }
        if(result.size()==2) result.add(scenario(snapshot,"COMBINED",null,"두 시나리오 함께 적용",0,Math.addExact(result.get(0).saving(),result.get(1).saving())));
        return List.copyOf(result);
    }
    private Scenario scenario(Snapshot s,String id,Long categoryId,String name,int percent,long saving) {
        long after=s.baseline().overview().totalAmount()-saving;
        Long target=s.baseline().overview().targetAmount();
        return new Scenario(id,categoryId,name,percent,saving,after,target==null?null:target-after,
            "같은 소비 규모가 이어진다는 가정의 비교값입니다. 이미 결제된 금액은 바뀌지 않습니다. 기존 규칙의 조정 범위와 이전 필수 평가를 반영했습니다.");
    }
    public boolean singleObservedPurchase(Snapshot snapshot,long categoryId) {
        return snapshot.details().stream().anyMatch(d -> d.categoryId()==categoryId && d.purchaseCount()==1);
    }
    public Result fallback(Snapshot s,String notice) {
        var requests=s.baseline().overview().totalAmount()<=0?List.<Allocation>of():s.candidates().stream().filter(c -> c.capacity()>0 && c.amount()-c.protectedAmount()>=10 && !singleObservedPurchase(s,c.categoryId())).limit(2).map(c -> new Allocation(c.categoryId(),10)).toList();
        var scenarios=requests.isEmpty()?List.<Scenario>of():simulate(s,requests);
        var findings=s.candidates().stream().limit(3).map(c -> new Finding(c.categoryId(),singleObservedPurchase(s,c.categoryId())
            ? c.name()+"은 선택 월에 한 건 확인된 소비입니다. 필요 목적을 확인하고 다음 달 예산과 추가 구매에 유의하는 방안을 제안합니다."
            : c.name()+"의 지출과 필요 여부를 원본 내역에서 확인이 필요합니다.")).toList();
        var actions=scenarios.stream().filter(x -> x.categoryId()!=null).map(x -> new Action(x.id(),x.name()+" 예산 점검","필수 소비는 유지하고 선택 가능한 지출부터 다음 달 예산을 설정하는 방안을 제안합니다.")).toList();
        return new Result("등록된 소비와 목표를 바탕으로 계산한 절약 검토안입니다.",findings,scenarios,actions,List.of(),null,0,0,0,notice);
    }
}
