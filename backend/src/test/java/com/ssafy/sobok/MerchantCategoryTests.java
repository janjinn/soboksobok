package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.sobok.dto.AnalysisCategory;
import com.ssafy.sobok.mapper.AiCategoryMapper;
import com.ssafy.sobok.service.AiCategoryService;

class MerchantCategoryTests {
    private final AiCategoryService service = new AiCategoryService(mock(AiCategoryMapper.class), new ObjectMapper());
    private final AnalysisCategory fallback = new AnalysisCategory(99L, "기타", "분류되지 않은 지출", "VARIABLE", true);
    private AiCategoryService.Catalog catalog() {
        var rows = List.of(fallback,
                new AnalysisCategory(13L, "식비", "카페·음료", "VARIABLE", false),
                new AnalysisCategory(11L, "식비", "배달", "VARIABLE", false),
                new AnalysisCategory(12L, "식비", "장보기", "FIXED", false),
                new AnalysisCategory(21L, "쇼핑", "기타 쇼핑", "VARIABLE", false),
                new AnalysisCategory(31L, "건강", "약국", "VARIABLE", false));
        return new AiCategoryService.Catalog(rows.stream().collect(Collectors.toMap(AnalysisCategory::categoryId, c -> c)), fallback, "");
    }
    @Test void hollysCorrectsBothMissingAndWrongModelCategoryWithoutChangingMerchantData() {
        for (String name : List.of("할리스커피", "(주) 할리스 커피 강남점", "HOLLYS COFFEE")) {
            for (Long modelId : new Long[] {null, 11L, 999L}) {
                var warnings = new ArrayList<String>();
                var result = service.resolveMerchant(catalog(), name, modelId, warnings);
                assertEquals(13L, result.categoryId());
                assertEquals("식비", result.parentName());
                assertEquals("카페·음료", result.categoryName());
                assertFalse(warnings.isEmpty());
            }
        }
    }
    @Test void deliveryPrecedesBroadMarketplaceAndOtherClearIndustriesMatchCatalog() {
        var expected = Map.of("쿠팡이츠", 11L, "쿠팡", 21L, "11번가-SK PAY", 21L,
                "씨유 강남점", 12L, "롯데쇼핑(주)롯데마트", 12L, "한강약국", 31L);
        expected.forEach((name, id) -> assertEquals(id,
                service.resolveMerchant(catalog(), name, 99L, new ArrayList<>()).categoryId()));
    }
    @Test void categoryIdsAndUserSpendingPreferenceComeFromAvailableCatalog() {
        var own = new AnalysisCategory(789L, "식비", "카페음료", "FIXED", false);
        var catalog = new AiCategoryService.Catalog(Map.of(789L, own, 99L, fallback), fallback, "");
        var result = service.resolveMerchant(catalog, "할리스커피", null, new ArrayList<>());
        assertEquals(789L, result.categoryId());
        assertEquals("FIXED", result.spendingType());
    }
    @Test void missingIndustryCategoryDoesNotInventAnIdOrCreateACategory() {
        var shopping = catalog().categories().get(21L);
        var catalog = new AiCategoryService.Catalog(Map.of(21L, shopping, 99L, fallback), fallback, "");
        var warnings = new ArrayList<String>();
        assertEquals(21L, service.resolveMerchant(catalog, "할리스커피", 21L, warnings).categoryId());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("카테고리가 없어")));
        assertEquals(99L, service.resolveMerchant(catalog, "할리스커피", 123456L, new ArrayList<>()).categoryId());
    }
    @Test void unknownMerchantsAndPaymentProcessorsRequireReviewAndDoNotForceAnIndustry() {
        for (String name : new String[] {"카카오페이", "네이버페이", "알수없는상호", null}) {
            var warnings = new ArrayList<String>();
            assertEquals(99L, service.resolveMerchant(catalog(), name, null, warnings).categoryId());
            assertFalse(warnings.isEmpty());
            assertEquals(21L, service.resolveMerchant(catalog(), name, 21L, new ArrayList<>()).categoryId());
        }
    }
    @Test void anAlreadyCorrectModelCategoryIsKeptWithoutCorrectionWarning() {
        var warnings = new ArrayList<String>();
        assertEquals(13L, service.resolveMerchant(catalog(), "할리스커피", 13L, warnings).categoryId());
        assertTrue(warnings.isEmpty());
    }
}
