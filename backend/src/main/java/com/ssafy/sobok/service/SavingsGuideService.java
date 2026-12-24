package com.ssafy.sobok.service;

import java.time.YearMonth;
import java.time.ZoneId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ssafy.sobok.dto.SavingsGuideDtos.Guide;
import com.ssafy.sobok.dto.ConsumptionAnalysisDtos.MonthlyPattern;
import com.ssafy.sobok.mapper.CategoryMapper;
import com.ssafy.sobok.mapper.GoalMapper;

@Service
public class SavingsGuideService {
    private final ConsumptionAnalysisService analysis;
    private final GoalMapper goals;
    private final CategoryMapper categories;
    private final SavingsGuideCalculator calculator;

    public SavingsGuideService(ConsumptionAnalysisService analysis, GoalMapper goals,
                               CategoryMapper categories, SavingsGuideCalculator calculator) {
        this.analysis = analysis;
        this.goals = goals;
        this.categories = categories;
        this.calculator = calculator;
    }

    @Transactional(readOnly = true)
    public Guide guide(Long userId, YearMonth month) {
        return forAnalysis(userId, analysis.analyze(userId, month));
    }

    // 월별 리포트는 동일한 분석 결과를 재사용해 집계 SQL을 중복 실행하지 않는다.
    @Transactional(readOnly = true)
    public Guide forAnalysis(Long userId, MonthlyPattern pattern) {
        var month = YearMonth.parse(pattern.yearMonth());
        return calculator.calculate(pattern,
                goals.findEffectiveGoal(userId, month.atDay(1)), categories.findAllCategories(userId),
                YearMonth.now(ZoneId.of("Asia/Seoul")));
    }
}
