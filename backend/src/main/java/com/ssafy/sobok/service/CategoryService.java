package com.ssafy.sobok.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.sobok.dto.CategoryDtos.CategoryResponse;
import com.ssafy.sobok.dto.CategoryDtos.CategoryIcon;
import com.ssafy.sobok.dto.CategoryDtos.CategoryRow;
import com.ssafy.sobok.dto.CategoryDtos.CreateCategoryRequest;
import com.ssafy.sobok.dto.CategoryDtos.SubCategoryResponse;
import com.ssafy.sobok.dto.CategoryDtos.UpdateCategoryRequest;
import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.mapper.CategoryMapper;
import com.ssafy.sobok.mapper.SpendingTypeMapper;

@Service
public class CategoryService {
    private final CategoryMapper categoryMapper;
    private final SpendingTypeMapper tags;

    public CategoryService(CategoryMapper categoryMapper, SpendingTypeMapper tags) {
        this.categoryMapper = categoryMapper;
        this.tags = tags;
    }

    @Transactional
    public CategoryRow createCategory(Long userId, CreateCategoryRequest request) {
        String name = request.name().strip();
        Long parentId = request.parentId();
        String type = request.defaultSpendingType();
        validateFields(parentId, type, request.iconKey());
        lockOwner(userId);
        if (parentId != null && !categoryMapper.isAvailableParent(userId, parentId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PARENT_NOT_FOUND",
                    "선택할 수 없는 상위 카테고리예요.");
        }
        checkName(userId, parentId, name, null);
        String iconKey = request.iconKey() == null ? null : request.iconKey().name();
        categoryMapper.insertCategory(userId, parentId, name, type, iconKey);
        return categoryMapper.findInsertedCategory(userId);
    }

    @Transactional
    public CategoryRow updateCategory(Long userId, Long categoryId, UpdateCategoryRequest request) {
        CategoryRow original = requireOwned(userId, categoryId);
        String name = request.name().strip();
        // 부모와 소유자는 DB에서 읽고 수정 대상에서 제외한다.
        validateFields(original.parentId(), request.defaultSpendingType(), request.iconKey());
        checkName(userId, original.parentId(), name, categoryId);
        String icon = request.iconKey() == null ? original.iconKey() : request.iconKey().name();
        CategoryRow updated = new CategoryRow(categoryId, original.parentId(), name,
                request.defaultSpendingType(), true, icon, original.baseType());
        categoryMapper.updateCategory(userId, updated);
        if (original.parentId() != null) {
            tags.savePreference(userId, categoryId, original.baseType(), updated.defaultSpendingType());
        }
        return updated;
    }

    @Transactional
    public void deleteCategory(Long userId, Long categoryId) {
        CategoryRow target = requireOwned(userId, categoryId);
        try {
            // 외래 키 순서에 맞게 자식부터 지운다. 어느 단계든 실패하면 모두 롤백한다.
            if (target.parentId() == null) {
                tags.clearChildPreferences(userId, categoryId);
                categoryMapper.deleteOwnedChildren(userId, categoryId);
            } else {
                tags.clearPreference(userId, categoryId);
            }
            categoryMapper.deleteCategory(userId, categoryId);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "CATEGORY_IN_USE",
                    "다른 데이터에서 사용 중인 카테고리는 삭제할 수 없어요.");
        }
    }

    private CategoryRow requireOwned(Long userId, Long categoryId) {
        lockOwner(userId);
        CategoryRow item = categoryMapper.findOwned(userId, categoryId);
        if (item == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CATEGORY_NOT_FOUND",
                    "변경할 수 있는 내 카테고리를 찾지 못했어요.");
        }
        return item;
    }

    private void validateFields(Long parentId, String type, CategoryIcon icon) {
        if (parentId != null && icon != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNEXPECTED_ICON",
                    "아이콘은 상위 카테고리에서만 선택할 수 있어요.");
        }

        // 상위에는 태그가 없고, 지출에 사용하는 하위에는 태그가 필수다.
        if (parentId == null && type != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNEXPECTED_SPENDING_TYPE",
                    "상위 카테고리에는 해시태그를 지정할 수 없어요.");
        }
        if (parentId != null && !"FIXED".equals(type) && !"VARIABLE".equals(type)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SPENDING_TYPE",
                    "고정지출 또는 변동지출을 선택해주세요.");
        }

    }

    private void lockOwner(Long userId) {
        if (categoryMapper.lockOwner(userId) == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "다시 로그인해주세요.");
        }
    }

    private void checkName(Long userId, Long parentId, String name, Long excludeId) {
        if (categoryMapper.existsByName(userId, parentId, name, excludeId)) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_CATEGORY",
                    "같은 위치에 이미 있는 이름이에요. 다른 이름을 입력해주세요.");
        }
    }

    public void updateIcon(Long userId, Long categoryId, CategoryIcon icon) {
        if (categoryMapper.updateIcon(userId, categoryId, icon.name()) == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CATEGORY_NOT_FOUND",
                    "변경할 수 있는 내 상위 카테고리를 찾지 못했어요.");
        }
    }

    public List<CategoryResponse> findCategories(Long userId) {
        List<CategoryRow> rows = categoryMapper.findAllCategories(userId);

        // 한 번 조회한 결과에서 하위 항목을 부모 ID별로 모은다.
        Map<Long, List<SubCategoryResponse>> childrenByParent = new HashMap<>();
        for (CategoryRow row : rows) {
            if (row.parentId() == null) {
                continue;
            }
            childrenByParent.computeIfAbsent(row.parentId(), id -> new ArrayList<>())
                    .add(new SubCategoryResponse(row.categoryId(), row.name(), row.defaultSpendingType(),
                            row.custom(), row.baseType()));
        }

        // 조회 가능한 상위 항목만 반환한다. 하위가 없으면 빈 배열을 보낸다.
        List<CategoryResponse> result = new ArrayList<>();
        for (CategoryRow row : rows) {
            if (row.parentId() == null) {
                result.add(new CategoryResponse(row.categoryId(), row.name(), row.custom(), row.iconKey(),
                        childrenByParent.getOrDefault(row.categoryId(), List.of())));
            }
        }
        return result;
    }
}
