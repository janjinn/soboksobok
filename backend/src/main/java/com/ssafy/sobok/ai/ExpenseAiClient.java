package com.ssafy.sobok.ai;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.ArrayList;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.metadata.Usage;

import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.ResponseFormat;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;

import com.ssafy.sobok.domain.SourceType;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.AiExtraction;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.RawExtraction;
import com.ssafy.sobok.service.ForeignCurrencyConverter;
import com.ssafy.sobok.exception.ApiException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.web.client.RestClientResponseException;

import com.ssafy.sobok.dto.ExpenseAnalysisDtos.AiStatusResponse;

@Component
public class ExpenseAiClient {

    private static final Logger log =
            LoggerFactory.getLogger(ExpenseAiClient.class);

    // 출력 상한이며 실제 사용량은 생성된 토큰만큼 기록된다.
    private final int receiptMaxTokens;
    private final int receiptLongMaxTokens;
    private final int cardMaxTokens;
    private final int simpleMaxTokens;

    private final ChatClient chatClient;
    private final ObjectReader extractionReader;
    private final ObjectMapper json;
    private final String analysisPrompt;
    private final String cardAnalysisPrompt;
    private final String smsAnalysisPrompt;
    private final String smallPrintPrompt;
    private final String middlePrintPrompt;
    private final String longReceiptPrompt;
    private final AiAvailability aiAvailability;
    private final ForeignCurrencyConverter currencyConverter;

    public ExpenseAiClient(ChatClient.Builder builder,ObjectMapper objectMapper,Resource promptResource,
            AiAvailability aiAvailability,ForeignCurrencyConverter currencyConverter,
            int receiptMaxTokens,int cardMaxTokens,int simpleMaxTokens) throws IOException {
        this(builder,objectMapper,promptResource,aiAvailability,currencyConverter,receiptMaxTokens,cardMaxTokens,simpleMaxTokens,2400);
    }

    // 생성자 주입
    @org.springframework.beans.factory.annotation.Autowired
    public ExpenseAiClient(

            ChatClient.Builder builder,

            ObjectMapper objectMapper,

            @Value("classpath:prompts/expense-analysis.txt")
            Resource promptResource,

            AiAvailability aiAvailability,

            ForeignCurrencyConverter currencyConverter,

            @Value("${sobok.ai.receipt-max-tokens:1200}") int receiptMaxTokens,
            @Value("${sobok.ai.card-max-tokens:500}") int cardMaxTokens,
            @Value("${sobok.ai.simple-max-tokens:240}") int simpleMaxTokens,
            @Value("${sobok.ai.receipt-long-max-tokens:2400}") int receiptLongMaxTokens

    ) throws IOException {

        this.chatClient = builder.build();
        this.json = objectMapper;

        this.aiAvailability = aiAvailability;
        this.currencyConverter = currencyConverter;
        if (receiptMaxTokens <= 0 || cardMaxTokens <= 0 || simpleMaxTokens <= 0 || receiptLongMaxTokens <= 0) {
            throw new IllegalArgumentException("AI 출력 토큰 상한은 양수여야 합니다.");
        }
        this.receiptMaxTokens = receiptMaxTokens;
        this.receiptLongMaxTokens = Math.max(receiptMaxTokens,receiptLongMaxTokens);
        this.cardMaxTokens = cardMaxTokens;
        this.simpleMaxTokens = simpleMaxTokens;

        this.extractionReader = objectMapper

                .readerFor(RawExtraction.class)

                .with(
                    DeserializationFeature.FAIL_ON_TRAILING_TOKENS
                )

                .without(
                    DeserializationFeature.ACCEPT_FLOAT_AS_INT
                );

        this.analysisPrompt = promptResource
                .getContentAsString(StandardCharsets.UTF_8);
        this.cardAnalysisPrompt = new org.springframework.core.io.ClassPathResource("prompts/card-analysis.txt")
                .getContentAsString(StandardCharsets.UTF_8);
        this.smsAnalysisPrompt = new org.springframework.core.io.ClassPathResource("prompts/sms-analysis.txt")
                .getContentAsString(StandardCharsets.UTF_8);
        this.smallPrintPrompt = new org.springframework.core.io.ClassPathResource("prompts/receipt-small-print.txt")
                .getContentAsString(StandardCharsets.UTF_8);
        this.middlePrintPrompt = new org.springframework.core.io.ClassPathResource("prompts/receipt-middle-print.txt")
                .getContentAsString(StandardCharsets.UTF_8);
        this.longReceiptPrompt = new org.springframework.core.io.ClassPathResource("prompts/receipt-long.txt")
                .getContentAsString(StandardCharsets.UTF_8);
    }

