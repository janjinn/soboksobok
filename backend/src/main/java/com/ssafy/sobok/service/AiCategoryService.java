package com.ssafy.sobok.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.text.Normalizer;
import java.util.Comparator;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.ssafy.sobok.dto.AnalysisCategory;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.CategoryAssignment;

import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.mapper.AiCategoryMapper;

@Service
public class AiCategoryService {

    private record IndustryRule(String parent, String child, List<String> merchants) {}
    // Specific businesses precede broader shopping platforms; IDs always come from the user's catalog.
    private static final List<IndustryRule> INDUSTRIES = List.of(
            new IndustryRule("식비", "배달", List.of("쿠팡이츠", "배달의민족", "배민", "요기요")),
            new IndustryRule("식비", "카페·음료", List.of("할리스", "HOLLYS", "스타벅스", "STARBUCKS",
                    "이디야", "EDIYA", "투썸플레이스", "커피빈", "메가커피", "메가MGC커피",
                    "컴포즈커피", "빽다방", "폴바셋", "엔제리너스", "파스쿠찌")),
            new IndustryRule("식비", "장보기", List.of("롯데마트", "이마트", "홈플러스", "코스트코",
                    "하나로마트", "GS25", "GS더프레시", "세븐일레븐", "씨유")),
            new IndustryRule("식비", "외식", List.of("맥도날드", "버거킹", "롯데리아", "써브웨이",
                    "서브웨이", "김밥천국", "본죽")),
            new IndustryRule("쇼핑", "생활용품", List.of("다이소")),
            new IndustryRule("쇼핑", "뷰티", List.of("올리브영")),
            new IndustryRule("쇼핑", "기타 쇼핑", List.of("11번가", "쿠팡", "G마켓", "옥션")),
            new IndustryRule("여가", "문화생활", List.of("CGV", "롯데시네마", "메가박스")),
            new IndustryRule("통신·구독", "OTT 구독", List.of("넷플릭스", "NETFLIX", "디즈니플러스")),
            new IndustryRule("통신·구독", "음악 구독", List.of("스포티파이", "SPOTIFY", "지니뮤직")));

