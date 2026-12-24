package com.ssafy.sobok.dto;

import com.ssafy.sobok.domain.SourceType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class ExpenseAnalysisDtos {

    // Model returns original currency amounts; only the server applies exchange rates.
    public record RawItem(String itemName, BigDecimal quantity, BigDecimal unitPrice,
            BigDecimal itemAmount, Long categoryId) {}
    public record RawCardTransaction(
            @com.fasterxml.jackson.annotation.JsonAlias("c") String currency,
            @com.fasterxml.jackson.annotation.JsonAlias("m") String merchantName,
            @com.fasterxml.jackson.annotation.JsonAlias("d") String spentAt,
            @com.fasterxml.jackson.annotation.JsonAlias("a") BigDecimal totalAmount,
            @com.fasterxml.jackson.annotation.JsonAlias("f") Confidence confidence,
            @com.fasterxml.jackson.annotation.JsonAlias("k") Long categoryId) {}
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties({"currencyEvidence", "w"})
    public record RawExtraction(@com.fasterxml.jackson.annotation.JsonAlias("s") Boolean supportedDocument,
            @com.fasterxml.jackson.annotation.JsonAlias("n") Integer documentCount,
            @com.fasterxml.jackson.annotation.JsonAlias("e") Boolean englishReceipt,
            @com.fasterxml.jackson.annotation.JsonAlias("c") String currency, String merchantName,
            String spentAt, BigDecimal totalAmount, Confidence confidence,
            Boolean itemsComplete, List<RawItem> items, Long categoryId,
            @com.fasterxml.jackson.annotation.JsonAlias("b") Boolean cardStatement, @com.fasterxml.jackson.annotation.JsonAlias("v") Boolean transactionsComplete,
            @com.fasterxml.jackson.annotation.JsonAlias("t") List<RawCardTransaction> transactions,
            @com.fasterxml.jackson.annotation.JsonAlias("x") Integer clippedTransactionCount,
            @com.fasterxml.jackson.annotation.JsonAlias("p") Boolean paymentSms,
            @com.fasterxml.jackson.annotation.JsonAlias("i") Integer ignoredMessageCount,
            @com.fasterxml.jackson.annotation.JsonAlias("r") String rejectionReason,
            Boolean totalAmountVisible, String totalAmountText) {}
    public record CardReviewInfo(String partialSpentAt, int clippedTransactionCount, boolean coverageUncertain,
            boolean dateDefaulted, String originalSpentAt, int ignoredMessageCount) {}
    public record CurrencyConversion(String originalCurrency, BigDecimal originalTotalAmount,
            BigDecimal rate,
            @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING,
                    pattern = "yyyy-MM-dd") java.time.LocalDate rateDate, String provider) {}

    private ExpenseAnalysisDtos() {}

    // Swagger 이미지 업로드 요청 명세
    @Schema(description = "지출 이미지 업로드 요청")
    public record ImageValidationRequest(

        @Schema(
            description = "JPG, JPEG, PNG 이미지 파일",
            type = "string",
            format = "binary",
            requiredMode = Schema.RequiredMode.REQUIRED
        )
        String image,

        @Schema(
            description = "이미지 등록 방식",
            allowableValues = {
                "RECEIPT", "CARD", "SMS"
            },
            example = "RECEIPT",
            requiredMode = Schema.RequiredMode.REQUIRED
        )
        String sourceType

    ) {}

    // 이미지 검증 응답
    @Schema(description = "이미지 업로드 및 검증 결과")
    public record ImageValidationResponse(

        @Schema(
            description = "업로드한 파일명",
            example = "receipt.jpg"
        )
        String fileName,

        @Schema(
            description = "검증된 이미지 MIME Type",
            example = "image/jpeg"
        )
        String contentType,

        @Schema(
            description = "파일 크기 (Byte)",
            example = "248532"
        )
        long size,

        @Schema(
            description = "이미지 가로 픽셀 수",
            example = "1080"
        )
        int width,

        @Schema(
            description = "이미지 세로 픽셀 수",
            example = "1920"
        )
        int height,

        @Schema(
            description = "이미지 등록 방식",
            example = "RECEIPT"
        )
        SourceType sourceType

    ) {}
    
 // AI 이미지 인식 수준
    public enum Confidence {
        HIGH,
        MEDIUM,
        LOW
    }


    // AI가 추출한 개별 상품 정보
    @Schema(description = "AI가 추출한 상품 정보")
 // GPT가 추출한 개별 상품 정보
    public record ExtractedItem(

            String itemName,

            BigDecimal quantity,

            Long unitPrice,

            Long itemAmount,

            Long categoryId

    ) {}


 // GPT가 직접 반환하는 JSON 구조
    public record AiExtraction(

            Boolean supportedDocument,

            String merchantName,

            LocalDateTime spentAt,

            Long totalAmount,

            Confidence confidence,

            Boolean itemsComplete,

            List<ExtractedItem> items,

            Long categoryId,

            CurrencyConversion currencyConversion,

            CardReviewInfo cardReviewInfo

    ) {}
    
 // 서버에서 검증한 카테고리 정보
    @Schema(description = "자동 분류된 카테고리 정보")
    public record CategoryAssignment(

            Long categoryId,

            String parentName,

            String categoryName,

            String spendingType

    ) {}


    // 카테고리 분류까지 완료한 상품 정보
    @Schema(description = "카테고리 분류가 완료된 상품")
    public record ClassifiedItem(

            String itemName,

            BigDecimal quantity,

            Long unitPrice,

            Long itemAmount,

            CategoryAssignment category

    ) {}


    // 서버 검증 후 클라이언트에 전달하는 응답
    @Schema(description = "지출 이미지 AI 분석 결과")
    public record ExpenseAnalysisResponse(

            SourceType sourceType,

            String merchantName,

            @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING,
                    pattern = "yyyy-MM-dd'T'HH:mm:ss")
            LocalDateTime spentAt,

            Long totalAmount,

            Confidence confidence,

            Boolean itemsComplete,

            List<ClassifiedItem> items,

            List<String> warnings,

            CategoryAssignment category,

            CurrencyConversion currencyConversion,

            List<ExpenseAnalysisResponse> transactions,

            CardReviewInfo cardReviewInfo

    ) {}
    
 // AI 사용 가능 상태 조회 응답
    @Schema(description = "AI 이미지 분석 사용 가능 상태")
    public record AiStatusResponse(

            boolean available,

            String code,

            String message

    ) {}
    
    
}
