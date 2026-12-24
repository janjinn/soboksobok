package com.ssafy.sobok.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ssafy.sobok.dto.ConsumptionAnalysisDtos.MonthlyPattern;
import com.ssafy.sobok.dto.SavingsGuideDtos.Guide;
import com.ssafy.sobok.dto.MonthlyReportDtos.*;

@Service
public class MonthlyReportService {
    private final ConsumptionAnalysisService analysis;
    private final SavingsGuideService savings;

    public MonthlyReportService(ConsumptionAnalysisService analysis, SavingsGuideService savings) {
        this.analysis = analysis;
        this.savings = savings;
    }

    @Transactional(readOnly = true)
    public MonthlyReport report(Long userId, YearMonth month) {
        var pattern = analysis.analyze(userId, month);
        var guide = savings.forAnalysis(userId, pattern);
        Long target = guide.targetAmount();
        var overview = new Overview(pattern.totalAmount(), target,
                target == null ? null : target - pattern.totalAmount(),
                target == null || target <= 0 ? null : BigDecimal.valueOf(pattern.totalAmount())
                        .multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(target), 2, RoundingMode.HALF_UP));
        return new MonthlyReport(month.toString(), month.getYear() + "년 " + month.getMonthValue() + "월 소비 리포트",
                LocalDateTime.now(ZoneId.of("Asia/Seoul")), overview, summarize(pattern, guide), pattern, guide);
    }

    private List<String> summarize(MonthlyPattern pattern, Guide guide) {
        List<String> lines = new ArrayList<>();
        if ("IN_PROGRESS".equals(guide.periodState())) {
            lines.add("진행 중인 달의 현재까지 등록된 소비입니다. 최종 목표 달성 여부는 아직 판단하지 않습니다.");
        } else if ("UPCOMING".equals(guide.periodState())) {
            lines.add("아직 시작되지 않은 달입니다. 등록된 거래만 표시하며 예상 소비를 추정하지 않습니다.");
        } else {
            lines.add("종료된 달의 등록된 거래 기준입니다. 누락 거래나 이후 수정 사항은 새로 조회하면 반영됩니다.");
        }
        lines.add(pattern.hasCurrentData() ? "환불·취소를 차감한 순지출은 " + money(pattern.totalAmount()) + "입니다."
                : "해당 월에 등록된 거래가 없습니다.");
        if (guide.targetAmount() == null) {
            lines.add("적용할 월 목표가 없어 목표 대비 비교와 권장 절약액 배분은 생략했습니다.");
        } else if (guide.requiredSaving() != null && guide.requiredSaving() > 0) {
            lines.add("월 목표를 " + money(guide.requiredSaving()) + " 초과했습니다. 권장 절약액은 향후 소비 조정의 참고값입니다.");
        } else if (pattern.hasCurrentData()) {
            lines.add("등록된 순지출은 월 목표 범위 안이며, 남은 목표 예산은 " + money(guide.targetAmount() - pattern.totalAmount()) + "입니다.");
        }
        if (!pattern.hasPreviousData()) {
            lines.add("전월 기록이 없어 전월 비교는 생략하고 선택 월 소비만 분석했습니다.");
        } else {
            long difference = pattern.changeAmount();
            lines.add(difference == 0 ? "전월과 순지출 금액이 같습니다."
                    : "전월보다 순지출이 " + money(Math.abs(difference)) + (difference > 0 ? " 증가했습니다." : " 감소했습니다."));
        }
        pattern.categories().stream().filter(row -> row.currentActivity() && row.amount() > 0)
                .max(java.util.Comparator.comparingLong(row -> row.amount()))
                .ifPresent(row -> lines.add("순지출이 가장 큰 카테고리는 " + row.categoryName() + "이며 " + money(row.amount()) + "입니다."));
        if (guide.uncoveredAmount() != null && guide.uncoveredAmount() > 0) {
            lines.add("자동 추천 범위로 충당하지 못한 금액은 " + money(guide.uncoveredAmount()) + "입니다. 필수 지출을 무리하게 줄이지 말고 실제 조정 가능 여부와 목표를 검토해주세요.");
        }
        return List.copyOf(lines);
    }

    private String money(long value) { return String.format(Locale.KOREA, "%,d원", value); }
}
