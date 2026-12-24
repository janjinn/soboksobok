package com.ssafy.sobok.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.sobok.dto.ApiResponse;
import com.ssafy.sobok.dto.CategoryDtos.CategoryResponse;
import com.ssafy.sobok.dto.CategoryDtos.CategoryRow;
import com.ssafy.sobok.dto.CategoryDtos.CreateCategoryRequest;
import com.ssafy.sobok.dto.CategoryDtos.UpdateIconRequest;
import com.ssafy.sobok.dto.CategoryDtos.UpdateCategoryRequest;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.CategoryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import jakarta.validation.Valid;

@RestController
public class CategoryController {
    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @Operation(summary = "내 상위 또는 하위 카테고리 등록")
    @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true)
    @PostMapping("/api/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CategoryRow> createCategory(
            @Parameter(hidden = true) @AuthenticationPrincipal SobokPrincipal principal,
            @Valid @RequestBody CreateCategoryRequest request) {
        return ApiResponse.ok("카테고리가 등록되었습니다.",
                categoryService.createCategory(principal.getUserId(), request));
    }

    @Operation(summary = "내 카테고리 이름과 아이콘 또는 지출 유형 수정")
    @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true)
    @PutMapping("/api/categories/{categoryId}")
    public ApiResponse<CategoryRow> updateCategory(
            @Parameter(hidden = true) @AuthenticationPrincipal SobokPrincipal principal,
            @PathVariable Long categoryId, @Valid @RequestBody UpdateCategoryRequest request) {
        return ApiResponse.ok("변경 사항을 저장했습니다.",
                categoryService.updateCategory(principal.getUserId(), categoryId, request));
    }

    @Operation(summary = "내 카테고리 삭제 (상위 삭제 시 내 하위 항목도 함께 삭제)")
    @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true)
    @DeleteMapping("/api/categories/{categoryId}")
    public ApiResponse<Void> deleteCategory(
            @Parameter(hidden = true) @AuthenticationPrincipal SobokPrincipal principal,
            @PathVariable Long categoryId) {
        categoryService.deleteCategory(principal.getUserId(), categoryId);
        return ApiResponse.ok("카테고리를 삭제했습니다.", null);
    }

    @Operation(summary = "내 상위 카테고리 아이콘 변경")
    @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true)
    @PatchMapping("/api/categories/{categoryId}/icon")
    public ApiResponse<Void> updateIcon(
            @Parameter(hidden = true) @AuthenticationPrincipal SobokPrincipal principal,
            @PathVariable Long categoryId, @Valid @RequestBody UpdateIconRequest request) {
        categoryService.updateIcon(principal.getUserId(), categoryId, request.iconKey());
        return ApiResponse.ok("아이콘을 변경했습니다.", null);
    }

    @Operation(summary = "기본 및 내 카테고리와 하위 항목 조회")
    @GetMapping("/api/categories")
    public ApiResponse<List<CategoryResponse>> getCategories(
            @Parameter(hidden = true) @AuthenticationPrincipal SobokPrincipal principal) {
        // 요청 파라미터 대신 로그인한 사용자 정보를 사용한다.
        return ApiResponse.ok("카테고리 조회가 완료되었습니다.",
                categoryService.findCategories(principal.getUserId()));
    }
}
