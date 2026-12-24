package com.ssafy.sobok.mapper;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.ssafy.sobok.dto.SpendingTypeDtos.ExpenseTag;

@Mapper
public interface SpendingTypeMapper {
    void setPreference(@Param("userId") Long userId, @Param("categoryId") Long categoryId,
                       @Param("type") String type);

    void clearPreference(@Param("userId") Long userId, @Param("categoryId") Long categoryId);

    // 공통·개인 모두 categories에는 최초 태그를 보존하고 다른 값만 별도로 저장한다.
    default void savePreference(Long userId, Long categoryId, String baseType, String type) {
        if (type.equals(baseType)) {
            clearPreference(userId, categoryId);
        } else {
            setPreference(userId, categoryId, type);
        }
    }

    void clearChildPreferences(@Param("userId") Long userId, @Param("parentId") Long parentId);

    List<ExpenseTag> findExpenseTags(@Param("userId") Long userId,
            @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    int setExpenseType(@Param("userId") Long userId, @Param("expenseId") Long expenseId,
                       @Param("type") String type);

    int setItemType(@Param("userId") Long userId, @Param("expenseId") Long expenseId,
                    @Param("itemId") Long itemId, @Param("type") String type);
}