    // GPT 이미지 분석
    public List<AiExtraction> extract(
            MultipartFile image,
            String contentType,
            SourceType sourceType,
            String categoryPrompt) {
    	
    	// AI 사용 가능 상태인지 확인
        aiAvailability.requireAvailable();

        // 1. 이미지 데이터를 Resource로 변환
        org.springframework.ai.content.Media[] imageViews;
        boolean longReceipt=false;
        boolean middleReceiptFocus=false;
        try {
            byte[] original = convertImage(image).getByteArray();
            if(sourceType == SourceType.CARD || sourceType == SourceType.SMS) {
                imageViews=CardImageViews.prepare(original,contentType);
            } else {
                var prepared=ReceiptImageViews.prepareDetailed(original,contentType,sourceType == SourceType.RECEIPT);
                imageViews=prepared.media();longReceipt=prepared.longReceipt();
                middleReceiptFocus=prepared.middleFocus();
            }
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IMAGE_READ_FAILED", "이미지 파일을 읽을 수 없습니다.");
        }

        // 2. 이미지 종류에 따른 최대 출력 토큰 결정
        int maxTokens = switch (sourceType) {
            case RECEIPT -> longReceipt ? receiptLongMaxTokens : receiptMaxTokens;
            case CARD -> cardMaxTokens;
            default -> simpleMaxTokens;
        };

        // 3. GPT 호출 옵션 설정
        OpenAiChatOptions options =
                OpenAiChatOptions.builder()

                    .temperature(0.0)

                    .maxCompletionTokens(maxTokens)

                    .N(1)

                    .responseFormat(
                        new ResponseFormat(
                            ResponseFormat.Type.JSON_OBJECT,
                            null
                        )
                    )

                    .build();

        String promptForRequest = (switch (sourceType) {
            case CARD -> cardAnalysisPrompt;
            case SMS -> smsAnalysisPrompt;
            default -> analysisPrompt;
        }) + (sourceType == SourceType.RECEIPT && imageViews.length == 4 && !longReceipt
                ? (middleReceiptFocus ? middlePrintPrompt : smallPrintPrompt) : "")
            + (longReceipt ? longReceiptPrompt : "");
        ChatResponse response;

        try {

            // 4. GMS GPT API 호출
            // 이미지 분석 요청당 정확히 한 번 호출
            response = chatClient.prompt()

                    .options(options)

                    .user(user -> user

                            .text(promptForRequest)

                    	    .param(
                    	        "sourceType",
                    	        sourceType.name()
                    	    )

                    	    // 추가: 사용자별 카테고리 목록 전달
                    	    .param(
                    	        "categories",
                    	        categoryPrompt
                    	    )

                            .media(imageViews)
                    	)

                    .call()

                    .chatResponse();

        }  catch (RuntimeException e) {

            // GMS 오류 유형별 처리
            throw handleGmsError(e);
        }

        // 5. 응답과 토큰 사용량 확인
        if (response == null) {
            throw invalidResponse();
        }

        logTokenUsage(response, sourceType);

        if (response.getResult() == null) {
            throw invalidResponse();
        }

        // 6. 출력 토큰 제한 또는 응답 중단 여부 확인
        String finishReason = response.getResult()
                .getMetadata()
                .getFinishReason();

        if ("length".equalsIgnoreCase(finishReason)) {

            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "AI_OUTPUT_LIMIT",
                    "거래 정보가 출력 한도를 초과해 결과가 잘렸습니다. "
                    + "거래가 모두 보이도록 이미지를 나누어 올리거나 직접 입력해주세요."
            );
        }

