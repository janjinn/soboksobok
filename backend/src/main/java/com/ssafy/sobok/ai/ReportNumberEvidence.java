package com.ssafy.sobok.ai;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.*;
import java.util.regex.Pattern;
import com.ssafy.sobok.dto.SavingsReportDtos.*;

/** Unit-aware, scoped numeric facts. IDs and token limits are never monetary evidence. */
public final class ReportNumberEvidence {
    private static final Pattern NUMBER=Pattern.compile("(?<![A-Za-z0-9_.])([+\\-−]?\\d[\\d,]*(?:\\.\\d+)?)\\s*(천만|백만|십만|조|억|만|천|백)?\\s*(원|퍼센트|%|회|건|일|년|월)?");
    private static final Pattern FORMATTED=Pattern.compile("[+\\-]?(?:\\d+|\\d{1,3}(?:,\\d{3})+)(?:\\.\\d+)?");
    private final Set<BigDecimal> money=new HashSet<>(),percent=new HashSet<>(),years=new HashSet<>(),months=new HashSet<>(),counts=new HashSet<>();
    private final Set<String> labels=new HashSet<>();
    private ReportNumberEvidence() {}
    public static ReportNumberEvidence report(Snapshot s,List<Candidate> selected,List<Scenario> scenarios) {
        var evidence=root(s);selected.forEach(c -> { evidence.addCategory(s,c);evidence.link(c,scenarios); });scenarios.forEach(evidence::addScenario);return evidence;
    }
    public static ReportNumberEvidence category(Snapshot s,Candidate c,List<Scenario> scenarios) {
        var evidence=root(s);evidence.addCategory(s,c);
        evidence.link(c,scenarios);
        return evidence;
    }
    public static ReportNumberEvidence scenario(Snapshot s,Scenario scenario,List<Candidate> selected,List<Scenario> allScenarios) {
        var evidence=root(s);evidence.addScenario(scenario);
        // A combined alternative may cite its selected categories, but an individual action cannot borrow another category's numbers.
        selected.stream().filter(c -> scenario.categoryId()==null || Objects.equals(scenario.categoryId(),c.categoryId())).forEach(c -> {
            evidence.addCategory(s,c);evidence.link(c,scenario.categoryId()==null?allScenarios:List.of(scenario));
        });
        return evidence;
    }
    private static ReportNumberEvidence root(Snapshot s) {
        var e=new ReportNumberEvidence();var o=s.baseline().overview();var a=s.baseline().analysis();
        e.money(o.totalAmount());e.money(o.targetAmount());e.change(o.remainingBudget());e.ratio(o.spendingRate());
        if(s.comparison()==null) { e.money(a.previousTotalAmount());e.change(a.changeAmount());e.ratio(a.changePercent()); }
        else if(s.comparison().referenceTotal()!=null) { e.money(s.comparison().referenceTotal());e.change(o.totalAmount()-s.comparison().referenceTotal()); }
        var month=YearMonth.parse(s.baseline().yearMonth());
        for(var period:List.of(month,month.plusMonths(1))) { e.years.add(decimal(period.getYear()));e.months.add(decimal(period.getMonthValue())); }
        if(s.comparison()!=null && s.comparison().referenceMonth()!=null) {var previous=YearMonth.parse(s.comparison().referenceMonth());e.years.add(decimal(previous.getYear()));e.months.add(decimal(previous.getMonthValue()));}
        return e;
    }
    private void addCategory(Snapshot s,Candidate c) {
        money(c.amount());change(c.changeAmount());money(c.capacity());money(c.protectedAmount());
        label(c.name());
        s.details().stream().filter(d -> d.categoryId()==c.categoryId()).forEach(this::addDetail);
        if(s.comparison()!=null)s.comparison().categories().stream().filter(x -> x.categoryId()==c.categoryId()).forEach(x -> {
            money(x.referenceAmount());addDetail(x.reference());
            x.feedback().forEach(f -> {label(f.merchantName());money(f.amount());counts.add(decimal(f.count()));});
            for(String choice:List.of("SATISFIED","REGRETTED","ESSENTIAL"))counts.add(decimal(x.feedback().stream().filter(f -> f.choice().equals(choice)).mapToLong(Reflection::count).sum()));
        });
        s.baseline().analysis().categories().stream().flatMap(p -> p.children().stream())
            .filter(x -> Objects.equals(x.categoryId(),c.categoryId())).forEach(x -> { if(s.comparison()==null || s.comparison().mode().equals("PREVIOUS_MONTH")){money(x.previousAmount());ratio(x.changePercent());}ratio(x.sharePercent()); });
    }
    private void addDetail(CategoryDetail d) {
        money(d.observedAmount());counts.add(decimal(d.purchaseCount()));
        d.merchants().forEach(m -> {label(m.name());money(m.amount());counts.add(decimal(m.count()));});
        d.purchases().forEach(p -> {label(p.merchant());money(p.amount());if(p.items()!=null)for(String item:p.items().split(" / "))label(item);});
        if(d.pattern()!=null){counts.add(decimal(d.pattern().activeDays()));d.pattern().times().forEach(t -> {label(t.label());counts.add(decimal(t.count()));money(t.amount());});
            if(d.pattern().dateRegularity()!=null && d.pattern().dateRegularity().intervalDays()!=null)counts.add(decimal(d.pattern().dateRegularity().intervalDays()));}
    }
    private void addScenario(Scenario s) {
        money(s.saving());money(s.afterAmount());change(s.remainingBudget());
        if(s.categoryId()!=null) ratio(BigDecimal.valueOf(s.reductionPercent()));
    }
    private void link(Candidate c,List<Scenario> scenarios) {
        scenarios.stream().filter(x -> Objects.equals(x.categoryId(),c.categoryId())).forEach(x -> {
            addScenario(x);money(c.amount()-x.saving());
        });
    }
    private void money(Long value) { if(value!=null)money.add(decimal(value)); }
    private void change(Long value) { if(value!=null) { money(value);money.add(decimal(value).abs()); } }
    private void ratio(BigDecimal value) { if(value!=null){percent.add(value.stripTrailingZeros());percent.add(value.abs().stripTrailingZeros());} }
    private static BigDecimal decimal(long value) { return BigDecimal.valueOf(value).stripTrailingZeros(); }
    private void label(String value) {
        if(value!=null && !value.isBlank() && value.matches("(?s).*[\\p{L}].*")
            && !value.strip().matches("[+\\-−]?[0-9,.\\s]+(?:만원|천원|억원|원|%|퍼센트|회|건|년|월).*")) {
            labels.add(value);if(value.length()>40)labels.add(value.substring(0,40));
        }
    }
    public boolean verifies(String text) {
        if(text==null)return false;
        // Known names such as '11번가' and 'A6 노트' are labels, not invented financial values.
        for(String label:labels.stream().sorted(Comparator.comparingInt(String::length).reversed()).toList()) text=text.replace(label," ".repeat(label.length()));
        var matcher=NUMBER.matcher(text);var leftover=new StringBuilder(text);
        while(matcher.find()) {
            String raw=matcher.group(1).replace('−','-');
            if(!FORMATTED.matcher(raw).matches())return false;
            var value=new BigDecimal(raw.replace(",", ""));String multiplier=matcher.group(2),unit=matcher.group(3);
            if(unit==null)return false; // Do not accidentally approve counts, IDs, unlabelled prices or foreign currencies.
            if(multiplier!=null) {
                if(!unit.equals("원"))return false;
                value=value.multiply(switch(multiplier){case "조" -> new BigDecimal("1000000000000");case "억" -> new BigDecimal("100000000");case "천만" -> new BigDecimal("10000000");case "백만" -> new BigDecimal("1000000");case "십만" -> new BigDecimal("100000");case "만" -> new BigDecimal("10000");case "천" -> new BigDecimal("1000");default -> new BigDecimal("100");});
            }
            value=value.stripTrailingZeros();
            var allowed=switch(unit){case "원" -> money;case "%","퍼센트" -> percent;case "회","건","일" -> counts;case "년" -> years;default -> months;};
            if(!allowed.contains(value))return false;
            for(int i=matcher.start();i<matcher.end();i++)leftover.setCharAt(i,' ');
        }
        return !Pattern.compile("[0-9]").matcher(leftover).find();
    }
    /** Keep independent verified sentences; never remove just a number and change the claim's meaning. */
    public String verifiedSentences(String text) {
        if(text==null)return "";
        return Arrays.stream(text.split("(?<=[.!?。;；])\\s+|[\\r\\n]+"))
            .map(String::strip).filter(s -> !s.isBlank() && verifies(s))
            .collect(java.util.stream.Collectors.joining(" "));
    }
}
