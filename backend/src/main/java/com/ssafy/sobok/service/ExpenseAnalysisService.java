package com.ssafy.sobok.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.ssafy.sobok.ai.ExpenseAiClient;
import com.ssafy.sobok.domain.SourceType;

import com.ssafy.sobok.dto.ExpenseAnalysisDtos.AiExtraction;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.Confidence;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.ExtractedItem;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.ExpenseAnalysisResponse;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.ImageValidationResponse;

import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.util.ImageValidator;
import com.ssafy.sobok.util.ImageValidator.ValidatedImage;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.AiStatusResponse;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.AiStatusResponse;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.CategoryAssignment;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.ClassifiedItem;

import com.ssafy.sobok.service.AiCategoryService.Catalog;

import com.ssafy.sobok.dto.ExpenseAnalysisDtos.AiExtraction;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.Confidence;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.ExpenseAnalysisResponse;


@Service
public class ExpenseAnalysisService {

    private final ImageValidator imageValidator;
    private final ExpenseAiClient expenseAiClient;
    private final AiCategoryService aiCategoryService;
    private final RecognitionConfidenceEvaluator confidenceEvaluator;
    
    // 생성자 주입
    public ExpenseAnalysisService(

            ImageValidator imageValidator,

            ExpenseAiClient expenseAiClient,

            AiCategoryService aiCategoryService,
            
            RecognitionConfidenceEvaluator confidenceEvaluator

    ) {

        this.imageValidator = imageValidator;

        this.expenseAiClient = expenseAiClient;

        this.aiCategoryService = aiCategoryService;
        
        this.confidenceEvaluator = confidenceEvaluator;
    }
    
 // AI 이미지 분석 사용 가능 상태 조회
    public AiStatusResponse getAiStatus() {

        return expenseAiClient.getAiStatus();
    }


    // ==========================================
    // 기존 F101, F102 이미지 업로드 및 검증
    // ==========================================

    public ImageValidationResponse validateImage(
            MultipartFile image,
            String sourceType) {

        SourceType validatedSourceType =
                validateSourceType(sourceType);

        ValidatedImage result =
                imageValidator.validate(image);

        return new ImageValidationResponse(

                result.fileName(),
                result.contentType(),
                result.size(),
                result.width(),
                result.height(),
                validatedSourceType
        );
    }


    // ==========================================
    // 신규 F103, F104, F105 AI 이미지 분석
    // ==========================================

    public ExpenseAnalysisResponse analyzeImage(

            MultipartFile image,

            String sourceType,

            Long userId

    ) {

        // 1. 이미지 등록 방식 검증
        SourceType validatedSourceType =
                validateSourceType(sourceType);


        // 2. 이미지 파일 유효성 검증
        ValidatedImage validatedImage =
                imageValidator.validate(image);


        // 3. GMS 사용 가능 상태 확인
        AiStatusResponse aiStatus =
                expenseAiClient.getAiStatus();

        if (!aiStatus.available()) {

            throw new ApiException(

                    HttpStatus.SERVICE_UNAVAILABLE,

                    aiStatus.code(),

                    aiStatus.message()
            );
        }


        // 4. 로그인 사용자의 카테고리 목록 조회
        Catalog catalog =
                aiCategoryService.loadCatalog(userId);


        // 5. 이미지 분석 + 카테고리 분류 요청
        // GMS API 호출 1회
        List<AiExtraction> extractions =
                expenseAiClient.extract(

                    image,

                    validatedImage.contentType(),

                    validatedSourceType,

                    catalog.prompt()
                );


        List<ExpenseAnalysisResponse> results = new ArrayList<>();
        for (AiExtraction extraction : extractions) {
            var response = validateAnalysisResult(extraction, validatedSourceType, catalog);
            results.add(applyRecognitionConfidence(extraction, String.valueOf(validatedSourceType), response));
        }
        if (results.size() == 1) return results.get(0);
        // No aggregate amount: every card payment must be reviewed and saved separately.
        return new ExpenseAnalysisResponse(validatedSourceType, null, null, null, Confidence.MEDIUM,
                null, List.of(), List.of("거래별로 내용을 확인하고 각각 확정 등록해주세요."),
                null, null, List.copyOf(results),
                new com.ssafy.sobok.dto.ExpenseAnalysisDtos.CardReviewInfo(null,
                        extractions.stream().filter(e -> e.cardReviewInfo() != null)
                                .mapToInt(e -> e.cardReviewInfo().clippedTransactionCount()).max().orElse(0),
                        extractions.stream().anyMatch(e -> e.cardReviewInfo() != null && e.cardReviewInfo().coverageUncertain()), false, null,
                        extractions.stream().filter(e -> e.cardReviewInfo() != null)
                                .mapToInt(e -> e.cardReviewInfo().ignoredMessageCount()).max().orElse(0)));
    }


    // ==========================================
    // GPT 이미지 분석 결과 검증
    // ==========================================