    private static String normalize(String text) {
        return text == null ? "" : Normalizer.normalize(text, Normalizer.Form.NFKC)
                .toUpperCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private IndustryRule merchantIndustry(String merchantName) {
        String merchant = normalize(merchantName);
        if (merchant.isEmpty()) return null;
        for (IndustryRule rule : INDUSTRIES) {
            if (rule.merchants().stream().anyMatch(name -> merchant.contains(normalize(name)))) return rule;
        }
        // Industry terms are stronger evidence than a generic payment processor or currency label.
        if (merchant.contains("약국")) return new IndustryRule("건강", "약국", List.of());
        if (merchant.contains("병원") || merchant.contains("의원")) return new IndustryRule("건강", "병원", List.of());
        if (merchant.contains("주유소")) return new IndustryRule("교통", "주유", List.of());
        if (merchant.contains("택시")) return new IndustryRule("교통", "택시", List.of());
        if (merchant.equals("CU") || merchant.matches("CU[0-9가-힣].*")) return new IndustryRule("식비", "장보기", List.of());
        if (merchant.endsWith("카페") || merchant.endsWith("CAFE")) return new IndustryRule("식비", "카페·음료", List.of());
        return null;
    }

    /** Card/SMS merchant-level classification; receipt products still use resolve(). */
    public CategoryAssignment resolveMerchant(Catalog catalog, String merchantName, Long selectedCategoryId,
            List<String> warnings) {
        IndustryRule industry = merchantIndustry(merchantName);
        if (industry == null) {
            warnings.add("상호명만으로 업종을 확정하기 어려워 AI 분류를 적용했습니다. 카테고리를 확인해주세요.");
            return resolve(catalog, selectedCategoryId, warnings);
        }
        List<AnalysisCategory> matching = catalog.categories().values().stream()
                .filter(category -> !Boolean.TRUE.equals(category.fallback())
                        && normalize(industry.parent()).equals(normalize(category.parentName()))
                        && normalize(industry.child()).equals(normalize(category.categoryName())))
                .sorted(Comparator.comparing(AnalysisCategory::categoryId)).toList();
        if (matching.isEmpty()) {
            warnings.add("상호명 업종에 맞는 " + industry.parent() + " / " + industry.child()
                    + " 카테고리가 없어 기존 분류를 표시했습니다. 직접 확인해주세요.");
            return resolve(catalog, selectedCategoryId, warnings);
        }
        AnalysisCategory target = matching.stream().filter(category -> category.categoryId().equals(selectedCategoryId))
                .findFirst().orElse(matching.get(0));
        if (!target.categoryId().equals(selectedCategoryId)) {
            warnings.add("상호명 업종을 기준으로 " + target.parentName() + " / " + target.categoryName()
                    + "로 분류했습니다. 실제 이용 내역과 비교해주세요.");
        }
        return resolve(catalog, target.categoryId(), warnings);
    }

    private static final String FALLBACK_WARNING =
            "일부 지출의 카테고리를 확정하지 못해 "
            + "기타로 분류했습니다. 확인해주세요.";

    private final AiCategoryMapper aiCategoryMapper;
    private final ObjectMapper objectMapper;


    public AiCategoryService(
            AiCategoryMapper aiCategoryMapper,
            ObjectMapper objectMapper) {

        this.aiCategoryMapper = aiCategoryMapper;
        this.objectMapper = objectMapper;
    }


    // 하나의 이미지 분석에 사용할 카테고리 목록
    public record Catalog(

            Map<Long, AnalysisCategory> categories,

            AnalysisCategory fallback,

            String prompt

    ) {}


    // ==========================================
    // 사용자별 분류용 카테고리 목록 생성
    // ==========================================

    public Catalog loadCatalog(Long userId) {

        // DB 조회 1회
        List<AnalysisCategory> categories =
                aiCategoryMapper.findAvailableCategories(
                        userId
                );

        // 기본 기타 카테고리 조회
        AnalysisCategory fallback = categories.stream()

                .filter(category ->
                    Boolean.TRUE.equals(
                        category.fallback()
                    )
                )

                .findFirst()

                .orElseThrow(() -> new ApiException(

                    HttpStatus.CONFLICT,

                    "CATEGORY_NOT_READY",

                    "기본 기타 카테고리가 등록되지 않았습니다. "
                    + "카테고리 설정을 확인해주세요."
                ));

        // 카테고리 ID 기반 Map 생성
        Map<Long, AnalysisCategory> categoryMap =
                new LinkedHashMap<>();

        for (AnalysisCategory category : categories) {

            categoryMap.put(
                category.categoryId(),
                category
            );
        }

        // GPT 프롬프트용 카테고리 목록 생성
        String prompt = createCategoryPrompt(
                categories
        );

        return new Catalog(

                Map.copyOf(categoryMap),

                fallback,

                prompt
        );
    }


    // ==========================================
    // 토큰 절약을 위한 카테고리 목록 생성
    // ==========================================

    private String createCategoryPrompt(
            List<AnalysisCategory> categories) {

        // {상위 이름: {하위 카테고리 ID: 하위 이름}}
        // 상위 이름은 한 번만 전송하고, 분류에 필요한 모든 ID와 이름은 유지한다.
        Map<String, Map<Long, String>> compactCategories = new LinkedHashMap<>();
        for (AnalysisCategory category : categories) {
            String parent = category.parentName() == null ? "" : category.parentName();
            compactCategories.computeIfAbsent(parent, key -> new LinkedHashMap<>())
                    .put(category.categoryId(), category.categoryName());
        }

        try {

            // 공백과 들여쓰기 없는 간결한 JSON
            return objectMapper
                    .writer()
                    .without(
                        com.fasterxml.jackson.databind
                            .SerializationFeature.INDENT_OUTPUT
                    )
                    .writeValueAsString(compactCategories);

        } catch (JsonProcessingException e) {

            throw new ApiException(

                    HttpStatus.INTERNAL_SERVER_ERROR,

                    "CATEGORY_PROMPT_FAILED",

                    "카테고리 목록을 처리하지 못했습니다."
            );
        }
    }


    // ==========================================
    // GPT가 선택한 카테고리 ID 검증
    // ==========================================

    public CategoryAssignment resolveItem(Catalog catalog, Long selectedCategoryId, Long paidAmount,
            List<String> warnings) {
        if (paidAmount != null && paidAmount < 0) {
            selectedCategoryId = catalog.categories().values().stream()
                    .filter(c -> "할인".equals(c.parentName()) && "할인".equals(c.categoryName()))
                    .map(AnalysisCategory::categoryId).findFirst().orElse(selectedCategoryId);
        } else if (paidAmount != null && paidAmount >= 0) {
            var selected = selectedCategoryId == null ? null : catalog.categories().get(selectedCategoryId);
            if (selected != null && "할인".equals(selected.parentName())) {
                warnings.add("양수 상품 금액은 할인으로 분류하지 않습니다. 해당 상품의 카테고리를 확인해주세요.");
                selectedCategoryId = null;
            }
        }
        return resolve(catalog,selectedCategoryId,warnings);
    }

    public CategoryAssignment resolve(

            Catalog catalog,

            Long selectedCategoryId,

            List<String> warnings

    ) {

        AnalysisCategory category =
                selectedCategoryId == null

                    ? null

                    : catalog.categories()
                        .get(selectedCategoryId);


        // 존재하지 않거나 권한 없는 ID라면 기타로 대체
        if (category == null) {

            category = catalog.fallback();

            addFallbackWarning(warnings);
        }


        // 모델이 직접 기타로 분류한 경우에도 검수 안내
        if (Boolean.TRUE.equals(category.fallback())) {

            addFallbackWarning(warnings);
        }


        return new CategoryAssignment(

                category.categoryId(),

                category.parentName(),

                category.categoryName(),

                category.spendingType()
        );
    }


    // 동일한 경고 메시지를 여러 번 추가하지 않음
    private void addFallbackWarning(
            List<String> warnings) {

        if (!warnings.contains(FALLBACK_WARNING)) {

            warnings.add(FALLBACK_WARNING);
        }
    }

 // 분석 결과 수정 화면에서 사용할 카테고리 목록
    public List<CategoryAssignment> getReviewCategories(
            Long userId) {

        return aiCategoryMapper
                .findAvailableCategories(userId)

                .stream()

                .map(category ->
                    new CategoryAssignment(

                        category.categoryId(),

                        category.parentName(),

                        category.categoryName(),

                        category.spendingType()
                    )
                )

                .toList();
    }
}
