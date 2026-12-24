package com.ssafy.sobok.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;
import com.ssafy.sobok.domain.MonthlyGoal;
import com.ssafy.sobok.dto.CategoryDtos.CategoryRow;
import com.ssafy.sobok.dto.ConsumptionAnalysisDtos.CategoryPattern;
import com.ssafy.sobok.dto.ConsumptionAnalysisDtos.MonthlyPattern;
import com.ssafy.sobok.dto.SavingsGuideDtos.*;

@Component
public class SavingsGuideCalculator {
    // 실제 절약 가능액을 보장하지 않는 초기 서비스 규칙. 의료·주거·필수 소비는 등록하지 않는다.
    private static final List<Rule> RULES = List.of(
        new Rule("식비", "배달", 20, 0, "배달 횟수나 추가 배달비를 점검하고 가능한 식사를 직접 준비해보세요."),
        new Rule("식비", "카페·음료", 20, 0, "카페 이용 횟수를 정하고 일부 음료를 직접 준비해보세요."),
        new Rule("식비", "외식", 10, 0, "필요한 식사는 유지하고 선택적인 외식 횟수나 메뉴 예산을 점검해보세요."),
        new Rule("쇼핑", "의류", 20, 0, "필수 구매를 제외하고 선택적인 의류 구매를 미루거나 월 예산을 정해보세요."),
        new Rule("쇼핑", "뷰티", 10, 0, "필요한 제품은 유지하고 중복 구매와 재고를 먼저 확인해보세요."),
        new Rule("쇼핑", "기타 쇼핑", 20, 0, "구매 목록을 만들고 급하지 않은 소비는 결제 전 다시 검토해보세요."),
        new Rule("교통", "택시", 10, 0, "안전과 이동 필요를 우선하고 대체 가능한 이동만 대중교통으로 바꿔보세요."),
        new Rule("여가", "문화생활", 10, 0, "필요한 여가는 유지하고 할인이나 무료 프로그램을 확인해보세요."),
        new Rule("여가", "여행", 10, 0, "필수 이동을 제외하고 선택 일정과 부대비용을 점검해보세요."),
        new Rule("여가", "취미", 10, 0, "기존 도구를 활용하고 선택적인 추가 구매에 예산을 정해보세요."),
        new Rule("통신·구독", "OTT 구독", 20, 10, "사용 빈도와 해지 조건을 확인하고 필요 없는 구독만 조정해보세요."),
        new Rule("통신·구독", "음악 구독", 20, 10, "중복 이용 여부를 확인하고 사용하지 않는 요금제만 검토해보세요."),
        new Rule("통신·구독", "소프트웨어 구독", 20, 10, "업무·학습에 필요한 구독은 유지하고 미사용 서비스만 점검해보세요.")
    );

    private record Candidate(CategoryPattern category, String parentName, String type,
                             long spending, int percent, long capacity, BigDecimal score, String advice) {}

