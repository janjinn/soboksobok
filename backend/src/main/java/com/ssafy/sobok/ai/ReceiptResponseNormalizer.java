package com.ssafy.sobok.ai;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.*;
import com.ssafy.sobok.exception.ApiException;

/** Repairs a misplaced single-payment envelope without merging distinct payments. */
final class ReceiptResponseNormalizer {
    private ReceiptResponseNormalizer() {}

    static RawExtraction normalize(RawExtraction raw) {
        var rows = raw.transactions();
        if (rows == null || rows.isEmpty()) return raw;
        var first = rows.get(0);
        if (first == null || Boolean.TRUE.equals(raw.cardStatement()) || Boolean.TRUE.equals(raw.paymentSms())) throw ambiguous();
        // Multiple entries are removable only when they repeat a payment already identified at the root.
        if (rows.size() > 1 && (raw.totalAmount() == null || blank(raw.merchantName()) || blank(raw.spentAt())
                || first.totalAmount() == null || blank(first.merchantName()) || blank(first.spentAt()))) throw ambiguous();
        for (var row : rows) {
            if (row == null || !compatible(raw.currency(), row.currency())
                    || !compatible(raw.merchantName(), row.merchantName())
                    || !compatible(raw.spentAt(), row.spentAt())
                    || !compatible(raw.totalAmount(), row.totalAmount())
                    || (rows.size() > 1 && (!same(first.merchantName(), row.merchantName())
                        || !same(first.spentAt(), row.spentAt())
                        || !compatible(first.currency(), row.currency())
                        || row.totalAmount() == null || first.totalAmount().compareTo(row.totalAmount()) != 0))) throw ambiguous();
        }
        return new RawExtraction(raw.supportedDocument(), raw.documentCount(), raw.englishReceipt(),
                choose(raw.currency(), first.currency()), choose(raw.merchantName(), first.merchantName()),
                choose(raw.spentAt(), first.spentAt()), raw.totalAmount() == null ? first.totalAmount() : raw.totalAmount(),
                raw.confidence() == Confidence.LOW ? Confidence.LOW : Confidence.MEDIUM,
                raw.itemsComplete(), raw.items(), raw.categoryId(), false, null, List.of(),
                raw.clippedTransactionCount(), false, raw.ignoredMessageCount(), raw.rejectionReason(),
                raw.totalAmountVisible(), raw.totalAmountText());
    }

    static RawExtraction requirePrintedTotal(RawExtraction raw) {
        boolean verified = false;
        if (Boolean.TRUE.equals(raw.totalAmountVisible()) && raw.totalAmountText() != null && raw.totalAmount() != null) {
            String printed = raw.totalAmountText().replaceAll("[\\s,₩원]", "");
            // Dot-separated thousands are used by some domestic POS printers.
            // Only full 3-digit groups are separators; never turn 49.54 or 628.00 into won.
            if (printed.matches("[1-9][0-9]{0,2}(?:\\.[0-9]{3})+")) printed = printed.replace(".", "");
            if (printed.matches("[0-9]+")) {
                verified = new BigDecimal(printed).compareTo(raw.totalAmount()) == 0;
            }
        }
        if (verified) return raw;
        // Never replace an absent printed payment total with a sum or a nested model guess.
        return new RawExtraction(raw.supportedDocument(), raw.documentCount(), raw.englishReceipt(),
                raw.currency(), raw.merchantName(), raw.spentAt(), null,
                raw.confidence() == Confidence.LOW ? Confidence.LOW : Confidence.MEDIUM,
                raw.itemsComplete(), raw.items(), raw.categoryId(), raw.cardStatement(), raw.transactionsComplete(),
                raw.transactions(), raw.clippedTransactionCount(), raw.paymentSms(), raw.ignoredMessageCount(),
                raw.rejectionReason(), false, null);
    }

    private static boolean blank(String value) { return value == null || value.isBlank(); }
    private static String choose(String root, String nested) { return blank(root) ? nested : root; }
    private static boolean same(String a, String b) { return !blank(a) && !blank(b) && a.trim().equals(b.trim()); }
    private static boolean compatible(String a, String b) { return blank(a) || blank(b) || same(a, b); }
    private static boolean compatible(BigDecimal a, BigDecimal b) { return a == null || b == null || a.compareTo(b) == 0; }
    private static ApiException ambiguous() {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "RECEIPT_PAYMENT_AMBIGUOUS",
                "단일 영수증의 결제 정보를 구분하지 못했습니다. 서로 다른 결제 정보가 포함되어 있어 합치지 않았습니다. 영수증 한 장이 온전히 보이도록 다시 올리거나 직접 입력해주세요.");
    }
}
