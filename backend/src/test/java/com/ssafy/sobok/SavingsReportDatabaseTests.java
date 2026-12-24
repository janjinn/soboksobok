package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.ai.chat.model.*;
import org.springframework.ai.chat.messages.*;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.mock.web.MockHttpSession;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.sobok.ai.*;
import com.ssafy.sobok.controller.SavingsReportController;
import com.ssafy.sobok.dto.SavingsReportDtos.*;
import com.ssafy.sobok.mapper.SavingsReportMapper;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.*;

/** Isolated real MySQL; model responses are mocked and cannot consume GMS credits. */
@EnabledIfSystemProperty(named="sobok.mysql.it",matches="true")
class SavingsReportDatabaseTests {
    @Configuration
    @Import({TransactionAggregationIntegrationTests.TestConfig.class,SavingsReportController.class,
        SavingsReportOrchestrator.class,SavingsReportPolicy.class,SavingsReportSchema.class})
    static class Config {
        @Bean ChatModel reportModel() { return mock(ChatModel.class); }
        @Bean SavingsReportAgents agents(ChatModel reportModel,ObjectMapper json,SavingsReportPolicy policy) {
            return new SavingsReportAgents(reportModel,json,new AiAvailability(true,"fixture","http://127.0.0.1:1","fixture"),policy,"fixture","fixture-analysis",200,400,800);
        }
        @Bean(name="savingsReportExecutor") java.util.concurrent.Executor executor() { return Runnable::run; }
    }
    AnnotationConfigWebApplicationContext context;
    JdbcTemplate db; SavingsReportOrchestrator reports;SavingsReportMapper mapper;ChatModel model;ObjectMapper json;MockMvc mvc;
    long owner,other,category;MockHttpSession session;
    @BeforeEach void setup() {
        context=new AnnotationConfigWebApplicationContext();context.setServletContext(new MockServletContext());context.register(Config.class);context.refresh();
        db=context.getBean(JdbcTemplate.class);reports=context.getBean(SavingsReportOrchestrator.class);mapper=context.getBean(SavingsReportMapper.class);
        model=context.getBean(ChatModel.class);json=context.getBean(ObjectMapper.class);
        mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean("springSecurityFilterChain",jakarta.servlet.Filter.class)).build();
        category=db.queryForObject("SELECT category_id FROM categories WHERE user_id IS NULL AND name='배달'",Long.class);
        owner=user();other=user();session=session(owner);
    }
    long user() {
        String login="report_"+UUID.randomUUID().toString().replace("-","");
        db.update("INSERT INTO users(login_id,password_hash) VALUES (?, 'fixture')",login);
        return db.queryForObject("SELECT user_id FROM users WHERE login_id=?",Long.class,login);
    }
    MockHttpSession session(long id) {
        var p=new SobokPrincipal(id,"fixture","fixture");var s=new MockHttpSession();
        s.setAttribute(SPRING_SECURITY_CONTEXT_KEY,new SecurityContextImpl(UsernamePasswordAuthenticationToken.authenticated(p,null,p.getAuthorities())));return s;
    }
    long payment(long user,String merchant,String date,long amount) {
        db.update("INSERT INTO expenses(user_id,category_id,merchant_name,spent_at,total_amount,transaction_type,spending_type,source_type) VALUES (?,?,?,?,?,'PAYMENT','VARIABLE','MANUAL')",user,category,merchant,date,amount);
        return db.queryForObject("SELECT MAX(expense_id) FROM expenses WHERE user_id=?",Long.class,user);
    }
    ChatResponse tool(String name,String args) { return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content("").toolCalls(List.of(new AssistantMessage.ToolCall("id","function",name,args))).build(),ChatGenerationMetadata.builder().finishReason("tool_calls").build()))); }
    void modelSuccess() {
        when(model.call(any(Prompt.class))).thenReturn(tool("analyze_and_simulate","{\"categoryIds\":["+category+"],\"focus\":\"배달 점검\"}"),
            tool("simulate_savings","{\"findings\":[{\"categoryId\":"+category+",\"text\":\"배달 예산을 점검해요\"}],\"scenarios\":[{\"categoryId\":"+category+",\"percent\":10}]}"),
            new ChatResponse(List.of(new Generation(new AssistantMessage("{\"summary\":\"필수 소비를 유지하며 예산을 정해요\",\"analysis\":[{\"categoryId\":"+category+",\"text\":\"배달 지출을 점검해요\"}],\"actions\":[{\"scenarioId\":\"S1\",\"title\":\"예산 정하기\",\"how\":\"선택 가능한 소비부터 예산을 정해요\"}]}"),ChatGenerationMetadata.builder().finishReason("stop").build()))));
    }
    @AfterEach void cleanup() {
        if(db!=null && owner>0) for(long id:new long[]{owner,other}) {
            db.update("UPDATE expense_items i JOIN expenses e ON e.expense_id=i.expense_id SET i.original_item_id=NULL WHERE e.user_id=?",id);
            db.update("DELETE i FROM expense_items i JOIN expenses e ON e.expense_id=i.expense_id WHERE e.user_id=?",id);
            db.update("UPDATE expenses SET original_expense_id=NULL WHERE user_id=?",id);
            db.update("DELETE FROM expenses WHERE user_id=?",id);db.update("DELETE FROM monthly_goals WHERE user_id=?",id);db.update("DELETE FROM users WHERE user_id=?",id);
            assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM savings_report_jobs WHERE user_id=?",Integer.class,id));
            assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM consumption_reflections WHERE user_id=?",Integer.class,id));
        }
        if(context!=null)context.close();
    }
    @Test void firstBaselineThenLatestEarlierMonthAndPreviousMonthUseRealOwnedRecordsAndFeedback() {
        long firstExpense=payment(owner,"반복 상점","2025-01-02 12:00:00",50000);
        payment(other,"다른 사용자 전월","2025-02-02 23:00:00",900000);
        modelSuccess();reports.generate(other,"2025-02");
        payment(owner,"미래 기록","2025-04-02 23:00:00",10000);
        when(model.call(any(Prompt.class))).thenReturn(
            tool("analyze_and_simulate","{\"categoryIds\":["+category+"],\"focus\":\"단발 구매\"}"),
            tool("simulate_savings","{\"findings\":[{\"categoryId\":"+category+",\"text\":\"추가 구매 전 필요를 확인합니다.\"}],\"scenarios\":[]}"),
            new ChatResponse(List.of(new Generation(new AssistantMessage("{\"summary\":\"추가 구매에 유의합니다.\",\"analysis\":[{\"categoryId\":"+category+",\"text\":\"다음 구매 전 필요를 확인합니다.\"}],\"actions\":[]}")))));
        var first=reports.generate(owner,"2025-01");first=reports.get(owner,first.id());
        assertEquals("BASELINE",first.comparison().mode());assertNull(first.comparison().referenceMonth());assertTrue(first.comparison().notice().contains("첫 기준 리포트"));
        reports.answer(owner,first.id(),first.questions().get(0).id(),"REGRETTED");
        payment(owner,"반복 상점","2025-03-02 23:00:00",50000);
        payment(owner,"반복 상점","2025-03-04 22:00:00",30000);
        modelSuccess();var march=reports.generate(owner,"2025-03");march=reports.get(owner,march.id());
        assertEquals("READY",march.status());assertEquals("LATEST_AVAILABLE",march.comparison().mode());
        assertEquals("2025-01",march.comparison().referenceMonth());assertEquals(50000,march.comparison().referenceTotal());
        assertEquals("2025-01",march.previousReport().month());assertFalse(march.previousReport().analysis().isEmpty());assertTrue(march.previousReport().advice().isEmpty());
        var comparison=march.comparison().categories().get(0);
        assertEquals(50000,comparison.referenceAmount());assertEquals(1,comparison.reference().purchaseCount());
        assertEquals("REGRETTED",comparison.feedback().get(0).choice());assertEquals("2025-01",comparison.feedback().get(0).sourceMonth());
        assertEquals(2,march.details().get(0).pattern().activeDays());assertEquals("늦은 밤",march.details().get(0).pattern().times().get(0).label());
        assertFalse(reports.latest(owner,"2025-03").changed());
        db.update("UPDATE expenses SET spent_at='2025-01-02 18:00:00' WHERE expense_id=? AND user_id=?",firstExpense,owner);
        assertTrue(reports.latest(owner,"2025-03").changed());
        payment(owner,"진짜 전월 기록","2025-02-05 12:00:00",10000);
        modelSuccess();var updated=reports.generate(owner,"2025-03");updated=reports.get(owner,updated.id());
        assertEquals("PREVIOUS_MONTH",updated.comparison().mode());assertEquals("2025-02",updated.comparison().referenceMonth());
        assertEquals(10000,updated.comparison().referenceTotal());assertTrue(updated.comparison().categories().get(0).feedback().isEmpty());
        assertEquals("2025-01",updated.previousReport().month());
        assertFalse(reports.latest(owner,"2025-03").changed());
        modelSuccess();reports.generate(owner,"2025-02");
        assertTrue(reports.latest(owner,"2025-03").changed());
        modelSuccess();var revised=reports.generate(owner,"2025-03");revised=reports.get(owner,revised.id());
        assertEquals("2025-02",revised.previousReport().month());
    }
    @Test void realJobCacheQuizAndNextMonthReflectionPersistWithOwnershipAndNoCurrentMonthLeak() throws Exception {
        payment(owner,"가게 A","2025-01-02 12:00:00",50000);
        payment(owner,"가게 B","2025-01-03 12:00:00",10000);
        payment(owner,"가게 C","2025-01-04 12:00:00",10000);
        payment(other,"다른 사용자","2025-01-04 12:00:00",900000);
        modelSuccess();
        var created=reports.generate(owner,"2025-01");var ready=reports.get(owner,created.id());
        assertEquals("READY",ready.status());assertEquals(70000,ready.baseline().overview().totalAmount());assertEquals(3,ready.requiredAnswers());
        assertEquals(3,ready.result().calls());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM savings_report_jobs WHERE user_id=?",Integer.class,owner));
        assertFalse(reports.latest(owner,"2025-01").changed());
        var metadataResponse=mvc.perform(get("/api/savings-reports").param("month","2025-01").session(session)).andReturn().getResponse();
        assertEquals(200,metadataResponse.getStatus());
        var metadata=json.readTree(metadataResponse.getContentAsByteArray()).get("data");
        assertFalse(metadata.has("result"));assertFalse(metadata.has("baseline"));assertFalse(metadata.has("questions"));
        assertFalse(metadata.get("changed").asBoolean());
        var first=ready.questions().get(0);
        var csrfResponse=mvc.perform(get("/api/users/csrf").session(session)).andReturn().getResponse();
        var csrf=json.readTree(csrfResponse.getContentAsByteArray()).get("data");
        assertEquals(403,mvc.perform(put("/api/savings-reports/"+ready.id()+"/quiz/"+first.id()+"/answer").session(session).contentType("application/json").content("{\"choice\":\"ESSENTIAL\"}")).andReturn().getResponse().getStatus());
        assertEquals(200,mvc.perform(put("/api/savings-reports/"+ready.id()+"/quiz/"+first.id()+"/answer").session(session)
            .header(csrf.get("headerName").asText(),csrf.get("token").asText()).contentType("application/json").content("{\"choice\":\"ESSENTIAL\"}")).andReturn().getResponse().getStatus());
        reports.answer(owner,ready.id(),ready.questions().get(1).id(),"SATISFIED");reports.answer(owner,ready.id(),ready.questions().get(2).id(),"REGRETTED");
        assertEquals(3,reports.get(owner,ready.id()).answered());
        reports.answer(owner,ready.id(),first.id(),"ESSENTIAL");
        assertEquals(3,reports.get(owner,ready.id()).answered());
        assertThrows(com.ssafy.sobok.exception.ApiException.class,() -> reports.answer(owner,ready.id(),"Q_NOT_IN_REPORT","ESSENTIAL"));
        assertTrue(mapper.reflections(owner,"2025-01","2024-10").isEmpty());
        assertEquals(3,mapper.reflections(owner,"2025-02","2024-11").size());
        assertThrows(com.ssafy.sobok.exception.ApiException.class,() -> reports.get(other,ready.id()));
        assertEquals(404,mvc.perform(get("/api/savings-reports/"+ready.id()).session(session(other))).andReturn().getResponse().getStatus());
        assertTrue(reports.generate(owner,"2025-01").cached());verify(model,times(3)).call(any(Prompt.class));
        assertFalse(reports.latest(owner,"2025-01").changed(),"Current-month quiz answers must not mark the current report stale");
        db.update("INSERT INTO monthly_goals(user_id,goal_month,target_amount) VALUES (?,'2025-01-01',50000)",owner);
        assertTrue(reports.latest(owner,"2025-01").changed(),"A changed goal must offer an update");
        db.update("DELETE FROM monthly_goals WHERE user_id=?",owner);
        assertFalse(reports.latest(owner,"2025-01").changed());
        payment(owner,"추가 소비","2025-01-05 12:00:00",1000);
        assertTrue(reports.latest(owner,"2025-01").changed(),"A new expense must offer an update");
        verify(model,times(3)).call(any(Prompt.class));
        payment(owner,"가게 A","2025-02-02 12:00:00",20000);payment(owner,"가게 B","2025-02-03 12:00:00",20000);
        modelSuccess();var feb=reports.generate(owner,"2025-02");
        var stored=json.readValue(mapper.find(owner,feb.id()).snapshotJson(),Snapshot.class);
        assertEquals(20000,stored.candidates().get(0).protectedAmount());
        assertEquals(1,stored.candidates().get(0).essential());
        // Same input creates no duplicate job; next month's new input invokes the agents once.
        verify(model,times(6)).call(any(Prompt.class));
        db.update("DELETE FROM users WHERE user_id=?",user());
    }
    @Test void mixedReceiptOnlyContributesVariableItemsToAdviceWhileBudgetIncludesWholePayment() throws Exception {
        long receipt=payment(owner,"복합 상점","2025-01-05 12:00:00",100000);
        db.update("""
            INSERT INTO expense_items(expense_id,category_id,item_name,quantity,unit_price,item_amount,spending_type)
            VALUES (?,?,'정기 이용료',1,80000,80000,'FIXED'),(?,?,'추가 이용권',1,20000,20000,'VARIABLE')
            """,receipt,category,receipt,category);
        reports.generate(owner,"2025-01");
        var job=mapper.latest(owner,"2025-01");
        var snapshot=json.readValue(job.snapshotJson(),Snapshot.class);
        assertEquals(100000,snapshot.baseline().overview().totalAmount());
        assertEquals(20000,snapshot.candidates().getFirst().amount());
        var detail=snapshot.details().getFirst();
        assertEquals(20000,detail.observedAmount());
        assertEquals("추가 이용권",detail.purchases().getFirst().items());
    }
    @Test void itemEvidenceRetainsSignedDiscountsAndSubtractsLinkedPartialRefundsWithoutDuplicatingPayments() throws Exception {
        long original=payment(owner,"문구상점","2025-01-02 12:00:00",15000);
        db.update("INSERT INTO expense_items(expense_id,category_id,item_name,quantity,unit_price,item_amount,spending_type) VALUES (?,?,'A6 노트',2,10000,20000,'VARIABLE'),(?,?,'할인',1,-5000,-5000,'VARIABLE')",original,category,original,category);
        long item=db.queryForObject("SELECT item_id FROM expense_items WHERE expense_id=? AND item_name='A6 노트'",Long.class,original);
        db.update("INSERT INTO expenses(user_id,original_expense_id,merchant_name,spent_at,total_amount,transaction_type,source_type) VALUES (?,?,'부분환불','2025-01-03 12:00:00',10000,'REFUND','MANUAL')",owner,original);
        long refund=db.queryForObject("SELECT MAX(expense_id) FROM expenses WHERE user_id=?",Long.class,owner);
        db.update("INSERT INTO expense_items(expense_id,category_id,original_item_id,item_name,quantity,unit_price,item_amount,spending_type) VALUES (?,?,?,'A6 노트',1,10000,10000,'VARIABLE')",refund,category,item);
        payment(other,"타인 거래","2025-01-02 12:00:00",900000);
        var trades=mapper.trades(owner,LocalDateTime.of(2025,1,1,0,0),LocalDateTime.of(2025,2,1,0,0));
        assertEquals(1,trades.size());assertEquals(5000,trades.get(0).netAmount());assertEquals(5000,trades.get(0).categoryAmount());
        assertTrue(trades.get(0).itemNames().contains("A6 노트"));assertTrue(trades.get(0).itemNames().contains("할인"));
        payment(owner,"다른 상점","2025-01-05 12:00:00",50000);
        modelSuccess();var created=reports.generate(owner,"2025-01");var ready=reports.get(owner,created.id());
        assertEquals("READY",ready.status());assertEquals(2,ready.details().get(0).purchaseCount());
        assertEquals(55000,ready.details().get(0).observedAmount());
        assertTrue(json.readValue(mapper.find(owner,created.id()).snapshotJson(),Snapshot.class).details().get(0).purchases().stream().anyMatch(p -> p.items()!=null && p.items().contains("A6 노트")));
    }
    @Test void refundExclusionDeletedTransactionsChangedInputsAndEmptyDataAreHandledWithoutInventingQuiz() {
        var empty=reports.generate(owner,"2025-01");assertEquals("FALLBACK",empty.status());assertEquals(0,empty.requiredAnswers());verifyNoInteractions(model);
        long id=payment(owner,"환불됨","2025-01-02 12:00:00",10000);
        db.update("INSERT INTO expenses(user_id,original_expense_id,merchant_name,spent_at,total_amount,transaction_type,source_type) VALUES (?,?,'환불','2025-01-03 12:00:00',10000,'REFUND','MANUAL')",owner,id);
        var trades=mapper.trades(owner,LocalDateTime.of(2025,1,1,0,0),LocalDateTime.of(2025,2,1,0,0));assertTrue(trades.isEmpty());
        payment(owner,"새 결제","2025-01-04 12:00:00",20000);modelSuccess();
        var next=reports.generate(owner,"2025-01");assertNotEquals(empty.id(),next.id());assertEquals(1,next.requiredAnswers());
        reports.answer(owner,next.id(),next.questions().get(0).id(),"ESSENTIAL");
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM consumption_reflections WHERE user_id=?",Integer.class,owner));
        db.update("DELETE FROM expenses WHERE user_id=? AND merchant_name='새 결제'",owner);
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM consumption_reflections WHERE user_id=?",Integer.class,owner));
        assertThrows(com.ssafy.sobok.exception.ApiException.class,() -> reports.answer(owner,next.id(),next.questions().get(0).id(),"ESSENTIAL"));
    }
    @Test void unfinishedJobsAreReusedAcrossReloadsBlockExtraGenerationAndRecoverAfterRestartTimeout() {
        var created=reports.generate(owner,"2025-01");
        db.update("UPDATE savings_report_jobs SET status='RUNNING' WHERE id=?",created.id());
        assertEquals(created.id(),reports.generate(owner,"2025-01").id());
        var busy=assertThrows(com.ssafy.sobok.exception.ApiException.class,() -> reports.generate(owner,"2025-02"));
        assertEquals("REPORT_ALREADY_RUNNING",busy.getCode());
        db.update("UPDATE savings_report_jobs SET created_at=? WHERE id=?",LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusMinutes(5),created.id());
        assertEquals("FALLBACK",reports.get(owner,created.id()).status());
        assertEquals("REPORT_TIMEOUT",mapper.find(owner,created.id()).errorCode());
        assertEquals(0,mapper.finish(owner,created.id(),"READY","{}",null));
        assertEquals("FALLBACK",reports.get(owner,created.id()).status());
        verifyNoInteractions(model);
    }
    @Test void missingReportTablesAndOldOrderingColumnAreBootstrappedWithoutChangingExpenseData() {
        payment(owner,"보존할 거래","2025-01-02 12:00:00",10000);
        int before=db.queryForObject("SELECT COUNT(*) FROM expenses",Integer.class);
        db.execute("DROP TABLE consumption_reflections");
        db.execute("DROP TABLE savings_report_jobs");
        var dataSource=context.getBean(javax.sql.DataSource.class);
        var schema=new SavingsReportSchema(dataSource);
        schema.ensureReady();schema.ensureReady();
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('savings_report_jobs','consumption_reflections')",Integer.class));
        db.execute("ALTER TABLE savings_report_jobs DROP COLUMN sequence_id");
        new SavingsReportSchema(dataSource).ensureReady();
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='savings_report_jobs' AND column_name='sequence_id'",Integer.class));
        assertEquals(before,db.queryForObject("SELECT COUNT(*) FROM expenses",Integer.class));
    }
}