    private ExpenseAnalysisResponse validateAnalysisResult(
            AiExtraction result,
            SourceType sourceType,
            Catalog catalog) {

        List<String> warnings = new ArrayList<>();
        if (result.cardReviewInfo() != null && result.cardReviewInfo().coverageUncertain()) {
            warnings.add("전체 거래가 인식되었는지 확인하지 못했습니다. 인식된 거래를 원본 전체와 비교하고 누락 여부를 확인한 뒤 저장해주세요.");
        }
        if (result.cardReviewInfo() != null && result.cardReviewInfo().dateDefaulted()) {
            warnings.add("인식한 날짜·시간을 보존하고 누락되거나 유효하지 않은 부분을 현재 날짜·시간 기준으로 보완했습니다. 실제 결제 일시와 비교해주세요.");
        }

        // GPT가 제공한 인식 수준
        Confidence confidence =
                result.confidence() == null
                    ? Confidence.LOW
                    : result.confidence();

        // 1. 상호명 검증
        if (result.merchantName() == null
                || result.merchantName().isBlank()) {

            warnings.add("상호명을 확인해주세요.");

            confidence = Confidence.LOW;
        }

        // 2. 거래 일시 검증
        if (result.spentAt() == null) {

            warnings.add("결제 일시를 확인해주세요.");

            confidence = Confidence.LOW;
        }

        // 3. 총 결제 금액 검증
        if (result.totalAmount() == null
                || result.totalAmount() < 0) {

            warnings.add(sourceType == SourceType.RECEIPT
                    ? "사진에서 총 결제액을 확인하지 못했습니다. 상품 합계는 참고용이며, 실제 결제액을 입력해주세요."
                    : "총 결제 금액을 확인해주세요.");

            confidence = Confidence.LOW;
        }

        // 기본 상품 목록
        List<ExtractedItem> items = List.of();

        // 카드·문자에서는 상품 추출 완료 여부가 필요 없음
        Boolean itemsComplete = null;


        // 4. 영수증 상품 정보 검증
        if (sourceType == SourceType.RECEIPT) {

            List<ExtractedItem> rawItems =
                    result.items() == null
                        ? List.of()
                        : result.items();

            // null 상품 제거 및 검수·저장 한도와 동일한 최대 200개 제한
            items = rawItems.stream()
                    .filter(Objects::nonNull)
                    .limit(200)
                    .toList();

            boolean complete =
                    Boolean.TRUE.equals(
                        result.itemsComplete()
                    )
                    && rawItems.size() == items.size()
                    && !items.isEmpty();

            // 상품별 필수 정보 검사
            boolean validItems = true;

            for (ExtractedItem item : items) {

                if (!isValidItem(item)) {

                    validItems = false;

                    break;
                }
            }

            itemsComplete = complete && validItems;

            if (!complete) {

                warnings.add(
                    "일부 상품이 누락되었거나 "
                    + "상품 전체를 인식하지 못했습니다."
                );
            }

            if (!validItems) {

                warnings.add(
                    "상품명, 수량, 단가 또는 상품 금액을 "
                    + "확인해주세요. 할인·쿠폰은 실제 상품 결제 금액에 음수로 입력할 수 있습니다."
                );
            }

            // 모든 상품이 정상 추출되었을 때만 합계 비교
            if (itemsComplete
                    && result.totalAmount() != null
                    && result.totalAmount() >= 0) {

                validateItemTotal(
                        items,
                        result.totalAmount(),
                        warnings
                );
            }
        }
        
     // ==========================================
     // 추가: 거래 및 상품 카테고리 자동 분류
     // ==========================================

     // 거래 단위 카테고리
     CategoryAssignment transactionCategory = null;

     // 상품 단위 분류 결과
     List<ClassifiedItem> classifiedItems =
             new ArrayList<>();


     // 영수증에 상품 정보가 존재하는 경우
     if (sourceType == SourceType.RECEIPT
             && !items.isEmpty()) {

         for (ExtractedItem item : items) {

             // 상품별 카테고리 ID 검증 및 소비 유형 적용
             CategoryAssignment category =
                     aiCategoryService.resolveItem(catalog, item.categoryId(), item.itemAmount(), warnings);

             // 검증된 상품 응답 생성
             classifiedItems.add(

                 new ClassifiedItem(

                     item.itemName(),

                     item.quantity(),

                     item.itemAmount() != null && item.itemAmount() < 0 && item.unitPrice() != null ? Long.valueOf(-Math.abs(item.unitPrice())) : item.unitPrice(),

                     item.itemAmount(),

                     category
                 )
             );
         }

     } else {

         // 카드 내역, 결제 문자 또는 상품 없는 영수증
         transactionCategory = sourceType == SourceType.CARD || sourceType == SourceType.SMS
                 ? aiCategoryService.resolveMerchant(catalog, result.merchantName(), result.categoryId(), warnings)
                 : aiCategoryService.resolve(catalog, result.categoryId(), warnings);
     }

        // 5. 검증 결과에 따라 인식 수준 하향 조정
        if (!warnings.isEmpty()
                && confidence == Confidence.HIGH) {

            confidence = Confidence.MEDIUM;
        }

        if (confidence == Confidence.LOW) {

            warnings.add(
                "이미지를 다시 촬영하거나 "
                + "수기 입력을 이용해주세요."
            );
        }

        if (confidence == Confidence.MEDIUM
                && warnings.isEmpty()) {

            warnings.add(
                "일부 정보가 불확실합니다. "
                + "원본 이미지와 비교해주세요."
            );
        }


        // 6. 최종 응답 생성
        return new ExpenseAnalysisResponse(

                sourceType,

                result.merchantName(),

                result.spentAt(),

                result.totalAmount(),

                confidence,

                itemsComplete,

                List.copyOf(classifiedItems),

                List.copyOf(warnings),

                transactionCategory,
                result.currencyConversion(),
                List.of(),
                result.cardReviewInfo()
        );
    }


