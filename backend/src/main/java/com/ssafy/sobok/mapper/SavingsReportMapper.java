package com.ssafy.sobok.mapper;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;
import com.ssafy.sobok.dto.SavingsReportDtos.*;

@Mapper
public interface SavingsReportMapper {
    Job cached(@Param("userId") Long userId, @Param("month") String month, @Param("hash") String hash);
    Job find(@Param("userId") Long userId, @Param("id") String id);
    Job latest(@Param("userId") Long userId, @Param("month") String month);
    Job active(@Param("userId") Long userId);
    Job previousCompleted(@Param("userId") Long userId,@Param("month") String month);
    int insert(@Param("job") Job job);
    int finish(@Param("userId") Long userId, @Param("id") String id, @Param("status") String status,
               @Param("result") String result, @Param("error") String error);
    List<TradeLine> trades(@Param("userId") Long userId, @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);
    String latestPriorMonth(@Param("userId") Long userId,@Param("before") LocalDateTime before);
    List<Reflection> reflections(@Param("userId") Long userId, @Param("month") String month, @Param("since") String since);
    List<SavedAnswer> answers(@Param("userId") Long userId, @Param("month") String month);
    int answer(@Param("userId") Long userId, @Param("expenseId") long expenseId,
               @Param("month") String month, @Param("effective") String effective, @Param("choice") String choice);
}
