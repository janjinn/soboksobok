package com.ssafy.sobok.dto;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public final class ExpenseDtos {
    private ExpenseDtos() {}

    // Jackson 기본 변환으로 소수 ID가 다른 행의 정수 ID로 잘리는 것을 막는다.
    public static class IntegerIdDeserializer extends JsonDeserializer<Long> {
        @Override
        public Long deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
                return context.reportInputMismatch(Long.class, "ID는 정수여야 합니다.");
            }
            return parser.getLongValue();
        }
    }

    // 분석 응답의 category 중 저장에 필요한 두 값만 받는다. 이름과 소유자는 신뢰하지 않는다.
    public record Category(
            @NotNull @Positive @JsonDeserialize(using = IntegerIdDeserializer.class) Long categoryId,
            @NotNull @Pattern(regexp = "FIXED|VARIABLE") String spendingType) {}

    public record Item(
            @NotBlank @Size(max = 200) String itemName,
            @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal quantity,
            @NotNull @Digits(integer = 15, fraction = 0) BigDecimal unitPrice,
            @NotNull @Digits(integer = 15, fraction = 0) BigDecimal itemAmount,
            @NotNull @Valid Category category) {}

    // 거래 유형을 생략하던 수기·AI 결제 요청도 그대로 받는다.
    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY,
            property = "transactionType", visible = true, defaultImpl = CreateRequest.class)
    @JsonSubTypes({
        @JsonSubTypes.Type(value = CreateRequest.class, name = "PAYMENT"),
        @JsonSubTypes.Type(value = Adjustment.class, names = {"REFUND", "CANCEL"})
    })
    @Schema(oneOf = {CreateRequest.class, Adjustment.class})
    public sealed interface Registration permits CreateRequest, Adjustment {}

    public record CreateRequest(
            @NotNull @Pattern(regexp = "RECEIPT|CARD|SMS|MANUAL") String sourceType,
            @Pattern(regexp = "PAYMENT", message = "일반 결제만 등록할 수 있어요.") String transactionType,
            @Schema(description = "사용자가 최종 입력을 확인한 경우에만 true")
            @AssertTrue(message = "지출 내용을 확인한 후 저장해주세요.") boolean confirmed,
            @NotBlank @Size(max = 150) String merchantName,
            @NotNull @JsonFormat(pattern = "uuuu-MM-dd'T'HH:mm:ss", lenient = OptBoolean.FALSE)
            LocalDateTime spentAt,
            @NotNull @Positive @Digits(integer = 15, fraction = 0) BigDecimal totalAmount,
            @Schema(description = "상품이 없을 때만 필수") @Valid Category category,
            @Size(max = 200) List<@NotNull @Valid Item> items) implements Registration {
        public CreateRequest {
            if (items == null) items = List.of();
        }
    }

    public record Created(long expenseId, int itemCount) {}

    public record Summary(long expenseId, String merchantName, LocalDateTime spentAt, long totalAmount,
                          String sourceType, String transactionType, String categoryName, String spendingType,
                          int itemCount, int fixedCount, long fixedItemAmount, Long categoryId,
                          Long originalExpenseId, long adjustedAmount, boolean cancelled, LocalDateTime createdAt) {}

    public record ItemDetail(long itemId, String itemName, BigDecimal quantity, long unitPrice,
                             long itemAmount, String categoryName, String spendingType, Long categoryId,
                             long adjustedAmount) {}

    public record RefundItem(@NotNull @Positive Long itemId,
                             @NotNull @Positive @Digits(integer = 15, fraction = 0) BigDecimal amount) {}

    public record Adjustment(@NotNull @Pattern(regexp = "REFUND|CANCEL") String transactionType,
                             @NotNull @Positive @JsonDeserialize(using = IntegerIdDeserializer.class) Long originalExpenseId,
                             LocalDate date,
                             @NotNull @Positive @Digits(integer = 15, fraction = 0) BigDecimal amount,
                             @NotNull @Positive @Digits(integer = 15, fraction = 0) BigDecimal expectedRemaining,
                             @NotNull @Size(max = 200) List<@NotNull @Valid RefundItem> items) implements Registration {}

    public record AdjustmentEntry(long expenseId, String transactionType, LocalDate date, long amount) {}

    public record Detail(Summary expense, List<ItemDetail> items, List<AdjustmentEntry> adjustments) {}
}
