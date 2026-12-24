package com.ssafy.sobok.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.ssafy.sobok.dto.AnalysisCategory;

@Mapper
public interface AiCategoryMapper {

    // 로그인한 사용자가 사용할 수 있는 하위 카테고리 조회
    List<AnalysisCategory> findAvailableCategories(
            @Param("userId") Long userId
    );

}