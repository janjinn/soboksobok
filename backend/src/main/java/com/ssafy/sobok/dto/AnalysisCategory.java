package com.ssafy.sobok.dto;

public record AnalysisCategory(

        Long categoryId,

        String parentName,

        String categoryName,

        String spendingType,

        Boolean fallback

) {}