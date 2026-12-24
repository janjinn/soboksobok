package com.ssafy.sobok.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.ssafy.sobok.dto.CategoryDtos.CategoryRow;

@Mapper
public interface CategoryMapper {
    List<CategoryRow> findAllCategories(@Param("userId") Long userId);

    CategoryRow findAvailableChild(@Param("userId") Long userId, @Param("categoryId") Long categoryId);

    Long lockOwner(@Param("userId") Long userId);

    boolean isAvailableParent(@Param("userId") Long userId, @Param("parentId") Long parentId);

    boolean existsByName(@Param("userId") Long userId, @Param("parentId") Long parentId,
                         @Param("name") String name, @Param("excludeId") Long excludeId);

    CategoryRow findOwned(@Param("userId") Long userId, @Param("categoryId") Long categoryId);

    void updateCategory(@Param("userId") Long userId, @Param("item") CategoryRow item);

    void deleteOwnedChildren(@Param("userId") Long userId, @Param("parentId") Long parentId);

    void deleteCategory(@Param("userId") Long userId, @Param("categoryId") Long categoryId);

    void insertCategory(@Param("userId") Long userId, @Param("parentId") Long parentId,
                        @Param("name") String name, @Param("spendingType") String spendingType,
                        @Param("iconKey") String iconKey);

    int updateIcon(@Param("userId") Long userId, @Param("categoryId") Long categoryId,
                   @Param("iconKey") String iconKey);

    CategoryRow findInsertedCategory(@Param("userId") Long userId);
}
