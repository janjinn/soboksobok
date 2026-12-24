package com.ssafy.sobok.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import com.ssafy.sobok.domain.User;

@Mapper
public interface WithdrawalMapper {
    @Select("SELECT user_id, password_hash FROM users WHERE user_id = #{userId} FOR UPDATE")
    User lockUser(@Param("userId") Long userId);
    @Delete("DELETE FROM expense_save_requests WHERE user_id = #{userId}")
    int deleteSaveRequests(@Param("userId") Long userId);
    @Update("UPDATE expense_items i JOIN expenses e ON e.expense_id = i.expense_id SET i.original_item_id = NULL WHERE e.user_id = #{userId}")
    int unlinkItems(@Param("userId") Long userId);
    @Delete("DELETE i FROM expense_items i JOIN expenses e ON e.expense_id = i.expense_id WHERE e.user_id = #{userId}")
    int deleteItems(@Param("userId") Long userId);
    @Update("UPDATE expenses SET original_expense_id = NULL WHERE user_id = #{userId}")
    int unlinkExpenses(@Param("userId") Long userId);
    @Delete("DELETE FROM expenses WHERE user_id = #{userId}")
    int deleteExpenses(@Param("userId") Long userId);
    @Delete("DELETE FROM category_preferences WHERE user_id = #{userId}")
    int deletePreferences(@Param("userId") Long userId);
    @Update("UPDATE categories SET parent_id = NULL WHERE user_id = #{userId}")
    int unlinkCategories(@Param("userId") Long userId);
    @Delete("DELETE FROM categories WHERE user_id = #{userId}")
    int deleteCategories(@Param("userId") Long userId);
    @Delete("DELETE FROM monthly_goals WHERE user_id = #{userId}")
    int deleteGoals(@Param("userId") Long userId);
    @Delete("DELETE FROM users WHERE user_id = #{userId}")
    int deleteUser(@Param("userId") Long userId);
}
