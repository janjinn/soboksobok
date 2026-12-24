package com.ssafy.sobok.dto;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public class CategoryDtos {

    // 프론트의 categoryIcons.js와 같은 키만 허용한다.
    public enum CategoryIcon {
        SHAPES, PAW, BOOK, GRADUATION, COFFEE, PLANE, CAR, GIFT, WORK,
        BABY, FITNESS, MUSIC, GAME, WALLET, HEART, LEAF, CART, CAMERA
    }

    public record UpdateIconRequest(@NotNull CategoryIcon iconKey) {}

    public record UpdateCategoryRequest(
            @NotBlank(message = "카테고리 이름을 입력해주세요.")
            @Size(max = 80, message = "이름은 80자까지 입력할 수 있어요.") String name,
            String defaultSpendingType, CategoryIcon iconKey) {}

    // userId는 요청에 포함하지 않고 로그인 세션에서 가져온다.
    public record CreateCategoryRequest(
            @NotBlank(message = "카테고리 이름을 입력해주세요.")
            @Size(max = 80, message = "이름은 80자까지 입력할 수 있어요.") String name,
            @Positive Long parentId,
            String defaultSpendingType, CategoryIcon iconKey) {}

    // MyBatis가 조회한 한 행. 상위 카테고리는 parentId가 null이다.
    public record CategoryRow(Long categoryId, Long parentId, String name,
                              String defaultSpendingType, Boolean custom, String iconKey, String baseType) {}

    public record CategoryResponse(Long categoryId, String name,
                                   Boolean custom, String iconKey, List<SubCategoryResponse> children) {}

    public record SubCategoryResponse(Long categoryId, String name,
                                      String defaultSpendingType, Boolean custom, String baseType) {}

}
