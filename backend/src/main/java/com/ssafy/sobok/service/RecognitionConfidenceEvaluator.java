
package com.ssafy.sobok.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.time.LocalDateTime;

import org.springframework.stereotype.Component;

import com.ssafy.sobok.dto.ExpenseAnalysisDtos.Confidence;

@Component
public class RecognitionConfidenceEvaluator {

    // 상품 하나의 검증 입력값
    public record ItemInput(
            Object itemName,
            Object quantity,
            Object unitPrice,
            Object itemAmount
    ) {}

    // 거래 및 상품 전체 검증 입력값
    public record Input(
            String sourceType,
            Object merchantName,
            Object spentAt,
            Object totalAmount,
            Object aiConfidence,
            Object itemsComplete,
            List<ItemInput> items
    ) {}

    // 서버의 최종 평가 결과
    public record Evaluation(
            Confidence confidence,
            List<String> warnings
    ) {}

    public Evaluation evaluate(Input input) {

        List<String> warnings = new ArrayList<>();

        if (input == null) {
            return new Evaluation(
                    Confidence.LOW,
                    List.of("이미지 분석 결과가 없습니다.")
            );
        }

        // 1. GPT 자체 확신도 정규화
        Confidence confidence = parseConfidence(
                input.aiConfidence()
        );

        if (input.aiConfidence() == null
                || !isKnownConfidence(input.aiConfidence())) {
            warnings.add(
                    "AI 확신도 정보가 없습니다."
            );
        }

        // 2. 거래 필수값 검증
        if (isBlank(input.merchantName())) {
            confidence = lower(confidence, Confidence.LOW);
            warnings.add(
                    "상호명을 인식하지 못했습니다."
            );
        }

        if (!(input.spentAt() instanceof LocalDateTime)) {
            confidence = lower(confidence, Confidence.LOW);
            warnings.add(
                    "결제 일시를 인식하지 못했습니다."
            );
        }

        BigDecimal totalAmount = toDecimal(
                input.totalAmount()
        );

        if (!isValidMoney(totalAmount, true)) {

            confidence = lower(confidence, Confidence.LOW);
            warnings.add(
                    "유효한 총 결제금액을 인식하지 못했습니다."
            );
        }

        // 3. 이미지 유형 확인
        String sourceType = String.valueOf(
                input.sourceType()
        ).trim().toUpperCase(Locale.ROOT);

        if (!"RECEIPT".equals(sourceType)
                && !"CARD".equals(sourceType)
                && !"SMS".equals(sourceType)) {

            confidence = lower(confidence, Confidence.LOW);
            warnings.add(
                    "이미지 종류를 확인할 수 없습니다."
            );
        }

        // 4. 영수증에서만 상품별 정보 검증
        if ("RECEIPT".equals(sourceType)) {

            List<ItemInput> items = input.items();

            if (items == null || items.isEmpty()) {

                confidence = lower(
                        confidence,
                        Confidence.MEDIUM
                );

                warnings.add(
                        "상품별 정보를 추출하지 못했습니다."
                );

            } else {

                BigDecimal itemSum = BigDecimal.ZERO;
                boolean allAmountsValid = true;

                for (int i = 0; i < items.size(); i++) {

                    ItemInput item = items.get(i);
                    String label = "상품 " + (i + 1);

                    if (item == null) {

                        confidence = lower(
                                confidence,
                                Confidence.MEDIUM
                        );

                        allAmountsValid = false;

                        warnings.add(
                                label + "의 정보가 누락되었습니다."
                        );

                        continue;
                    }

                    // 4-1. 상품명 검증
                    if (isBlank(item.itemName())) {

                        confidence = lower(
                                confidence,
                                Confidence.MEDIUM
                        );

                        warnings.add(
                                label + "의 상품명을 확인해주세요."
                        );
                    }

                    // 4-2. 수량 검증
                    BigDecimal quantity = toDecimal(
                            item.quantity()
                    );

                    if (quantity == null
                            || quantity.signum() <= 0
                            || quantity.scale() > 3
                            || quantity.precision() - quantity.scale() > 9) {

                        confidence = lower(
                                confidence,
                                Confidence.MEDIUM
                        );

                        warnings.add(
                                label + "의 수량을 확인해주세요."
                        );
                    }

                    // 4-3. 단가 검증
                    BigDecimal unitPrice = toDecimal(
                            item.unitPrice()
                    );

                    if (unitPrice == null || unitPrice.stripTrailingZeros().scale() > 0 || unitPrice.abs().compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0) {

                        confidence = lower(
                                confidence,
                                Confidence.MEDIUM
                        );

                        warnings.add(
                                label + "의 단가를 확인해주세요."
                        );
                    }

                    // 4-4. 실제 결제금액 검증
                    BigDecimal itemAmount = toDecimal(
                            item.itemAmount()
                    );

                    if (itemAmount == null || itemAmount.scale() > 0
                            || itemAmount.abs().compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0) {

                        confidence = lower(
                                confidence,
                                Confidence.MEDIUM
                        );

                        allAmountsValid = false;

                        warnings.add(
                                label + "의 결제금액을 확인해주세요."
                        );

                    } else {

                        itemSum = itemSum.add(itemAmount);
                    }
                }

                // 5. 상품 합계와 거래 총액 비교
                if (allAmountsValid
                        && totalAmount != null
                        && totalAmount.signum() > 0
                        && itemSum.compareTo(totalAmount) != 0) {

                    confidence = lower(
                            confidence,
                            Confidence.MEDIUM
                    );

                    warnings.add(
                            "상품 결제금액 합계와 총 결제금액이 "
                            + "일치하지 않습니다. "
                            + "할인, 세금 또는 누락 상품을 확인해주세요."
                    );
                }
            }

            // 6. 상품 추출 완료 여부 확인
            if (!Boolean.TRUE.equals(input.itemsComplete())) {

                confidence = lower(
                        confidence,
                        Confidence.MEDIUM
                );

                warnings.add(
                        "영수증의 일부 상품이 누락되었을 수 있습니다."
                );
            }
        }

        return new Evaluation(
                confidence,
                List.copyOf(warnings)
        );
    }

