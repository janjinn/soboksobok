package com.ssafy.sobok.mapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.ssafy.sobok.dto.ExpenseDtos.CreateRequest;
import com.ssafy.sobok.dto.ExpenseDtos.Item;
import com.ssafy.sobok.dto.ExpenseDtos.RefundItem;
import com.ssafy.sobok.dto.ExpenseDtos.AdjustmentEntry;
import com.ssafy.sobok.dto.ExpenseDtos.ItemDetail;
import com.ssafy.sobok.dto.ExpenseDtos.Summary;

@Mapper
public interface ExpenseMapper {
    List<String> findMonths(@Param("userId") Long userId);
    Long findDiscountCategory();
    record SavedRequest(String requestHash, Long expenseId) {}

    List<Summary> findRecent(@Param("userId") Long userId, @Param("size") int size);

    List<Summary> findMonth(@Param("userId") Long userId, @Param("start") LocalDateTime start,
                            @Param("end") LocalDateTime end);

    Summary findOne(@Param("userId") Long userId, @Param("expenseId") long expenseId);

    List<AdjustmentEntry> findAdjustments(@Param("userId") Long userId, @Param("expenseId") long expenseId);

    List<ItemDetail> findItems(@Param("userId") Long userId, @Param("expenseId") long expenseId);

    SavedRequest findRequest(@Param("userId") Long userId, @Param("key") String key);

    void saveRequest(@Param("userId") Long userId, @Param("key") String key,
                     @Param("hash") String hash, @Param("expenseId") long expenseId);

    int countAvailableChildren(@Param("userId") Long userId, @Param("ids") Set<Long> ids);

    void insertExpense(@Param("userId") Long userId, @Param("expense") CreateRequest expense);

    long lastExpenseId();

    void insertAdjustment(@Param("userId") Long userId, @Param("expenseId") long expenseId,
                          @Param("type") String type, @Param("spentAt") LocalDateTime spentAt,
                          @Param("amount") long amount);

    void insertAdjustmentItems(@Param("expenseId") long expenseId, @Param("originalId") long originalId,
                               @Param("items") List<RefundItem> items);

    void updateExpense(@Param("userId") Long userId, @Param("expenseId") long expenseId,
                       @Param("expense") CreateRequest expense);

    void deleteItems(@Param("userId") Long userId, @Param("expenseId") long expenseId);

    void deleteExpense(@Param("userId") Long userId, @Param("expenseId") long expenseId);

    void insertItems(@Param("expenseId") long expenseId, @Param("items") List<Item> items);
}
