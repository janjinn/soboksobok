package com.ssafy.sobok.mapper;

import java.time.LocalDate;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.util.List;
import com.ssafy.sobok.domain.MonthlyGoal;

@Mapper
public interface GoalMapper {

    int insertInitialGoal(
        @Param("userId") Long userId,
        @Param("goalMonth") LocalDate goalMonth,
        @Param("targetAmount") Long targetAmount
    );

    MonthlyGoal findEffectiveGoal(@Param("userId") Long userId,
                                  @Param("goalMonth") LocalDate goalMonth);

    List<MonthlyGoal> findAllByUserId(@Param("userId") Long userId);

    int ensureDefaultGoal(@Param("userId") Long userId, @Param("goalMonth") LocalDate goalMonth);

    int upsertGoal(@Param("userId") Long userId,
                   @Param("goalMonth") LocalDate goalMonth,
                   @Param("targetAmount") Long targetAmount);
}
