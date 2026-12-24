package com.ssafy.sobok;

import java.nio.file.*;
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
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.ssafy.sobok.ai.*;
import com.ssafy.sobok.domain.SourceType;
import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.service.ForeignCurrencyConverter;
import static org.mockito.Mockito.*;

/** Explicitly approved five-image check: one call/image, no database connection. */
@EnabledIfSystemProperty(named="sobok.qa.images.live",matches="true")
class QaImageLiveTests {
    @Test void inspectFiveApprovedImages() throws Exception {
        String key=Objects.requireNonNull(System.getenv("GMS_KEY"));
        String base=Objects.requireNonNull(System.getenv("GMS_BASE_URL"));
        String model=Objects.toString(System.getenv("GMS_MODEL"),"gpt-4.1-mini");
        var api=OpenAiApi.builder().apiKey(key).baseUrl(base).completionsPath("/v1/chat/completions").build();
        var real=OpenAiChatModel.builder().openAiApi(api).defaultOptions(OpenAiChatOptions.builder().model(model).build())
            .retryTemplate(RetryTemplate.builder().maxAttempts(1).build()).build();
        var json=new ObjectMapper().registerModule(new JavaTimeModule());
        var results=new ArrayList<Map<String,Object>>();
        var approved=List.of("달러영수증01.jpeg","달러영수증02.jpg","긴영수증03.jpg","긴영수증01.jpg","카드내역04.jpg","카드내역02.png");
        String selected=System.getProperty("sobok.qa.image");
        String selectedImages=System.getProperty("sobok.qa.images");
        var images=selectedImages!=null?List.of(selectedImages.split(",")):(selected==null?approved.subList(0,5):List.of(selected));
        if(images.size()>5) throw new IllegalArgumentException("At most five explicitly approved calls per run");
        if(!approved.containsAll(images)) throw new IllegalArgumentException("Image is outside the approved sample set");
        var output=Path.of(System.getProperty("sobok.qa.output","target/qa-five-images-live.json"));
        for(String image:images) {
            var response=new AtomicReference<ChatResponse>();
            var request=new AtomicReference<Prompt>();
            var measured=mock(ChatModel.class);
            when(measured.call(any(Prompt.class))).thenAnswer(inv -> {
                var sent=inv.getArgument(0,Prompt.class);request.set(sent);
                var result=real.call(sent);response.set(result);return result;
            });
            var client=new ExpenseAiClient(ChatClient.builder(measured),json,new ClassPathResource("prompts/expense-analysis.txt"),
                new AiAvailability(true,key,base,model),new ForeignCurrencyConverter(),1200,500,240,2400);
            var entry=new LinkedHashMap<String,Object>();entry.put("image",image);entry.put("model",model);
            long start=System.nanoTime();
            try {
                var bytes=Files.readAllBytes(Path.of("../..").resolve(image));
                String contentType=image.endsWith(".png")?"image/png":"image/jpeg";
                var result=client.extract(new MockMultipartFile("image",image,contentType,bytes),contentType,
                    image.startsWith("카드")?SourceType.CARD:SourceType.RECEIPT,
                    "{식비:{11:장보기,12:카페·음료},쇼핑:{21:의류},통신·구독:{31:통신비},할인:{91:할인},기타:{99:분류되지 않은 지출}}");
                entry.put("extractions",result);
            } catch(ApiException e) {
                entry.put("errorCode",e.getCode());entry.put("message",e.getMessage());
                if(e.getCode().contains("AUTH")||e.getCode().contains("RATE_LIMIT")||e.getCode().contains("NOT_CONFIGURED")) throw e;
            }
            entry.put("elapsedMs",(System.nanoTime()-start)/1_000_000);
            if(request.get()!=null) {
                entry.put("outputCap",((OpenAiChatOptions)request.get().getOptions()).getMaxCompletionTokens());
                entry.put("imageViews",request.get().getUserMessage().getMedia().size());
            }
            if(response.get()!=null) {
                entry.put("rawText",response.get().getResult().getOutput().getText());
                var usage=response.get().getMetadata().getUsage();
                if(usage!=null) {entry.put("inputTokens",usage.getPromptTokens());entry.put("outputTokens",usage.getCompletionTokens());}
            }
            results.add(entry);
            json.writerWithDefaultPrettyPrinter().writeValue(output.toFile(),results);
        }
    }
}
