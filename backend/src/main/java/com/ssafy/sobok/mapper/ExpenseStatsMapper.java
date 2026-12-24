package com.ssafy.sobok.mapper;

import java.time.YearMonth;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.ssafy.sobok.dto.ExpenseStatsDtos.CategoryTotal;
import com.ssafy.sobok.dto.ExpenseStatsDtos.ComparisonTotals;
import com.ssafy.sobok.dto.ExpenseStatsDtos.DayTotal;
import com.ssafy.sobok.dto.ExpenseStatsDtos.MonthTotal;
import com.ssafy.sobok.dto.ExpenseStatsDtos.TagTotal;
import com.ssafy.sobok.dto.ConsumptionAnalysisDtos.ClassifiedTotal;

@Mapper
public interface ExpenseStatsMapper {
    List<com.ssafy.sobok.dto.GoalPerformanceDtos.MonthlyActual> performanceMonthly(
            @Param("userId") Long userId, @Param("month") YearMonth month);
    List<ClassifiedTotal> categoryPatterns(@Param("userId") Long userId, @Param("month") YearMonth month);
    // month는 통계 화면에서 선택한 연월이다. userId는 로그인한 계정에서 가져온다.
    ComparisonTotals comparison(@Param("userId") Long userId, @Param("month") YearMonth month);

    List<MonthTotal> monthly(@Param("userId") Long userId, @Param("month") YearMonth month);

    List<DayTotal> daily(@Param("userId") Long userId, @Param("month") YearMonth month);

    List<CategoryTotal> byCategory(@Param("userId") Long userId, @Param("month") YearMonth month);

    List<TagTotal> byTag(@Param("userId") Long userId, @Param("month") YearMonth month);
}