    public Guide calculate(MonthlyPattern analysis, MonthlyGoal goal, List<CategoryRow> catalog, YearMonth currentMonth) {
        var month = YearMonth.parse(analysis.yearMonth());
        Long target = goal == null ? null : goal.getTargetAmount();
        Long required = target == null ? null : analysis.totalAmount() <= target ? 0L : analysis.totalAmount() - target;
        Map<Long, CategoryRow> metadata = catalog.stream().collect(Collectors.toMap(CategoryRow::categoryId, Function.identity()));
        List<Candidate> candidates = new ArrayList<>();
        List<Excluded> excluded = new ArrayList<>();
        BigDecimal positiveTotal = analysis.categories().stream().flatMap(parent -> parent.children().stream())
                .map(child -> BigDecimal.valueOf(Math.max(0, child.amount())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        for (var parent : analysis.categories()) {
            for (var child : parent.children()) {
                if (!child.currentActivity()) continue;
                var category = child.categoryId() == null ? null : metadata.get(child.categoryId());
                var parentCategory = parent.categoryId() == null ? null : metadata.get(parent.categoryId());
                Rule rule = category != null && parentCategory != null
                        && Boolean.FALSE.equals(category.custom()) && Boolean.FALSE.equals(parentCategory.custom())
                        ? RULES.stream().filter(row -> row.parentName().equals(parent.categoryName())
                                && row.categoryName().equals(child.categoryName())).findFirst().orElse(null)
                        : null;
                String exclusion = "할인".equals(parent.categoryName()) || "할인".equals(child.categoryName())
                        ? "이미 결제 금액에서 차감된 할인은 추가 절약 대상으로 보지 않습니다."
                        : child.amount() <= 0 ? "환불·취소 차감 후 금액이 0원 이하입니다."
                        : category == null ? "카테고리를 확인한 뒤 직접 검토해주세요."
                        : Boolean.TRUE.equals(category.custom()) || parentCategory == null || Boolean.TRUE.equals(parentCategory.custom())
                        ? "사용자 정의 항목은 필수 소비 여부를 알 수 없어 자동 추천에서 제외합니다."
                        : rule == null ? "필수 소비이거나 자동 조정 기준이 없는 항목입니다."
                        : null;
                if (exclusion != null) {
                    excluded.add(new Excluded(child.categoryId(), parent.categoryName(), child.categoryName(), child.amount(), exclusion));
                    continue;
                }

                // 혼합 태그의 일부가 음수여도 순지출보다 큰 절약액을 추천하지 않는다.
                long available = child.amount();
                long variableBase = Math.min(available, Math.max(0, child.variableAmount()));
                long variableCap = capacity(variableBase, rule.variablePercent());
                long fixedBase = Math.min(available - variableCap, Math.max(0, child.fixedAmount()));
                long fixedCap = capacity(fixedBase, rule.fixedPercent());
                BigDecimal score = score(child, positiveTotal);
                if (variableCap > 0) candidates.add(new Candidate(child, parent.categoryName(), "VARIABLE",
                        variableBase, rule.variablePercent(), variableCap, score, rule.advice()));
                if (fixedCap > 0) candidates.add(new Candidate(child, parent.categoryName(), "FIXED",
                        fixedBase, rule.fixedPercent(), fixedCap, score, rule.advice()));
                if (variableCap == 0 && fixedCap == 0) {
                    excluded.add(new Excluded(child.categoryId(), parent.categoryName(), child.categoryName(), child.amount(),
                            "저장된 지출 유형에 적용할 자동 조정 범위가 없거나 원 단위 조정액이 없습니다."));
                }
            }
        }

        candidates.sort(Comparator.comparingInt((Candidate row) -> "VARIABLE".equals(row.type()) ? 0 : 1)
                .thenComparing(Candidate::score, Comparator.reverseOrder())
                .thenComparing(Comparator.comparingLong(Candidate::spending).reversed())
                .thenComparing(row -> row.category().categoryId()));
        long potential = candidates.stream().mapToLong(Candidate::capacity).sum();
        long remaining = required == null ? 0 : required;
        List<Recommendation> recommendations = new ArrayList<>();
        for (var row : candidates) {
            long recommended = Math.min(remaining, row.capacity());
            remaining -= recommended;
            String reason = ("VARIABLE".equals(row.type()) ? "조정 가능한 변동지출을 우선 검토합니다. "
                    : "구독 고정지출은 변동지출 다음에 검토합니다. ")
                    + "같은 유형 안에서 지출 규모 70%와 전월 증가율 30%를 반영했습니다."
                    + (row.category().changePercent() == null ? " 전월 증감률이 없으면 증가 가중치는 0입니다." : "");
            recommendations.add(new Recommendation(recommendations.size() + 1, row.category().categoryId(),
                    row.parentName(), row.category().categoryName(), row.type(), row.spending(), row.percent(),
                    row.capacity(), recommended, row.score(), row.category().changePercent(), reason, row.advice()));
        }

        String status = target == null ? "MISSING_GOAL" : !analysis.hasCurrentData() ? "NO_EXPENSES"
                : required == 0 ? "WITHIN_GOAL" : remaining > 0 ? "INSUFFICIENT_CAPACITY" : "GUIDE_READY";
        String period = month.isBefore(currentMonth) ? "COMPLETED" : month.equals(currentMonth) ? "IN_PROGRESS" : "UPCOMING";
        String source = goal == null ? null : YearMonth.from(goal.getGoalMonth()).toString();
        return new Guide(month.toString(), period, status, analysis.hasCurrentData(), analysis.hasPreviousData(),
                target, source, source != null && !source.equals(month.toString()), analysis.totalAmount(), required,
                potential, required == null ? 0 : required - remaining, required == null ? null : remaining,
                List.copyOf(recommendations), List.copyOf(excluded), "rules-v1", RULES);
    }

    private long capacity(long amount, int percent) {
        return BigDecimal.valueOf(amount).multiply(BigDecimal.valueOf(percent))
                .divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN).longValueExact();
    }

    private BigDecimal score(CategoryPattern category, BigDecimal positiveTotal) {
        BigDecimal size = positiveTotal.signum() == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(category.amount())
                .multiply(BigDecimal.valueOf(70)).divide(positiveTotal, 6, RoundingMode.HALF_UP);
        BigDecimal growth = category.changePercent() == null ? BigDecimal.ZERO
                : category.changePercent().max(BigDecimal.ZERO).min(BigDecimal.valueOf(100))
                    .multiply(new BigDecimal("0.30"));
        return size.add(growth).setScale(2, RoundingMode.HALF_UP);
    }
}