    // GPT 확신도 처리: enum과 문자열 모두 허용
    private Confidence parseConfidence(Object value) {

        if (value == null) {
            return Confidence.MEDIUM;
        }

        String text = value.toString()
                .trim()
                .toUpperCase(Locale.ROOT);

        return switch (text) {
            case "HIGH" -> Confidence.HIGH;
            case "MEDIUM" -> Confidence.MEDIUM;
            case "LOW" -> Confidence.LOW;
            default -> Confidence.MEDIUM;
        };
    }

    private boolean isKnownConfidence(Object value) {
        if (value == null) {
            return false;
        }
        String text = value.toString().trim().toUpperCase(Locale.ROOT);
        return "HIGH".equals(text) || "MEDIUM".equals(text) || "LOW".equals(text);
    }

    private boolean isValidMoney(BigDecimal value, boolean positive) {
        return value != null
                && (positive ? value.signum() > 0 : value.signum() >= 0)
                && value.scale() <= 0
                && value.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) <= 0;
    }

    // null 및 빈 문자열 검사
    private boolean isBlank(Object value) {
        return value == null
                || value.toString().isBlank();
    }

    // Long, Integer, BigDecimal 등의 숫자를
    // BigDecimal로 통일하여 비교
    private BigDecimal toDecimal(Object value) {

        if (value == null) {
            return null;
        }

        try {
            return new BigDecimal(
                    value.toString().trim()
            );
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    // 확신도를 올리지 않고 필요할 때만 낮춤
    public static Confidence lower(
            Confidence current,
            Confidence limit
    ) {

        if (current == Confidence.LOW
                || limit == Confidence.LOW) {
            return Confidence.LOW;
        }

        if (current == Confidence.MEDIUM
                || limit == Confidence.MEDIUM
                || current == null
                || limit == null) {
            return Confidence.MEDIUM;
        }

        return Confidence.HIGH;
    }
}