    // 상품별 유효성 검증
    private boolean isValidItem(ExtractedItem item) {

        return item.itemName() != null

                && !item.itemName().isBlank()

                && item.quantity() != null

                && item.quantity().signum() > 0

                && item.unitPrice() != null


                && item.itemAmount() != null;
    }


    // 상품 금액의 합계 검증
    private void validateItemTotal(
            List<ExtractedItem> items,
            Long totalAmount,
            List<String> warnings) {

        BigDecimal itemTotal = items.stream()

                .map(item ->
                    BigDecimal.valueOf(item.itemAmount())
                )

                .reduce(
                    BigDecimal.ZERO,
                    BigDecimal::add
                );

        BigDecimal paymentTotal =
                BigDecimal.valueOf(totalAmount);

        if (itemTotal.compareTo(paymentTotal) != 0) {

            warnings.add(
                "상품별 금액 합계와 실제 결제 금액이 "
                + "일치하지 않습니다. "
                + "할인 또는 기타 금액을 확인해주세요."
            );
        }
    }


    // ==========================================
    // 기존 이미지 등록 방식 검증
    // ==========================================

    private SourceType validateSourceType(
            String sourceType) {

        SourceType type;

        try {

            type = SourceType.valueOf(sourceType);

        } catch (IllegalArgumentException
                | NullPointerException e) {

            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_SOURCE_TYPE",
                    "올바른 이미지 등록 방식을 선택해주세요."
            );
        }

        if (type == SourceType.MANUAL) {

            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_SOURCE_TYPE",
                    "수기 입력은 이미지 업로드를 지원하지 않습니다."
            );
        }

        return type;
    }
    
 // 사용자 검수 화면용 카테고리 목록 조회
    public List<CategoryAssignment> getReviewCategories(
            Long userId) {

        return aiCategoryService.getReviewCategories(
                userId
        );
    }
    

private ExpenseAnalysisResponse applyRecognitionConfidence(
        AiExtraction extraction,
        String sourceType,
        ExpenseAnalysisResponse response
) {

    // 1. GPT가 추출한 상품정보를 검증 전용 객체로 변환
    List<RecognitionConfidenceEvaluator.ItemInput> items =
            new ArrayList<>();

    if (extraction.items() != null) {

        for (var item : extraction.items()) {

            if (item == null) {
                items.add(null);
                continue;
            }

            items.add(
                    new RecognitionConfidenceEvaluator.ItemInput(
                            item.itemName(),
                            item.quantity(),
                            item.unitPrice(),
                            item.itemAmount()
                    )
            );
        }
    }

    // 2. 기존 GPT 분석 결과로 평가 입력 생성
    RecognitionConfidenceEvaluator.Input input =
            new RecognitionConfidenceEvaluator.Input(
                    sourceType,
                    extraction.merchantName(),
                    extraction.spentAt(),
                    extraction.totalAmount(),
                    extraction.confidence(),
                    extraction.itemsComplete(),
                    items
            );

    // 3. F103 서버 확신도 평가
    RecognitionConfidenceEvaluator.Evaluation evaluation =
            confidenceEvaluator.evaluate(input);

    // 4. 기존 경고와 서버 평가 경고를 합침
    LinkedHashSet<String> warnings = new LinkedHashSet<>();

    if (response.warnings() != null) {
        warnings.addAll(response.warnings());
    }

    warnings.addAll(evaluation.warnings());

    // 5. 기존 응답 확신도와 서버 확신도 중 낮은 값 적용
    Confidence finalConfidence =
            RecognitionConfidenceEvaluator.lower(
                    response.confidence(),
                    evaluation.confidence()
            );

    // 기존 분류 과정에서 경고가 있었다면
    // HIGH 판정을 유지하지 않도록 처리
    if (!warnings.isEmpty()) {

        finalConfidence =
                RecognitionConfidenceEvaluator.lower(
                        finalConfidence,
                        Confidence.MEDIUM
                );
    }

    // 6. 거래 및 상품 정보는 유지하고
    //    최종 확신도와 경고 메시지만 반영
    return new ExpenseAnalysisResponse(
            response.sourceType(),
            response.merchantName(),
            response.spentAt(),
            response.totalAmount(),
            finalConfidence,
            response.itemsComplete(),
            response.items(),
            new ArrayList<>(warnings),
            response.category(),
            response.currencyConversion(),
            List.of(),
            response.cardReviewInfo()
    );
}


}
