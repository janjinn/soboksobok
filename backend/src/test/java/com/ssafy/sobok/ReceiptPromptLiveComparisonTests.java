package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.*;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.*;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.retry.support.RetryTemplate;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.ssafy.sobok.ai.*;
import com.ssafy.sobok.domain.SourceType;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.AiExtraction;
import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.service.ForeignCurrencyConverter;

/** Opt-in paid comparison only. Uses production image preparation/parser and never accesses a DB. */
@EnabledIfSystemProperty(named="sobok.receipt.live",matches="true")
class ReceiptPromptLiveComparisonTests {
    private static final String CATEGORIES="{식비:{10:우유·유제품,11:채소,12:과일,13:반찬,14:기타 식품},문구:{20:문구류},기타:{30:기타 지출}}";
    @Test void compareSameImagesWithBaselineAndMdPrompt() throws Exception {
        String key=System.getenv("GMS_KEY"),base=System.getenv("GMS_BASE_URL");
        assertNotNull(key,"GMS_KEY required");assertNotNull(base,"GMS_BASE_URL required");
        String model=System.getProperty("sobok.receipt.live-model",Objects.toString(System.getenv("GMS_MODEL"),"gpt-4.1-mini"));
        var api=OpenAiApi.builder().apiKey(key).baseUrl(base).completionsPath("/v1/chat/completions").build();
        var real=OpenAiChatModel.builder().openAiApi(api).defaultOptions(OpenAiChatOptions.builder().model(model).build())
            .retryTemplate(RetryTemplate.builder().maxAttempts(1).build()).build();
        var json=new ObjectMapper().registerModule(new JavaTimeModule()).disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        var results=new ArrayList<Map<String,Object>>();
        var output=Path.of(System.getProperty("sobok.receipt.live-output","target/receipt-md-live-comparison.json"));
        var images=List.of(System.getProperty("sobok.receipt.live-images","영수증테스트.jpg,영수증3.jpg,영수증4.jpg,메뉴판.jpg").split(","));
        var variants=List.of(System.getProperty("sobok.receipt.live-variants","baseline,md").split(","));
        String userImage=System.getProperty("sobok.receipt.user-image","");
        String userName=userImage.isBlank()?"":Path.of(userImage).getFileName().toString();
        assertTrue(images.stream().allMatch(i -> List.of("영수증테스트.jpg","영수증3.jpg","영수증4.jpg","메뉴판.jpg").contains(i) || i.equals(userName)));
        assertTrue(variants.stream().allMatch(v -> List.of("baseline","md").contains(v)));
        var directory=Path.of(System.getProperty("sobok.receipt.images","../.."));
        for(String image:images) {
            for(String variant:variants) {
                var response=new AtomicReference<ChatResponse>();
                var request=new AtomicReference<Prompt>();
                var measured=mock(ChatModel.class);
                when(measured.call(any(Prompt.class))).thenAnswer(inv -> {
                    var sent=inv.getArgument(0,Prompt.class);request.set(sent);
                    var result=real.call(sent);response.set(result);return result;
                });
                var prompt=new ClassPathResource(variant.equals("baseline")?"prompts/receipt-baseline.txt":"prompts/expense-analysis.txt");
                var client=new ExpenseAiClient(ChatClient.builder(measured),json,prompt,
                    new AiAvailability(true,key,base,model),new ForeignCurrencyConverter(),1200,500,240);
                var entry=new LinkedHashMap<String,Object>();entry.put("image",image);entry.put("variant",variant);
                long start=System.nanoTime();
                try {
                    String type=image.toLowerCase(Locale.ROOT).endsWith(".png")?"image/png":"image/jpeg";
                    Path imagePath=image.equals(userName)?Path.of(userImage):directory.resolve(image);
                    var data=client.extract(new MockMultipartFile("image",image,type,Files.readAllBytes(imagePath)),type,SourceType.RECEIPT,CATEGORIES);
                    entry.put("extractions",data);entry.put("checks",image.equals(userName) && Boolean.getBoolean("sobok.receipt.long-ground-truth")?longChecks(data.getFirst()):checks(image,data.getFirst()));
                } catch(ApiException error) {
                    entry.put("errorCode",error.getCode());
                    entry.put("checks",Map.of("expectedRejection",image.equals("메뉴판.jpg") && error.getCode().equals("UNSUPPORTED_IMAGE")));
                    if(error.getCode().contains("AUTH") || error.getCode().contains("RATE_LIMIT") || error.getCode().contains("NOT_CONFIGURED"))throw new IllegalStateException("Live comparison stopped: "+error.getCode());
                }
                if(request.get()!=null) {
                    entry.put("outputCap",((OpenAiChatOptions)request.get().getOptions()).getMaxCompletionTokens());
                    entry.put("imageViewCount",request.get().getUserMessage().getMedia().size());
                }
                entry.put("elapsedMs",(System.nanoTime()-start)/1_000_000);
                if(response.get()!=null && response.get().getMetadata().getUsage()!=null) {
                    var usage=response.get().getMetadata().getUsage();entry.put("inputTokens",usage.getPromptTokens());entry.put("outputTokens",usage.getCompletionTokens());
                    entry.put("rawText",response.get().getResult().getOutput().getText());
                }
                verify(measured,times(1)).call(any(Prompt.class));results.add(entry);
                json.writerWithDefaultPrettyPrinter().writeValue(output.toFile(),Map.of("model",model,"normalOutputCap",1200,"calls",results.size(),"dbAccess",false,"results",results));
                System.out.println("RECEIPT_COMPARISON "+json.writeValueAsString(Map.of("image",image,"variant",variant,"checks",entry.get("checks"),"elapsedMs",entry.get("elapsedMs"))));
            }
        }
        assertEquals(images.size()*variants.size(),results.size()); // Semantic scores are measurements, not silently asserted equivalence.
    }
    private Map<String,Boolean> checks(String image,AiExtraction result) {
        var checks=new LinkedHashMap<String,Boolean>();
        var items=result.items()==null?List.<com.ssafy.sobok.dto.ExpenseAnalysisDtos.ExtractedItem>of():result.items();
        var amounts=items.stream().map(i -> i.itemAmount()==null?"null":i.itemAmount().toString()).sorted().toList();
        if(image.equals("영수증테스트.jpg")) {
            checks.put("printedDateTime",java.time.LocalDateTime.of(2015,11,3,16,31,53).equals(result.spentAt()));
            checks.put("printedTotal8560",number(result.totalAmount(),8560));
            checks.put("sixPrintedAmounts",amounts.equals(List.of("1280","1350","1380","3300","500","750")));
            checks.put("sixQuantitiesOne",items.size()==6 && items.stream().allMatch(i -> number(i.quantity(),1)));
            String names=items.stream().map(i -> Objects.toString(i.itemName(),"").replaceAll("\\s+","")).reduce("",String::concat);
            checks.put("milkName",names.contains("굿모닝우유"));checks.put("onionName",names.contains("양파"));checks.put("perillaName",names.contains("깻잎"));
        } else if(image.equals("영수증3.jpg")) {
            checks.put("missingTotalBlank",result.totalAmount()==null);
            checks.put("matchesPriorReviewAmounts",amounts.equals(List.of("0","0","12500","5800","5800")));
            checks.put("matchesPriorReviewSum24100",items.stream().mapToLong(i -> i.itemAmount()==null?0:i.itemAmount()).sum()==24100);
        } else if(image.equals("영수증4.jpg")) {
            checks.put("printedDateTime",java.time.LocalDateTime.of(2020,10,28,16,57,16).equals(result.spentAt()));
            checks.put("printedUnitPrice8000",!items.isEmpty() && number(items.getFirst().unitPrice(),8000));
            checks.put("printedTotal29200",number(result.totalAmount(),29200));
            checks.put("firstRow6000",!items.isEmpty() && number(items.getFirst().itemAmount(),6000) && number(items.getFirst().quantity(),1));
            checks.put("eightPrintedAmounts",amounts.equals(List.of("100","1200","2800","3200","400","6000","7000","8500")));
        } else checks.put("expectedRejection",false);
        return checks;
    }
    private Map<String,Boolean> longChecks(AiExtraction result) {
        var items=result.items()==null?List.<com.ssafy.sobok.dto.ExpenseAnalysisDtos.ExtractedItem>of():result.items();
        List<Long> expected=List.of(300L,600L,800L,800L,600L,300L,800L,800L,400L,800L,400L,1300L,400L,400L,400L,400L,1200L,500L,600L,800L,400L,400L,400L,600L);
        var sum=items.stream().mapToLong(i -> i.itemAmount()==null?0:i.itemAmount()).sum();
        var quantity=items.stream().map(i -> i.quantity()==null?BigDecimal.ZERO:i.quantity()).reduce(BigDecimal.ZERO,BigDecimal::add);
        return Map.of("items24",items.size()==24,"quantity30",quantity.compareTo(BigDecimal.valueOf(30))==0,
            "lineAmountsInOrder",items.stream().map(i -> i.itemAmount()).toList().equals(expected),
            "itemSum14400",sum==14400,"printedTotal14400",number(result.totalAmount(),14400),"itemsComplete",Boolean.TRUE.equals(result.itemsComplete()),
            "printedDate",result.spentAt()!=null && result.spentAt().toLocalDate().equals(java.time.LocalDate.of(2020,5,20)));
    }
    private boolean number(Long value,long expected) { return value!=null && value==expected; }
    private boolean number(BigDecimal value,long expected) { return value!=null && value.compareTo(BigDecimal.valueOf(expected))==0; }
}