        if ("content_filter".equalsIgnoreCase(finishReason)) {
            throw invalidResponse();
        }

        // 7. GPT 응답 문자열 가져오기
        String content = response.getResult()
                .getOutput()
                .getText();

        if (content == null || content.isBlank()) {
            throw invalidResponse();
        }

        // 8. JSON → Java DTO 변환
        return parseResponse(content, sourceType);
    }


    // 업로드 이미지를 Spring Resource로 변환
    private ByteArrayResource convertImage(
            MultipartFile image) {

        try {

            return new ByteArrayResource(
                    image.getBytes()
            );

        } catch (IOException e) {

            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "IMAGE_READ_FAILED",
                    "이미지 파일을 읽을 수 없습니다."
            );
        }
    }


    // GPT 응답 JSON을 DTO로 변환
    private List<AiExtraction> parseResponse(String content, SourceType sourceType) {

        try {

            var rawJson = json.readTree(content);
            RawExtraction result =
                    extractionReader.readValue(content);

            if (result == null) {
                throw invalidResponse("EMPTY_JSON_RESULT");
            }

            // Check explicit currency evidence before a contradictory nonpayment/unsupported flag.
            currencyConverter.rejectExplicitForeignEvidence(result.currency());
            if (result.transactions() != null) for (var transaction : result.transactions()) {
                if (transaction != null) currencyConverter.rejectExplicitForeignEvidence(transaction.currency());
            }
            String rejection = result.rejectionReason() == null ? ""
                    : result.rejectionReason().trim().toUpperCase(java.util.Locale.ROOT);
            if ("FOREIGN_CURRENCY".equals(rejection) || "UNSUPPORTED_CURRENCY".equals(rejection)) currencyConverter.requireKrw("FOREIGN");
            if ("CURRENCY_UNCERTAIN".equals(rejection)) currencyConverter.requireKrw(null);
            if ("UNREADABLE".equals(rejection)) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "IMAGE_UNREADABLE",
                        "이미지의 글자나 거래 정보를 선명하게 읽지 못했습니다. " + ForeignCurrencyConverter.WON_IMAGE_GUIDE);
            }
            if ("SOURCE_TYPE_MISMATCH".equals(rejection)) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "SOURCE_TYPE_MISMATCH",
                        "선택한 등록 방식과 이미지 종류가 다릅니다. 영수증·카드 내역·결제 문자 중 이미지에 맞는 유형을 선택해주세요.");
            }

            // Missing classification must not silently become an accepted document.
            if (result.supportedDocument() == null) {
                throw invalidResponse("DOCUMENT_CLASSIFICATION_MISSING");
            }
            if (!result.supportedDocument()) {
                if (sourceType == SourceType.SMS && "NON_PAYMENT_SMS".equals(rejection)
                        && (result.transactions() == null || result.transactions().isEmpty()) && result.totalAmount() == null) {
                    throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "NON_PAYMENT_SMS",
                            "결제 승인 내역을 찾지 못했습니다. 분실 접수 등 안내 문자는 거래로 등록하지 않습니다.");
                }
                if (sourceType == SourceType.SMS && !"UNSUPPORTED_IMAGE".equals(rejection)) {
                    throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "SMS_PAYMENT_UNCONFIRMED",
                            "결제 승인 문자인지 확인하지 못했습니다. 승인 문구·금액·거래 일시가 보이는 이미지를 올려주세요.");
                }
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "UNSUPPORTED_IMAGE", "지원하지 않는 이미지입니다. 거래 정보가 있는 영수증·카드 내역·결제 문자 사진을 업로드해주세요.");
            }
            currencyConverter.requireKrwEvidence(rawJson.path("currencyEvidence").asText(rawJson.path("w").asText("")));
            if (result.currency() != null) currencyConverter.requireKrw(result.currency());
            if ((sourceType == SourceType.CARD && Boolean.TRUE.equals(result.cardStatement()))
                    || (sourceType == SourceType.SMS && Boolean.TRUE.equals(result.paymentSms()))) {
                boolean sms = sourceType == SourceType.SMS;
                if (result.clippedTransactionCount() != null && result.clippedTransactionCount() < 0) throw invalidResponse();
                if (result.ignoredMessageCount() != null && result.ignoredMessageCount() < 0) throw invalidResponse();
                int clipped = result.clippedTransactionCount() == null ? 0 : result.clippedTransactionCount();
                int ignored = sms && result.ignoredMessageCount() != null ? result.ignoredMessageCount() : 0;
                int returned = result.transactions() == null ? 0 : result.transactions().size();
                log.info("AI transaction coverage | source={} | reported={} | returned={} | clipped={} | ignored={} | complete={}",
                        sourceType, result.documentCount(), returned, result.clippedTransactionCount(), ignored, result.transactionsComplete());
                if (returned == 0 && clipped > 0) {
                    throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, sms ? "SMS_NO_COMPLETE_TRANSACTIONS" : "CARD_NO_COMPLETE_TRANSACTIONS",
                            "화면에 온전히 보이는 거래가 없습니다. 잘린 거래 전체가 보이도록 다시 올려주세요.");
                }
                    if (returned == 0) {
                        throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, sms ? "SMS_ANALYSIS_INCOMPLETE" : "CARD_ANALYSIS_INCOMPLETE",
                                "거래 정보를 인식하지 못했습니다. 거래가 보이는 이미지를 다시 올리거나 직접 입력해주세요.");
                    }
                    // Model-generated counts/flags are not independent evidence that usable rows are invalid.
                    // Preserve rows for explicit review while clearly flagging possible omissions.
                    boolean uncertain = !Boolean.TRUE.equals(result.transactionsComplete())
                            || result.documentCount() == null || result.documentCount() != returned
                            || result.clippedTransactionCount() == null || (sms && result.ignoredMessageCount() == null);
                    var converted = new ArrayList<AiExtraction>();
                    for (var transaction : result.transactions()) {
                        if (transaction == null) throw invalidResponse();
                        AiExtraction extraction = currencyConverter.convert(new RawExtraction(true, 1, false,
                                transaction.currency(), transaction.merchantName(), transaction.spentAt(),
                                transaction.totalAmount(), transaction.confidence(), null, List.of(),
                                transaction.categoryId(), true, true, null,
                                converted.isEmpty() ? clipped : 0, sms, converted.isEmpty() ? ignored : 0, null, null, null));
                        var info = extraction.cardReviewInfo();
                        if (uncertain) {
                            extraction = new AiExtraction(extraction.supportedDocument(), extraction.merchantName(),
                                    extraction.spentAt(), extraction.totalAmount(), extraction.confidence(),
                                    extraction.itemsComplete(), extraction.items(), extraction.categoryId(),
                                    extraction.currencyConversion(), new com.ssafy.sobok.dto.ExpenseAnalysisDtos.CardReviewInfo(
                                            info == null ? null : info.partialSpentAt(),
                                            info == null ? 0 : info.clippedTransactionCount(), true,
                                            info != null && info.dateDefaulted(), info == null ? null : info.originalSpentAt(),
                                            info == null ? 0 : info.ignoredMessageCount()));
                        }
                        converted.add(extraction);
                    }
                    return List.copyOf(converted);
            }
            if (result.documentCount() == null || result.documentCount() < 1) {
                throw invalidResponse("DOCUMENT_COUNT_MISSING_OR_INVALID");
            }
            if (result.documentCount() > 1) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MULTIPLE_DOCUMENTS",
                        "선택한 방식으로 처리할 수 없는 여러 문서가 있습니다. 영수증은 한 장씩, 카드 내역·결제 문자는 해당 유형으로 올려주세요.");
            }
            if (sourceType == SourceType.RECEIPT) result = ReceiptResponseNormalizer.requirePrintedTotal(ReceiptResponseNormalizer.normalize(result));
            else if (result.transactions() != null && !result.transactions().isEmpty()) throw invalidResponse("UNEXPECTED_TRANSACTION_LIST");

            return List.of(currencyConverter.convert(result));

        } catch (JsonProcessingException e) {

            log.warn("AI response rejected | source={} | reason=JSON_SCHEMA_INVALID | type={}",
                    sourceType, e.getClass().getSimpleName());

            throw invalidResponse();
        }
    }


    // 실제 토큰 사용량 기록
    private void logTokenUsage(
            ChatResponse response,
            SourceType sourceType) {

        if (response.getMetadata() == null) {
            return;
        }

        Usage usage = response.getMetadata().getUsage();

        if (usage == null) {

            log.info("AI token usage is unavailable");

            return;
        }

        log.info(
            "AI usage | source={} | input={} | output={} | total={}",
            sourceType,
            usage.getPromptTokens(),
            usage.getCompletionTokens(),
            usage.getTotalTokens()
        );
    }


    // 올바르지 않은 GPT 응답 예외
    private ApiException invalidResponse(String reason) {
        log.warn("AI response rejected | reason={}", reason);
        return invalidResponse();
    }

    private ApiException invalidResponse() {

        return new ApiException(
                HttpStatus.BAD_GATEWAY,
                "INVALID_AI_RESPONSE",
                "AI가 반환한 분석 응답의 형식이 올바르지 않습니다. 다시 분석하거나 직접 입력해주세요."
        );
    }
    
 // AI 사용 가능 상태 조회
    public AiStatusResponse getAiStatus() {

        return aiAvailability.getStatus();
    }


    // GMS 오류 유형별 처리
    private ApiException handleGmsError(RuntimeException e) {

        int status = findHttpStatus(e);

        // 민감한 원본 오류 메시지는 출력하지 않음
        log.warn(
                "GMS request failed | status={} | type={}",
                status,
                e.getClass().getSimpleName()
        );


        // 1. API Key 인증 실패 또는 접근 권한 없음
        if (status == 401 || status == 403) {

            String code = "AI_AUTH_FAILED";

            String message =
                    "현재 AI 연결에 문제가 있습니다. "
                    + "수기 입력을 이용해주세요.";

            // 5분간 추가 GMS 호출 차단
            aiAvailability.pause(
                    code,
                    message,
                    300
            );

            return new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    code,
                    message
            );
        }


        // 2. 요청 횟수 제한 또는 할당량 소진
        if (status == 429 || status == 402) {

            String code = "AI_LIMIT_REACHED";

            String message =
                    "현재 AI 사용량 한도 또는 요청 제한으로 "
                    + "이미지 분석을 이용할 수 없습니다. "
                    + "수기 입력을 이용해주세요.";

            // 결제 관련 오류는 5분, 요청 제한은 1분 차단
            long pauseSeconds = status == 402 ? 300 : 60;

            aiAvailability.pause(
                    code,
                    message,
                    pauseSeconds
            );

            return new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    code,
                    message
            );
        }


        // 3. 그 외 API 오류 및 통신 장애
        return new ApiException(

                HttpStatus.BAD_GATEWAY,

                "AI_REQUEST_FAILED",

                "AI 이미지 분석에 실패했습니다. "
                + "다시 시도하거나 수기 입력을 이용해주세요."
        );
    }


    // Spring AI 예외에서 외부 HTTP 상태 코드 확인
    private int findHttpStatus(Throwable error) {

        Throwable current = error;

        Pattern pattern = Pattern.compile(
                "^HTTP\\s+(\\d{3})\\b"
        );

        // 중첩된 예외까지 확인 (최대 10단계)
        for (int i = 0; current != null && i < 10; i++) {

            // Spring HTTP 통신 예외 확인
            if (current instanceof RestClientResponseException ex) {

                return ex.getStatusCode().value();
            }

            // Spring AI 예외 메시지의 HTTP 상태 확인
            String message = current.getMessage();

            if (message != null) {

                Matcher matcher = pattern.matcher(message);

                if (matcher.find()) {

                    return Integer.parseInt(
                            matcher.group(1)
                    );
                }
            }

            current = current.getCause();
        }

        // HTTP 상태 코드를 확인할 수 없는 경우
        return -1;
    }
}
