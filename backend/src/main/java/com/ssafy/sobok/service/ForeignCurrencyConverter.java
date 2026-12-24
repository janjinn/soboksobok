package com.ssafy.sobok.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.*;
import com.ssafy.sobok.exception.ApiException;

/** Historical name retained; now normalizes KRW only and never fetches exchange rates. */
@Component
public class ForeignCurrencyConverter {
    public static final String WON_IMAGE_GUIDE = "글자가 선명하고 가려지지 않은 온전한 원화 단위 사진을 업로드해주세요.";

    public void requireKrwEvidence(String evidence) {
        // Require a copied currency marker; language, issuer and guessed ISO code are insufficient.
        if (evidence == null || !java.util.regex.Pattern.compile("(?:₩|(?i:KRW)|원)").matcher(evidence).find()) {
            requireKrw(null);
        }
    }

    public void requireKrw(String currency) {
        String code = currency == null ? "" : currency.trim().toUpperCase(Locale.ROOT);
        if (!"KRW".equals(code)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    code.isEmpty() || "UNKNOWN".equals(code) ? "CURRENCY_UNCERTAIN" : "UNSUPPORTED_CURRENCY",
                    (code.isEmpty() || "UNKNOWN".equals(code)
                            ? "거래 금액의 통화를 확인할 수 없습니다. "
                            : switch (code) {
                                case "USD", "US$" -> "달러(USD)로 표시된 거래는 지원하지 않습니다. ";
                                case "EUR", "€" -> "유로(EUR)로 표시된 거래는 지원하지 않습니다. ";
                                case "JPY" -> "엔화(JPY)로 표시된 거래는 지원하지 않습니다. ";
                                case "MIXED" -> "원화와 외화가 섞인 거래 이미지는 지원하지 않습니다. ";
                                default -> "외화로 표시된 거래는 지원하지 않습니다. ";
                            }) + WON_IMAGE_GUIDE);
        }
    }

    public void rejectExplicitForeignEvidence(String currency) {
        String code = currency == null ? "" : currency.trim().toUpperCase(Locale.ROOT);
        if (!code.isEmpty() && !"KRW".equals(code) && !"UNKNOWN".equals(code) && !"?".equals(code)) requireKrw(code);
    }

    public AiExtraction convert(RawExtraction raw) {
        requireKrw(raw.currency());
        var date = PrintedPaymentDate.parse(raw.spentAt());
        var items = new ArrayList<ExtractedItem>();
        boolean invalidItemMoney = false;
        if (raw.items() != null) for (RawItem item : raw.items()) {
            if (item == null) { items.add(null); continue; }
            Long unitPrice = reviewMoney(item.unitPrice(), true);
            Long itemAmount = reviewMoney(item.itemAmount(), true);
            if (itemAmount != null && itemAmount < 0 && unitPrice != null) unitPrice = -Math.abs(unitPrice);
            invalidItemMoney |= (item.unitPrice() != null && unitPrice == null)
                    || (item.itemAmount() != null && itemAmount == null);
            items.add(new ExtractedItem(item.itemName(), item.quantity(), unitPrice, itemAmount, item.categoryId()));
        }
        CardReviewInfo review = date.defaulted() || positive(raw.clippedTransactionCount()) || positive(raw.ignoredMessageCount())
                ? new CardReviewInfo(date.partial(), value(raw.clippedTransactionCount()), false,
                        date.defaulted(), date.defaulted() ? date.original() : null, value(raw.ignoredMessageCount())) : null;
        return new AiExtraction(raw.supportedDocument(), raw.merchantName(), date.complete(), money(raw.totalAmount()),
                invalidItemMoney && raw.confidence() != Confidence.LOW ? Confidence.MEDIUM : raw.confidence(),
                invalidItemMoney ? Boolean.FALSE : raw.itemsComplete(), items, raw.categoryId(), null, review);
    }

    private static int value(Integer count) { return count == null ? 0 : count; }
    private static boolean positive(Integer count) { return value(count) > 0; }
    // A malformed product field must not discard the other recognized receipt fields.
    // Preserve signed discount amounts; prices remain nonnegative.
    private Long reviewMoney(BigDecimal amount, boolean signed) {
        if (amount == null || (!signed && amount.signum() < 0)) return null;
        try { return amount.longValueExact(); }
        catch (ArithmeticException ex) { return null; }
    }
    private Long money(BigDecimal amount) {
        if (amount == null) return null;
        try {
            if (amount.signum() < 0) throw new ArithmeticException();
            return amount.longValueExact();
        } catch (ArithmeticException ex) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_CURRENCY_AMOUNT", "원화 금액은 0 이상의 정수로 입력해주세요.");
        }
    }
}
