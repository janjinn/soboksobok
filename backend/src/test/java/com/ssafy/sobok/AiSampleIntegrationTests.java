package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.*;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.*;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.prompt.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.ssafy.sobok.ai.*;
import com.ssafy.sobok.config.SecurityConfig;
import com.ssafy.sobok.controller.*;
import com.ssafy.sobok.domain.User;
import com.ssafy.sobok.dto.AnalysisCategory;
import com.ssafy.sobok.dto.ExpenseDtos.CreateRequest;
import com.ssafy.sobok.exception.GlobalExceptionHandler;
import com.ssafy.sobok.mapper.*;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.*;
import com.ssafy.sobok.util.ImageValidator;

/** Real client parser, analysis/validation, security and save handler; model and persistence are mocks. */
class AiSampleIntegrationTests {
    @Test void expenseMonthLookupUsesSessionOwnerAndRequiresLogin() throws Exception {
        when(expenses.findMonths(7L)).thenReturn(List.of("2026-12","2025-01"));
        var response=mvc.perform(get("/api/expenses/months?userId=999").session(session)).andReturn().getResponse();
        assertEquals(200,response.getStatus());
        var months=json.readTree(response.getContentAsByteArray()).get("data");
        assertEquals(2,months.size());assertEquals("2026-12",months.get(0).asText());
        verify(expenses).findMonths(7L);verify(expenses,never()).findMonths(999L);
        assertEquals(401,mvc.perform(get("/api/expenses/months")).andReturn().getResponse().getStatus());
    }
    @Test void alternatingReceiptAndCardRequestsNeverChangeReceiptPromptViewsOrBudget() throws Exception {
        java.util.function.Function<String,ChatResponse> response = body -> new ChatResponse(List.of(
                new Generation(new AssistantMessage(body),ChatGenerationMetadata.builder().finishReason("stop").build())));
        var receipt=response.apply(fixture("valid.json"));
        when(model.call(any(Prompt.class))).thenReturn(receipt,response.apply(cardBatch().toString()),receipt);
        analyze(200,335,597,"RECEIPT");
        analyze(200,320,620,"CARD");
        analyze(200,335,597,"RECEIPT");
        var captured=ArgumentCaptor.forClass(Prompt.class);verify(model,times(3)).call(captured.capture());
        var prompts=captured.getAllValues();
        assertEquals(prompts.get(0).getUserMessage().getText(),prompts.get(2).getUserMessage().getText());
        assertEquals(4,prompts.get(0).getUserMessage().getMedia().size());
        assertEquals(3,prompts.get(1).getUserMessage().getMedia().size());
        assertEquals(4,prompts.get(2).getUserMessage().getMedia().size());
        assertFalse(prompts.get(1).getUserMessage().getText().contains("중앙 상품 영역"));
        assertFalse(prompts.get(0).getUserMessage().getText().contains("Analyze the ENTIRE uploaded card-history"));
        assertEquals(1200,((org.springframework.ai.openai.OpenAiChatOptions)prompts.get(0).getOptions()).getMaxCompletionTokens());
        assertEquals(500,((org.springframework.ai.openai.OpenAiChatOptions)prompts.get(1).getOptions()).getMaxCompletionTokens());
        assertEquals(1200,((org.springframework.ai.openai.OpenAiChatOptions)prompts.get(2).getOptions()).getMaxCompletionTokens());
    }
    @Test void positiveProductMentioningCouponCannotBeHiddenInDiscountCategory() throws Exception {
        var raw=(ObjectNode)json.readTree(fixture("valid.json"));
        raw.put("totalAmount",3000);raw.put("totalAmountText","3,000");raw.put("totalAmountVisible",true);
        var item=raw.putArray("items").addObject();
        item.put("itemName","상품 에누리(쿠폰)");item.put("quantity",1);item.put("unitPrice",3000);item.put("itemAmount",3000);item.put("categoryId",91);
        var mapper=context.getBean(AiCategoryMapper.class);
        var catalog=new ArrayList<>(mapper.findAvailableCategories(7L));
        catalog.add(new AnalysisCategory(91L,"할인","할인","VARIABLE",false));
        when(mapper.findAvailableCategories(7L)).thenReturn(catalog);
        modelJson(raw.toString(),"stop");
        var data=analyze(200).get("data");
        assertEquals(1,data.get("items").size());
        var actual=data.get("items").get(0);
        assertEquals(3000,actual.get("itemAmount").asLong());
        assertNotEquals(91,actual.get("category").get("categoryId").asLong());
        assertTrue(data.get("warnings").toString().contains("양수 상품"));
    }
    @Test void compactCardEnvelopeWithWonEvidenceKeepsEveryFullRowAndFlagsClippedRow() throws Exception {
        var fixture = json.readTree(fixture("card-history-five.json"));
        var raw = json.createObjectNode();
        raw.put("s",true);raw.put("n",5);raw.put("b",true);raw.put("x",1);raw.put("v",true);raw.put("w","20,380 원");
        raw.set("t",fixture.get("transactions"));
        modelJson(raw.toString(),"stop");
        var data=analyze(200,320,620,"CARD").get("data");
        assertEquals(5,data.get("transactions").size());
        long[] expected={20380,25000,4100,45000,230000};
        for(int i=0;i<expected.length;i++) assertEquals(expected[i],data.get("transactions").get(i).get("totalAmount").asLong());
        assertEquals(1,data.get("cardReviewInfo").get("clippedTransactionCount").asInt());
        var sent=ArgumentCaptor.forClass(Prompt.class);verify(model,times(1)).call(sent.capture());
        assertEquals(500,((org.springframework.ai.openai.OpenAiChatOptions)sent.getValue().getOptions()).getMaxCompletionTokens());
        verifyNoInteractions(expenses);
    }
    @Test void adjacentCouponCannotReplacePositiveProductOrDeduplicateSeparatePrintedRows() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("valid.json"));
        raw.put("totalAmount",5000); raw.put("totalAmountText","5,000"); raw.put("totalAmountVisible",true);
        var rows=raw.putArray("items");
        for(int i=0;i<3;i++) {
            var item=rows.addObject();
            item.put("itemName",i==1?"에누리(쿠폰)":"망고바나나건망고");
            item.put("quantity",1);item.put("unitPrice",i==1?-1000:3000);
            item.put("itemAmount",i==1?-1000:3000);item.put("categoryId",11);
        }
        var mapper=context.getBean(AiCategoryMapper.class);
        var catalog=new ArrayList<>(mapper.findAvailableCategories(7L));
        catalog.add(new AnalysisCategory(91L,"할인","할인","VARIABLE",false));
        when(mapper.findAvailableCategories(7L)).thenReturn(catalog);
        modelJson(raw.toString(),"stop");
        var items=analyze(200).get("data").get("items");
        assertEquals(3,items.size());
        assertEquals(3000,items.get(0).get("itemAmount").asLong());
        assertEquals(-1000,items.get(1).get("itemAmount").asLong());
        assertEquals(91,items.get(1).get("category").get("categoryId").asLong());
        assertEquals(3000,items.get(2).get("itemAmount").asLong());
        verifyNoInteractions(expenses);
    }
    @Test void currencyCodeWithoutPrintedWonEvidenceIsNotEnough() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("valid.json"));
        raw.remove("currencyEvidence");
        modelJson(raw.toString(), "stop");
        assertEquals("CURRENCY_UNCERTAIN", analyze(422).get("code").asText());
        verifyNoInteractions(expenses);
    }

    @Test void printedDotThousandsPreservesDomesticTotalButNotForeignDecimals() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("valid.json"));
        raw.put("totalAmount", 128400);
        raw.put("totalAmountText", "128.400");
        raw.put("totalAmountVisible", true);
        modelJson(raw.toString(), "stop");
        assertEquals(128400, analyze(200).get("data").get("totalAmount").asLong());
        raw.put("totalAmountText", "128.40");
        modelJson(raw.toString(), "stop");
        assertTrue(analyze(200).get("data").get("totalAmount").isNull());
    }

    @Test void missingMerchantRetainsReadableReceiptProductsForReview() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("valid.json"));
        raw.putNull("merchantName");
        modelJson(raw.toString(), "stop");
        var data = analyze(200).get("data");
        assertEquals("LOW", data.get("confidence").asText());
        assertFalse(data.get("items").isEmpty());
        assertTrue(data.get("totalAmount").asLong() > 0);
    }
    @TestConfiguration @EnableWebSecurity @EnableWebMvc
    @Import({SecurityConfig.class, GlobalExceptionHandler.class, ExpenseAnalysisController.class,
        ExpenseAnalysisService.class, AiCategoryService.class, RecognitionConfidenceEvaluator.class,
        ImageValidator.class, ExpenseController.class, ExpenseService.class, ExpenseSaveValidator.class, UserController.class})
    static class TestConfig {
        @Bean ChatModel model() { return mock(ChatModel.class); }
        @Bean org.springframework.web.client.RestClient.Builder fxBuilder() {
            return org.springframework.web.client.RestClient.builder().baseUrl("https://fx.test");
        }
        @Bean org.springframework.test.web.client.MockRestServiceServer fxServer(org.springframework.web.client.RestClient.Builder fxBuilder) {
            return org.springframework.test.web.client.MockRestServiceServer.bindTo(fxBuilder).build();
        }
        @Bean ForeignCurrencyConverter converter(org.springframework.web.client.RestClient.Builder fxBuilder,
                org.springframework.test.web.client.MockRestServiceServer fxServer) {
            return new ForeignCurrencyConverter();
        }
        @Bean ExpenseAiClient client(ChatModel model, ObjectMapper json, ForeignCurrencyConverter converter) throws IOException {
            // A Mockito model cannot make a network request. No OpenAI implementation/configuration is loaded.
            return new ExpenseAiClient(ChatClient.builder(model), json,
                    new ClassPathResource(System.getProperty("sobok.test.receipt-prompt", "prompts/expense-analysis.txt")),
                    new AiAvailability(true, "fixture-only", "http://127.0.0.1:1", "fixture-model"),
                    converter, 1200, 500, 240);
        }
        @Bean ObjectMapper json() { return new ObjectMapper().registerModule(new JavaTimeModule()).disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS); }
        @Bean UserMapper users() { return mock(UserMapper.class); }
        @Bean AiCategoryMapper categories() { return mock(AiCategoryMapper.class); }
        @Bean CategoryMapper categoryMapper() { return mock(CategoryMapper.class); }
        @Bean GoalMapper goals() { return mock(GoalMapper.class); }
        @Bean ExpenseMapper expenses() { return mock(ExpenseMapper.class); }
        @Bean UserService userService() { return mock(UserService.class); }
        @Bean WithdrawalService withdrawals() { return mock(WithdrawalService.class); }
    }
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private MockHttpSession session;
    private ObjectMapper json;
    private ChatModel model;
    private ExpenseMapper expenses;
    @BeforeEach void setup() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext()); context.register(TestConfig.class); context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        json = context.getBean(ObjectMapper.class); model = context.getBean(ChatModel.class);
        expenses = context.getBean(ExpenseMapper.class);
        assertEquals(1, context.getBeansOfType(ChatModel.class).size());
        assertTrue(mockingDetails(model).isMock(), "Only a fake model may exist in this suite");
        when(model.getDefaultOptions()).thenReturn(ChatOptions.builder().build());
        when(context.getBean(UserMapper.class).findById(7L)).thenReturn(new User());
        when(context.getBean(CategoryMapper.class).lockOwner(7L)).thenReturn(7L);
        when(context.getBean(AiCategoryMapper.class).findAvailableCategories(7L)).thenReturn(List.of(
                new AnalysisCategory(11L, "식비", "배달", "VARIABLE", false),
                new AnalysisCategory(12L, "식비", "장보기", "FIXED", false),
                new AnalysisCategory(13L, "식비", "카페·음료", "VARIABLE", false),
                new AnalysisCategory(21L, "쇼핑", "기타 쇼핑", "VARIABLE", false),
                new AnalysisCategory(41L, "교통", "주유", "VARIABLE", false),
                new AnalysisCategory(99L, "기타", "분류되지 않은 지출", "VARIABLE", true)));
        var principal = new SobokPrincipal(7L, "fixture", "fixture-only");
        var authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        session = new MockHttpSession(); session.setAttribute(SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(authentication));
    }
    @AfterEach void close() { if (context != null) context.close(); }
    private String fixture(String name) throws IOException {
        return new ClassPathResource("fixtures/ai-analysis/" + name).getContentAsString(StandardCharsets.UTF_8);
    }
    private void sample(String name, String finishReason) throws IOException {
        modelJson(fixture(name), finishReason);
    }
    private void modelJson(String body, String finishReason) {
        var generation = new Generation(new AssistantMessage(body), ChatGenerationMetadata.builder().finishReason(finishReason).build());
        when(model.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(generation)));
    }
    private MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder request) throws Exception {
        var response = mvc.perform(get("/api/users/csrf").session(session)).andReturn().getResponse();
        assertEquals(200, response.getStatus());
        var token = json.readTree(response.getContentAsByteArray()).get("data");
        return request.session(session).header(token.get("headerName").asText(), token.get("token").asText());
    }
    private JsonNode analyze(int expectedStatus) throws Exception {
        return analyze(expectedStatus, 2, 2);
    }
    private JsonNode analyze(int expectedStatus, int width, int height) throws Exception {
        return analyze(expectedStatus, width, height, "RECEIPT");
    }
    private JsonNode analyze(int expectedStatus, int width, int height, String sourceType) throws Exception {
        var image = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", image);
        var request = multipart("/api/expenses/analyze")
                .file(new MockMultipartFile("image", "fixture.png", "image/png", image.toByteArray()))
                .file(new MockMultipartFile("sourceType", "", "text/plain", sourceType.getBytes(StandardCharsets.UTF_8)));
        var response = mvc.perform(csrf(request)).andReturn().getResponse();
        assertEquals(expectedStatus, response.getStatus(), response.getContentAsString());
        return json.readTree(response.getContentAsByteArray());
    }
    private JsonNode save(ObjectNode body, int expectedStatus) throws Exception {
        var response = mvc.perform(csrf(post("/api/expenses")).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType("application/json").content(body.toString())).andReturn().getResponse();
        assertEquals(expectedStatus, response.getStatus(), response.getContentAsString());
        return json.readTree(response.getContentAsByteArray());
    }
    @Test void enlargedReceiptViewsUseOneCallWithTheSameOutputLimit() throws Exception {
        sample("valid.json", "stop");
        analyze(200, 285, 680);
        var sent = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(1)).call(sent.capture());
        assertEquals(4, sent.getValue().getUserMessage().getMedia().size());
        assertTrue(sent.getValue().getUserMessage().getText().contains("중앙 상품 영역"));
        assertFalse(sent.getValue().getUserMessage().getText().contains("저해상도 영수증 숫자 재확인"));
        var options = (org.springframework.ai.openai.OpenAiChatOptions) sent.getValue().getOptions();
        assertEquals(1200, options.getMaxCompletionTokens());
        verifyNoInteractions(expenses);
    }
    @Test void narrowReceiptGetsNumericFocusInTheSameSingleBoundedCall() throws Exception {
        sample("valid.json", "stop");
        analyze(200,236,397);
        var sent=ArgumentCaptor.forClass(Prompt.class);verify(model,times(1)).call(sent.capture());
        assertEquals(4,sent.getValue().getUserMessage().getMedia().size());
        assertTrue(sent.getValue().getUserMessage().getText().contains("저해상도 영수증 숫자 재확인"));
        assertEquals(1200,((org.springframework.ai.openai.OpenAiChatOptions)sent.getValue().getOptions()).getMaxCompletionTokens());
        verifyNoInteractions(expenses);
    }
    @Test void longReceiptRetainsAllTwentyFourRowsAndUsesOnlyItsDedicatedOutputBudget() throws Exception {
        var raw=(ObjectNode)json.readTree(fixture("valid.json"));
        raw.put("totalAmount",2400);raw.put("totalAmountText","2,400원");var rows=raw.putArray("items");
        for(int i=0;i<24;i++)rows.addObject().put("itemName","상품 "+i).put("quantity",1).put("unitPrice",100).put("itemAmount",100).put("categoryId",11);
        modelJson(raw.toString(),"stop");var data=analyze(200,300,1000).get("data");
        assertEquals(24,data.get("items").size());assertTrue(data.get("itemsComplete").asBoolean());
        assertEquals("상품 23",data.get("items").get(23).get("itemName").asText());
        var sent=ArgumentCaptor.forClass(Prompt.class);verify(model,times(1)).call(sent.capture());
        assertEquals(2400,((org.springframework.ai.openai.OpenAiChatOptions)sent.getValue().getOptions()).getMaxCompletionTokens());
        assertTrue(sent.getValue().getUserMessage().getText().contains("긴 영수증 전체 행 확인"));
        verifyNoInteractions(expenses);
    }
    @Test void longReceiptMismatchPreservesEveryRowAndRequiresReviewWithoutChangingAnyPrice() throws Exception {
        var raw=(ObjectNode)json.readTree(fixture("valid.json"));
        raw.put("totalAmount",2200);raw.put("totalAmountText","2,200원");var rows=raw.putArray("items");
        for(int i=0;i<24;i++)rows.addObject().put("itemName","상품 "+i).put("quantity",1).put("unitPrice",100).put("itemAmount",100).put("categoryId",11);
        modelJson(raw.toString(),"stop");var data=analyze(200,300,1000).get("data");
        assertEquals(24,data.get("items").size());assertEquals(2200,data.get("totalAmount").asLong());
        assertEquals(100,data.get("items").get(23).get("itemAmount").asLong());
        assertEquals("MEDIUM",data.get("confidence").asText());assertTrue(data.get("warnings").toString().contains("합계"));
        verifyNoInteractions(expenses);
    }
    @Test void unsupportedImageIsRejectedEvenWithPlausibleHighConfidenceTransactionFields() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("valid.json"));
        raw.put("supportedDocument", false);
        modelJson(raw.toString(), "stop");
        var response = analyze(422);
        assertEquals("UNSUPPORTED_IMAGE", response.get("code").asText());
        assertTrue(response.get("message").asText().contains("거래 정보가 있는 영수증·카드 내역·결제 문자"));
        assertTrue(response.get("data").isNull());
        verify(model, times(1)).call(any(Prompt.class));
        verifyNoInteractions(expenses);
    }
    @Test void multipleWonDocumentsBlockReviewEvenWithPlausibleSingleTransaction() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("valid.json"));
        raw.put("documentCount", 2);
        raw.put("currency", "KRW");
        modelJson(raw.toString(), "stop");
        var response = analyze(422);
        assertEquals("MULTIPLE_DOCUMENTS", response.get("code").asText());
        assertEquals("선택한 방식으로 처리할 수 없는 여러 문서가 있습니다. 영수증은 한 장씩, 카드 내역·결제 문자는 해당 유형으로 올려주세요.",
                response.get("message").asText());
        assertTrue(response.get("data").isNull());
        context.getBean(org.springframework.test.web.client.MockRestServiceServer.class).verify();
        verify(model, times(1)).call(any(Prompt.class));
        verifyNoInteractions(expenses);
    }
    @Test void missingNullOrInvalidDocumentCountCannotPassAsSingleDocument() throws Exception {
        for (int mode = 0; mode < 4; mode++) {
            var raw = (ObjectNode) json.readTree(fixture("valid.json"));
            if (mode == 0) raw.remove("documentCount");
            else if (mode == 1) raw.putNull("documentCount");
            else raw.put("documentCount", mode == 2 ? 0 : -1);
            modelJson(raw.toString(), "stop");
            assertEquals("INVALID_AI_RESPONSE", analyze(502).get("code").asText());
        }
        verifyNoInteractions(expenses);
    }
    private ObjectNode cardBatch() throws IOException {
        var raw = (ObjectNode) json.readTree(fixture("valid.json"));
        raw.put("documentCount", 2); raw.put("cardStatement", true); raw.put("transactionsComplete", true);
        raw.put("clippedTransactionCount", 0);
        var transactions = raw.putArray("transactions");
        for (int i = 0; i < 2; i++) {
            var transaction = transactions.addObject();
            transaction.put("currency", "KRW"); transaction.put("merchantName", "카드 상점 " + (i + 1));
            transaction.put("spentAt", i == 0 ? "2024-02-03T12:30:00" : "2024-03-04T14:20:00");
            transaction.put("totalAmount", i == 0 ? 5000 : 9000);
            transaction.put("confidence", "HIGH"); transaction.put("categoryId", 11);
        }
        return raw;
    }
    @Test void multipleCardTransactionsAreIndividuallyReviewedUsingOneCallAnd500Tokens() throws Exception {
        modelJson(cardBatch().toString(), "stop");
        var data = analyze(200, 2, 2, "CARD").get("data");
        assertTrue(data.get("totalAmount").isNull());
        assertEquals(2, data.get("transactions").size());
        var first = data.get("transactions").get(0);
        var second = data.get("transactions").get(1);
        assertEquals("CARD", first.get("sourceType").asText());
        assertEquals("카드 상점 1", first.get("merchantName").asText());
        assertEquals(5000, first.get("totalAmount").asLong());
        assertEquals(9000, second.get("totalAmount").asLong());
        assertTrue(first.get("items").isEmpty());
        assertEquals(11, second.get("category").get("categoryId").asLong());
        var prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(1)).call(prompt.capture());
        assertEquals(500, ((org.springframework.ai.openai.OpenAiChatOptions) prompt.getValue().getOptions()).getMaxCompletionTokens());
        verifyNoInteractions(expenses);
    }
    @Test void yearlessVisibleTransactionsAreReturnedForReviewAndClippedRowsAreReportedSeparately() throws Exception {
        var raw = cardBatch(); raw.put("clippedTransactionCount", 1);
        ((ObjectNode) raw.withArray("transactions").get(0)).put("spentAt", "12.11 15:01");
        ((ObjectNode) raw.withArray("transactions").get(1)).put("spentAt", "12-08T12:52:00");
        modelJson(raw.toString(), "stop");
        var data = analyze(200, 2, 2, "CARD").get("data");
        assertEquals(2, data.get("transactions").size());
        assertEquals(1, data.get("cardReviewInfo").get("clippedTransactionCount").asInt());
        var first = data.get("transactions").get(0);
        assertFalse(first.get("spentAt").isNull());
        assertTrue(first.get("spentAt").asText().endsWith("-12-11T15:01:00"));
        assertNotEquals("HIGH", first.get("confidence").asText());
        assertTrue(first.get("cardReviewInfo").get("dateDefaulted").asBoolean());
        assertEquals("12-11T15:01:00", first.get("cardReviewInfo").get("partialSpentAt").asText());
        assertEquals(5000, first.get("totalAmount").asLong());
        var sent = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(1)).call(sent.capture());
        assertEquals(500, ((org.springframework.ai.openai.OpenAiChatOptions) sent.getValue().getOptions()).getMaxCompletionTokens());
        verifyNoInteractions(expenses);
    }
    @Test void compactCardKeysPreservePartialDateAndAmountsWithinThe500TokenContract() throws Exception {
        modelJson("""
                {"supportedDocument":true,"documentCount":1,"englishReceipt":false,"w":"원",
                 "cardStatement":true,"clippedTransactionCount":1,"transactionsComplete":true,
                 "transactions":[{"c":"KRW","m":"11번가-SK PAY","d":"12.11 15:01","a":20380,"f":"LOW","k":11}]}
                """, "stop");
        var data = analyze(200, 2, 2, "CARD").get("data");
        assertEquals(20380, data.get("totalAmount").asLong());
        assertEquals("11번가-SK PAY", data.get("merchantName").asText());
        assertEquals("12-11T15:01:00", data.get("cardReviewInfo").get("partialSpentAt").asText());
        assertEquals(1, data.get("cardReviewInfo").get("clippedTransactionCount").asInt());
        verifyNoInteractions(expenses);
    }
    @Test void oneVisibleCardRowStillAllowsYearReviewAndReportsACroppedRow() throws Exception {
        var raw = cardBatch(); raw.put("documentCount", 1); raw.put("clippedTransactionCount", 1);
        raw.withArray("transactions").remove(1);
        ((ObjectNode) raw.withArray("transactions").get(0)).put("spentAt", "12.11 15:01");
        modelJson(raw.toString(), "stop");
        var data = analyze(200, 2, 2, "CARD").get("data");
        assertFalse(data.get("spentAt").isNull());
        assertTrue(data.get("cardReviewInfo").get("dateDefaulted").asBoolean());
        assertEquals("12-11T15:01:00", data.get("cardReviewInfo").get("partialSpentAt").asText());
        assertEquals(1, data.get("cardReviewInfo").get("clippedTransactionCount").asInt());
        verifyNoInteractions(expenses);
    }
    @Test void smsWithIncompleteDatetimePreservesKnownComponentsAndMarksCurrentDefaults() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("valid.json"));
        raw.put("spentAt", "2024-??-11T15:01:00"); raw.putArray("items"); raw.put("categoryId", 11);
        modelJson(raw.toString(), "stop");
        var data = analyze(200, 2, 2, "SMS").get("data");
        int month = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).getMonthValue();
        assertEquals(String.format(java.util.Locale.ROOT, "2024-%02d-11T15:01:00", month), data.get("spentAt").asText());
        assertTrue(data.get("cardReviewInfo").get("dateDefaulted").asBoolean());
        assertEquals("2024-??-11T15:01:00", data.get("cardReviewInfo").get("originalSpentAt").asText());
        assertNotEquals("HIGH", data.get("confidence").asText());
        verifyNoInteractions(expenses);
    }
    @Test void imageContainingOnlyClippedCardRowsHasADedicatedNotice() throws Exception {
        var raw = cardBatch(); raw.put("documentCount", 0); raw.put("clippedTransactionCount", 1);
        raw.putArray("transactions");
        modelJson(raw.toString(), "stop");
        assertEquals("CARD_NO_COMPLETE_TRANSACTIONS", analyze(422, 2, 2, "CARD").get("code").asText());
        verifyNoInteractions(expenses);
    }
    @Test void fiveVisibleCardRowsAllReachReviewWithSeparateDatesAmountsAndClippedNotice() throws Exception {
        // Contract regression using a prepared model response, not a live OCR accuracy test.
        sample("card-history-five.json", "stop");
        var data = analyze(200, 1080, 2080, "CARD").get("data");
        assertEquals(5, data.get("transactions").size());
        assertEquals(1, data.get("cardReviewInfo").get("clippedTransactionCount").asInt());
        String[] names = {"11번가-SK PAY", "쿠팡이츠", "할리스커피", "씨유", "롯데쇼핑(주)롯데마트"};
        long[] amounts = {20380, 25000, 4100, 45000, 230000};
        for (int i = 0; i < names.length; i++) {
            var transaction = data.get("transactions").get(i);
            assertEquals(names[i], transaction.get("merchantName").asText());
            assertEquals(amounts[i], transaction.get("totalAmount").asLong());
            assertFalse(transaction.get("spentAt").isNull());
            assertTrue(transaction.get("cardReviewInfo").get("dateDefaulted").asBoolean());
            assertFalse(transaction.get("cardReviewInfo").get("partialSpentAt").asText().isEmpty());
        }
        var sent = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(1)).call(sent.capture());
        assertEquals(3, sent.getValue().getUserMessage().getMedia().size());
        assertTrue(sent.getValue().getUserMessage().getText().contains("OUTSIDE highlights"));
        assertTrue(sent.getValue().getUserMessage().getText().contains("ENTIRE uploaded card-history screen"));
        assertEquals(500, ((org.springframework.ai.openai.OpenAiChatOptions) sent.getValue().getOptions()).getMaxCompletionTokens());
        verifyNoInteractions(expenses);
    }
    @Test void countMismatchOrIncompleteFlagPreservesRecognizedRowsWithExplicitCoverageWarning() throws Exception {
        for (boolean mismatchedCount : new boolean[] {true, false}) {
            var raw = cardBatch();
            if (mismatchedCount) raw.put("documentCount", 3);
            else raw.put("transactionsComplete", false);
            modelJson(raw.toString(), "stop");
            var data = analyze(200, 2, 2, "CARD").get("data");
            assertEquals(2, data.get("transactions").size());
            assertTrue(data.get("cardReviewInfo").get("coverageUncertain").asBoolean());
            assertTrue(data.get("transactions").get(0).get("cardReviewInfo").get("coverageUncertain").asBoolean());
        }
        verifyNoInteractions(expenses);
    }
    @Test void headerCountSevenAndFiveRecognizedRowsCanBeReviewedWithoutClaimingFullCoverage() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("card-history-five.json"));
        raw.put("documentCount", 7); raw.put("transactionsComplete", false);
        modelJson(raw.toString(), "stop");
        var data = analyze(200, 2, 2, "CARD").get("data");
        assertEquals(5, data.get("transactions").size());
        assertTrue(data.get("cardReviewInfo").get("coverageUncertain").asBoolean());
        assertEquals(1, data.get("cardReviewInfo").get("clippedTransactionCount").asInt());
        verifyNoInteractions(expenses);
    }
    @Test void cardMerchantsUseIndustryCategoriesEvenWhenTheModelReturnsTheWrongValidId() throws Exception {
        sample("card-history-five.json", "stop");
        var data = analyze(200, 2, 2, "CARD").get("data");
        long[] expected = {21, 11, 13, 12, 12};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], data.get("transactions").get(i).get("category").get("categoryId").asLong());
        }
        assertEquals("카페·음료", data.get("transactions").get(2).get("category").get("categoryName").asText());
        assertEquals("FIXED", data.get("transactions").get(4).get("category").get("spendingType").asText());
        var sent = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(1)).call(sent.capture());
        assertEquals(500, ((org.springframework.ai.openai.OpenAiChatOptions) sent.getValue().getOptions()).getMaxCompletionTokens());
        verifyNoInteractions(expenses);
    }
    @Test void paymentSmsUsesMerchantIndustryWhileReceiptProductsKeepProductClassification() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("valid.json"));
        raw.put("merchantName", "할리스커피 강남점"); raw.putArray("items"); raw.put("categoryId", 11);
        modelJson(raw.toString(), "stop");
        var sms = analyze(200, 2, 2, "SMS").get("data");
        assertEquals(13, sms.get("category").get("categoryId").asLong());
        assertEquals("할리스커피 강남점", sms.get("merchantName").asText());
        assertEquals(5000, sms.get("totalAmount").asLong());
        raw = (ObjectNode) json.readTree(fixture("valid.json")); raw.put("merchantName", "할리스커피");
        modelJson(raw.toString(), "stop");
        var receipt = analyze(200).get("data");
        assertEquals(11, receipt.get("items").get(0).get("category").get("categoryId").asLong());
        assertTrue(receipt.get("category").isNull());
        verifyNoInteractions(expenses);
    }
    @Test void paymentSmsWithMaskedMerchantUsesShortSchemaAndPreservesAmountDateAndVisibleIndustry() throws Exception {
        // Prepared model response regression; actual image recognition is a separate live-model check.
        sample("sms-masked-merchant.json", "stop");
        var data = analyze(200, 2, 2, "SMS").get("data");
        assertEquals("SMS", data.get("sourceType").asText());
        assertEquals(30000, data.get("totalAmount").asLong());
        assertEquals("주유소", data.get("merchantName").asText());
        assertTrue(data.get("spentAt").asText().endsWith("-10-07T13:27:00"));
        assertEquals("10/07 13:27", data.get("cardReviewInfo").get("originalSpentAt").asText());
        assertTrue(data.get("cardReviewInfo").get("dateDefaulted").asBoolean());
        assertEquals("교통", data.get("category").get("parentName").asText());
        assertEquals("주유", data.get("category").get("categoryName").asText());
        assertEquals(41, data.get("category").get("categoryId").asLong());
        assertTrue(data.get("items").isEmpty());
        var sent = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(1)).call(sent.capture());
        assertEquals(240, ((org.springframework.ai.openai.OpenAiChatOptions) sent.getValue().getOptions()).getMaxCompletionTokens());
        assertEquals(1, sent.getValue().getUserMessage().getMedia().size());
        assertTrue(sent.getValue().getUserMessage().getText().contains("Read all payment SMS messages"));
        assertTrue(sent.getValue().getUserMessage().getText().contains("partially masked"));
        verifyNoInteractions(expenses);
    }
    @Test void receiptDuplicatePaymentEnvelopeKeepsItemsAndReceiptTokenLimit() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("valid.json"));
        var row = json.createObjectNode().put("c", "KRW").put("m", "샘플 상점")
                .put("d", "2024-02-03T12:30:00").put("a", 5000);
        raw.putArray("transactions").add(row).add(row.deepCopy());
        modelJson(raw.toString(), "stop");
        var data = analyze(200).get("data");
        assertEquals(5000, data.get("totalAmount").asLong());
        assertEquals("우유", data.get("items").get(0).get("itemName").asText());
        assertEquals(2, data.get("items").size());
        assertNotEquals("HIGH", data.get("confidence").asText());
        var sent = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(1)).call(sent.capture());
        assertEquals(1200, ((org.springframework.ai.openai.OpenAiChatOptions) sent.getValue().getOptions()).getMaxCompletionTokens());
        verifyNoInteractions(expenses);
    }

    @Test void receiptSingleNestedPaymentFillsMissingRootAndPreservesCoveredItems() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("valid.json"));
        raw.putNull("merchantName"); raw.putNull("spentAt"); raw.putNull("totalAmount"); raw.putNull("currency");
        raw.put("totalAmountText", "12,500원");
        raw.put("itemsComplete", false);
        ((ObjectNode) raw.get("items").get(0)).putNull("itemName");
        raw.putArray("transactions").add(json.createObjectNode().put("c", "KRW").put("m", "바이나쿠")
                .put("d", "2025-04-30T20:44:39").put("a", 12500));
        modelJson(raw.toString(), "stop");
        var data = analyze(200).get("data");
        assertEquals("바이나쿠", data.get("merchantName").asText());
        assertEquals(12500, data.get("totalAmount").asLong());
        assertEquals("2025-04-30T20:44:39", data.get("spentAt").asText());
        assertEquals(2, data.get("items").size());
        assertTrue(data.get("items").get(0).get("itemName").isNull());
        assertFalse(data.get("itemsComplete").asBoolean());
        verifyNoInteractions(expenses);
    }

    @Test void receiptConflictingPaymentsAreNeverMergedOrSilentlyIgnored() throws Exception {
        for (String field : List.of("m", "d", "a", "multiple", "null")) {
            var raw = (ObjectNode) json.readTree(fixture("valid.json"));
            var row = json.createObjectNode().put("c", "KRW").put("m", "샘플 상점")
                    .put("d", "2024-02-03T12:30:00").put("a", 5000);
            if (field.equals("m")) row.put("m", "다른 상점");
            if (field.equals("d")) row.put("d", "2024-02-04T12:30:00");
            if (field.equals("a")) row.put("a", 12500);
            var rows = raw.putArray("transactions");
            if (field.equals("null")) rows.addNull(); else rows.add(row);
            if (field.equals("multiple")) rows.add(row.deepCopy().put("a", 12500));
            modelJson(raw.toString(), "stop");
            var error = analyze(422);
            assertEquals("RECEIPT_PAYMENT_AMBIGUOUS", error.get("code").asText());
            assertTrue(error.get("message").asText().contains("단일 영수증"));
        }
        verifyNoInteractions(expenses);
    }

    @Test void receiptNegativeDiscountRowDoesNotDiscardReadableReceipt() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("valid.json"));
        raw.put("totalAmount", 12500);
        raw.put("totalAmountText", "12,500원");
        ((ObjectNode) raw.get("items").get(1)).put("itemName", "라떼쿠폰 할인").put("itemAmount", -1000);
        modelJson(raw.toString(), "stop");
        var data = analyze(200).get("data");
        assertEquals(12500, data.get("totalAmount").asLong());
        assertEquals("우유", data.get("items").get(0).get("itemName").asText());
        assertEquals(3000, data.get("items").get(0).get("itemAmount").asLong());
        assertEquals("라떼쿠폰 할인", data.get("items").get(1).get("itemName").asText());
        assertEquals(-1000, data.get("items").get(1).get("itemAmount").asLong());
        assertTrue(data.get("itemsComplete").asBoolean());
        assertFalse(data.get("warnings").isEmpty());
        verifyNoInteractions(expenses);
    }

    @Test void unprintedOrUnsubstantiatedReceiptTotalsStayNullAndItemsRemainReviewable() throws Exception {
        for (String reason : List.of("absent", "missingFlag", "missingText", "mismatch", "nested")) {
            var raw = (ObjectNode) json.readTree(fixture("valid.json"));
            raw.put("totalAmount", 23900);
            ((ObjectNode) raw.get("items").get(0)).put("itemAmount", 11600);
            ((ObjectNode) raw.get("items").get(1)).put("itemAmount", 12500);
            raw.put("totalAmountVisible", true).put("totalAmountText", "23,900원");
            if (reason.equals("absent") || reason.equals("nested")) raw.put("totalAmountVisible", false);
            if (reason.equals("missingFlag")) raw.remove("totalAmountVisible");
            if (reason.equals("missingText")) raw.remove("totalAmountText");
            if (reason.equals("mismatch")) raw.put("totalAmountText", "24,100원");
            if (reason.equals("nested")) raw.putArray("transactions").add(json.createObjectNode().put("c", "KRW").put("a", 23900));
            modelJson(raw.toString(), "stop");
            var data = analyze(200).get("data");
            assertTrue(data.get("totalAmount").isNull(), reason);
            assertEquals(24100, data.get("items").get(0).get("itemAmount").asInt()
                    + data.get("items").get(1).get("itemAmount").asInt());
            assertTrue(data.get("warnings").toString().contains("실제 결제액을 입력"));
        }
        verifyNoInteractions(expenses);
    }

    @Test void receiptNestedForeignCurrencyStillRejectsBeforeRecovery() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("valid.json"));
        raw.putArray("transactions").add(json.createObjectNode().put("c", "USD").put("a", 5));
        modelJson(raw.toString(), "stop");
        assertEquals("UNSUPPORTED_CURRENCY", analyze(422).get("code").asText());
        verifyNoInteractions(expenses);
    }

    @Test void unconfirmedMessageBatchAndMissingClassificationRemainRejected() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("sms-masked-merchant.json"));
        raw.put("documentCount", 2); modelJson(raw.toString(), "stop");
        assertEquals("MULTIPLE_DOCUMENTS", analyze(422, 2, 2, "SMS").get("code").asText());
        raw.put("documentCount", 1); raw.remove("supportedDocument"); modelJson(raw.toString(), "stop");
        assertEquals("INVALID_AI_RESPONSE", analyze(502, 2, 2, "SMS").get("code").asText());
        verifyNoInteractions(expenses);
    }
    @Test void multiplePaymentMessagesRemainSeparateAndExcludeNonPaymentNoticeFromReview() throws Exception {
        // Prepared response contract test, not a live-model image accuracy test.
        sample("sms-multiple-payments.json", "stop");
        var data = analyze(200, 414, 737, "SMS").get("data");
        assertEquals("SMS", data.get("sourceType").asText());
        assertEquals(3, data.get("transactions").size());
        assertEquals(1, data.get("cardReviewInfo").get("ignoredMessageCount").asInt());
        assertTrue(data.get("totalAmount").isNull());
        long[] amounts = {10700, 21770, 43750};
        for (int i = 0; i < amounts.length; i++) {
            var payment = data.get("transactions").get(i);
            assertEquals("SMS", payment.get("sourceType").asText());
            assertEquals(amounts[i], payment.get("totalAmount").asLong());
            assertTrue(payment.get("items").isEmpty());
        }
        assertEquals("2014-07-14T14:51:00", data.get("transactions").get(1).get("spentAt").asText());
        assertEquals("2014-07-15T11:07:00", data.get("transactions").get(2).get("spentAt").asText());
        assertTrue(data.get("transactions").get(0).get("cardReviewInfo").get("dateDefaulted").asBoolean());
        assertEquals(21, data.get("transactions").get(1).get("category").get("categoryId").asLong());
        var sent = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(1)).call(sent.capture());
        assertEquals(240, ((org.springframework.ai.openai.OpenAiChatOptions) sent.getValue().getOptions()).getMaxCompletionTokens());
        assertEquals(3, sent.getValue().getUserMessage().getMedia().size());
        assertTrue(sent.getValue().getUserMessage().getText().contains("lost-card reports"));
        verifyNoInteractions(expenses);
    }
    @Test void compactSmsBatchMetadataSupportsTheSameReviewedTransactions() throws Exception {
        var original = json.readTree(fixture("sms-multiple-payments.json"));
        var compact = json.createObjectNode();
        String[][] aliases = {{"s", "supportedDocument"}, {"n", "documentCount"}, {"e", "englishReceipt"},
                {"p", "paymentSms"}, {"x", "clippedTransactionCount"}, {"i", "ignoredMessageCount"},
                {"v", "transactionsComplete"}, {"t", "transactions"}};
        for (var alias : aliases) compact.set(alias[0], original.get(alias[1]));
        compact.put("w", "원");
        modelJson(compact.toString(), "stop");
        var data = analyze(200, 2, 2, "SMS").get("data");
        assertEquals(3, data.get("transactions").size());
        assertEquals(1, data.get("cardReviewInfo").get("ignoredMessageCount").asInt());
        assertEquals(43750, data.get("transactions").get(2).get("totalAmount").asLong());
        verifyNoInteractions(expenses);
    }
    @Test void notificationOnlySmsCannotCreateAPaymentAndTruncatedSmsJsonIsDiscarded() throws Exception {
        modelJson("""
                {"supportedDocument":false,"documentCount":0,"englishReceipt":false,
                 "paymentSms":false,"ignoredMessageCount":1,"clippedTransactionCount":0,
                 "transactionsComplete":true,"transactions":[],"r":"NON_PAYMENT_SMS"}
                """, "stop");
        assertEquals("NON_PAYMENT_SMS", analyze(422, 2, 2, "SMS").get("code").asText());
        sample("truncated.txt", "length");
        assertEquals("AI_OUTPUT_LIMIT", analyze(502, 2, 2, "SMS").get("code").asText());
        verifyNoInteractions(expenses);
    }
    @Test void smsCoverageMismatchPreservesAllRecognizedMessagesWithWarning() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("sms-multiple-payments.json"));
        raw.put("documentCount", 4); raw.put("transactionsComplete", false);
        modelJson(raw.toString(), "stop");
        var data = analyze(200, 2, 2, "SMS").get("data");
        assertEquals(3, data.get("transactions").size());
        assertTrue(data.get("cardReviewInfo").get("coverageUncertain").asBoolean());
        assertEquals(1, data.get("cardReviewInfo").get("ignoredMessageCount").asInt());
        verifyNoInteractions(expenses);
    }
    @Test void emptyCardListStillRejectsAndTokenTruncationStillDiscardsEverything() throws Exception {
        var raw = cardBatch(); raw.putArray("transactions");
        modelJson(raw.toString(), "stop");
        assertEquals("CARD_ANALYSIS_INCOMPLETE", analyze(422, 2, 2, "CARD").get("code").asText());
        sample("truncated.txt", "length");
        assertEquals("AI_OUTPUT_LIMIT", analyze(502, 2, 2, "CARD").get("code").asText());
        verifyNoInteractions(expenses);
    }
    @Test void cardActualDocumentTypeIsEnforced() throws Exception {
        var raw = cardBatch(); raw.put("cardStatement", false);
        modelJson(raw.toString(), "stop");
        assertEquals("MULTIPLE_DOCUMENTS", analyze(422, 2, 2, "CARD").get("code").asText());
        modelJson(cardBatch().toString(), "stop");
        assertEquals("MULTIPLE_DOCUMENTS", analyze(422, 2, 2, "SMS").get("code").asText());
        verifyNoInteractions(expenses);
    }
    @Test void cardTransactionCountsAreNotLimitedToFiveOrTen() throws Exception {
        for (int count : new int[] {3, 6, 12}) {
            var raw = cardBatch(); raw.put("documentCount", count);
            var template = raw.withArray("transactions").get(0).deepCopy();
            var transactions = raw.putArray("transactions");
            for (int i = 0; i < count; i++) {
                var transaction = ((ObjectNode) template).deepCopy();
                transaction.put("merchantName", "상점 " + i);
                transaction.put("totalAmount", 1000 + i);
                transactions.add(transaction);
            }
            modelJson(raw.toString(), "stop");
            var data = analyze(200, 2, 2, "CARD").get("data");
            assertEquals(count, data.get("transactions").size());
            assertEquals(1000 + count - 1, data.get("transactions").get(count - 1).get("totalAmount").asLong());
        }
        verifyNoInteractions(expenses);
    }
    @Test void foreignReceiptIsRejectedByCurrencyWithTheUnifiedWonGuide() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("valid.json"));
        raw.put("englishReceipt", true);
        raw.put("currency", "USD");
        modelJson(raw.toString(), "stop");
        var response = analyze(422);
        assertEquals("UNSUPPORTED_CURRENCY", response.get("code").asText());
        assertTrue(response.get("message").asText().contains("달러(USD)"));
        assertTrue(response.get("message").asText().contains(ForeignCurrencyConverter.WON_IMAGE_GUIDE));
        assertTrue(response.get("data").isNull());
        context.getBean(org.springframework.test.web.client.MockRestServiceServer.class).verify();
        verify(model, times(1)).call(any(Prompt.class));
        verifyNoInteractions(expenses);
    }
    @Test void languageFlagDoesNotOverrideClearWonCurrency() throws Exception {
        for (boolean missing : new boolean[] {true, false}) {
            var raw = (ObjectNode) json.readTree(fixture("valid.json"));
            if (missing) raw.remove("englishReceipt");
            else raw.putNull("englishReceipt");
            modelJson(raw.toString(), "stop");
            assertEquals(5000, analyze(200).get("data").get("totalAmount").asLong());
        }
        verifyNoInteractions(expenses);
    }
    @Test void missingOrNullDocumentClassificationCannotPassAsAValidAnalysis() throws Exception {
        for (boolean missing : new boolean[] {true, false}) {
            var raw = (ObjectNode) json.readTree(fixture("valid.json"));
            if (missing) raw.remove("supportedDocument");
            else raw.putNull("supportedDocument");
            modelJson(raw.toString(), "stop");
            assertEquals("INVALID_AI_RESPONSE", analyze(502).get("code").asText());
        }
        verifyNoInteractions(expenses);
    }
    @Test void allImageModesRejectForeignAndUnknownCurrencyConsistently() throws Exception {
        for (String source : new String[] {"RECEIPT", "CARD", "SMS"}) {
            for (String currency : new String[] {"USD", "EUR", "JPY", null}) {
                var raw = (ObjectNode) json.readTree(fixture("valid.json"));
                if (currency == null) raw.putNull("currency"); else raw.put("currency", currency);
                modelJson(raw.toString(), "stop");
                var response = analyze(422, 2, 2, source);
                assertEquals(currency == null ? "CURRENCY_UNCERTAIN" : "UNSUPPORTED_CURRENCY", response.get("code").asText());
                assertTrue(response.get("message").asText().contains(ForeignCurrencyConverter.WON_IMAGE_GUIDE));
                assertTrue(response.get("data").isNull());
            }
        }
        context.getBean(org.springframework.test.web.client.MockRestServiceServer.class).verify();
        verifyNoInteractions(expenses);
    }
    @Test void mixedCurrencyCardAndSmsBatchesReturnNoPartialReview() throws Exception {
        for (String source : new String[] {"CARD", "SMS"}) {
            var raw = source.equals("CARD") ? cardBatch() : (ObjectNode) json.readTree(fixture("sms-multiple-payments.json"));
            var foreign = (ObjectNode) raw.withArray("transactions").get(1);
            if (source.equals("CARD")) foreign.put("currency", "USD"); else foreign.put("c", "USD");
            modelJson(raw.toString(), "stop");
            var response = analyze(422, 2, 2, source);
            assertEquals("UNSUPPORTED_CURRENCY", response.get("code").asText());
            assertTrue(response.get("data").isNull());
        }
        verifyNoInteractions(expenses);
    }
    @Test void englishNamedWonReceiptIsAcceptedWithoutConversion() throws Exception {
        var raw = (ObjectNode) json.readTree(fixture("valid.json"));
        raw.put("englishReceipt", true); raw.put("merchantName", "Coffee Shop");
        modelJson(raw.toString(), "stop");
        var data = analyze(200).get("data");
        assertEquals(5000, data.get("totalAmount").asLong());
        assertTrue(data.get("currencyConversion").isNull());
        verifyNoInteractions(expenses);
    }
    @Test void dollarEvidenceOverridesAnIncorrectNonpaymentClassificationForEveryImageMode() throws Exception {
        for (String source : new String[] {"RECEIPT", "CARD", "SMS"}) {
            modelJson("""
                    {"s":false,"n":0,"e":false,"p":false,"c":"USD","i":2,
                     "t":[],"r":"NON_PAYMENT_SMS"}
                    """, "stop");
            var response = analyze(422, 2, 2, source);
            assertEquals("UNSUPPORTED_CURRENCY", response.get("code").asText());
            assertTrue(response.get("message").asText().contains("달러(USD)"));
            assertFalse(response.get("message").asText().contains("분실 접수"));
            assertTrue(response.get("data").isNull());
        }
        verifyNoInteractions(expenses);
    }
    @Test void nestedUsdApprovalAndExplicitForeignReasonAlsoOverrideNonpaymentFlags() throws Exception {
        modelJson("""
                {"s":false,"n":0,"e":false,"p":false,"i":2,"r":"NON_PAYMENT_SMS",
                 "t":[{"c":"US$","m":"스위스 origin c","d":"12/23 18:54","a":1.18,"f":"HIGH","k":null},
                      {"c":"USD","m":"스위스 origin c","d":"12/23 18:54","a":21.82,"f":"HIGH","k":null}]}
                """, "stop");
        assertEquals("UNSUPPORTED_CURRENCY", analyze(422, 2, 2, "SMS").get("code").asText());
        modelJson("{\"s\":false,\"n\":0,\"i\":2,\"r\":\"FOREIGN_CURRENCY\"}", "stop");
        assertEquals("UNSUPPORTED_CURRENCY", analyze(422, 2, 2, "SMS").get("code").asText());
        verifyNoInteractions(expenses);
    }
    @Test void uncertainSmsIsNotAssertedToBeALostCardNoticeAndOtherReasonsRemainDistinct() throws Exception {
        modelJson("{\"s\":false,\"n\":0,\"i\":2}", "stop");
        assertEquals("SMS_PAYMENT_UNCONFIRMED", analyze(422, 2, 2, "SMS").get("code").asText());
        String[][] reasons = {{"UNREADABLE", "IMAGE_UNREADABLE"},
                {"SOURCE_TYPE_MISMATCH", "SOURCE_TYPE_MISMATCH"}, {"CURRENCY_UNCERTAIN", "CURRENCY_UNCERTAIN"}};
        for (var reason : reasons) {
            modelJson("{\"s\":false,\"r\":\"" + reason[0] + "\"}", "stop");
            assertEquals(reason[1], analyze(422, 2, 2, "SMS").get("code").asText());
        }
        verifyNoInteractions(expenses);
    }
    @Test void lowConfidenceReturnsWarningsWithoutAutomaticallySaving() throws Exception {
        sample("low-confidence.json", "stop");
        var response = analyze(200).get("data");
        assertEquals("LOW", response.get("confidence").asText());
        assertFalse(response.get("warnings").isEmpty());
        verifyNoInteractions(expenses); verify(model).call(any(Prompt.class));
    }
    @Test void missingValuesAreFlaggedAndCannotBeSavedBeforeCorrection() throws Exception {
        sample("missing-fields.json", "stop");
        var response = analyze(200).get("data");
        assertEquals("LOW", response.get("confidence").asText());
        assertFalse(response.get("itemsComplete").asBoolean());
        assertTrue(response.get("merchantName").isNull());
        verifyNoInteractions(expenses);
        var bad = (ObjectNode) json.readTree(fixture("reviewed-expense.json"));
        bad.putNull("merchantName"); bad.putNull("spentAt"); bad.putNull("totalAmount");
        save(bad, 400); verifyNoInteractions(expenses);
    }
    @Test void amountMismatchRequiresReviewAndRejectsInconsistentSave() throws Exception {
        sample("amount-mismatch.json", "stop");
        var response = analyze(200).get("data");
        assertNotEquals("HIGH", response.get("confidence").asText());
        assertTrue(response.get("warnings").toString().contains("합계"));
        verifyNoInteractions(expenses);
        when(expenses.countAvailableChildren(eq(7L), anySet())).thenReturn(1);
        var bad = (ObjectNode) json.readTree(fixture("reviewed-expense.json"));
        bad.put("totalAmount", 8000);
        save(bad, 400);
        verify(expenses, never()).insertExpense(anyLong(), any());
        verify(expenses, never()).insertItems(anyLong(), anyList());
    }
    @Test void lengthFinishReasonRejectsTruncatedJsonInsteadOfReturningPartialData() throws Exception {
        sample("truncated.txt", "length");
        var response = analyze(502);
        assertEquals("AI_OUTPUT_LIMIT", response.get("code").asText());
        assertTrue(response.get("data").isNull());
        verifyNoInteractions(expenses); verify(model).call(any(Prompt.class));
    }
    @Test void transportFailureIsReportedWithoutAutomaticRetryOrSave() throws Exception {
        when(model.call(any(Prompt.class))).thenThrow(new ResourceAccessException("fixture transport failure", new IOException("fixture only")));
        var response = analyze(502);
        assertEquals("AI_REQUEST_FAILED", response.get("code").asText());
        verifyNoInteractions(expenses); verify(model, times(1)).call(any(Prompt.class));
    }
    @Test void reviewedValuesAreTheOnlyValuesPassedToPersistenceAfterExplicitSave() throws Exception {
        sample("valid.json", "stop");
        var original = analyze(200).get("data");
        assertEquals(5000, original.get("totalAmount").asLong());
        verifyNoInteractions(expenses);
        var reviewed = (ObjectNode) json.readTree(fixture("reviewed-expense.json"));
        when(expenses.countAvailableChildren(eq(7L), anySet())).thenReturn(1);
        when(expenses.lastExpenseId()).thenReturn(321L);
        var response = save(reviewed, 201);
        assertEquals(321, response.at("/data/expenseId").asLong());
        var saved = ArgumentCaptor.forClass(CreateRequest.class);
        verify(expenses).insertExpense(eq(7L), saved.capture());
        assertEquals("검수 후 상점", saved.getValue().merchantName());
        assertEquals(7000, saved.getValue().totalAmount().longValueExact());
        assertEquals("수정한 상품", saved.getValue().items().get(0).itemName());
        verify(expenses).insertItems(321L, saved.getValue().items());
        verify(expenses).saveRequest(eq(7L), anyString(), anyString(), eq(321L));
        verify(model, times(1)).call(any(Prompt.class));
    }
}
