package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AiActionProposalMapper;
import com.itwangkai.mapper.AiMessageMapper;
import com.itwangkai.pojo.AiActionProposal;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * <p><b>真实模型端到端验证</b>——需要配置 {@code LLM_API_KEY} 才会执行。
 *
 * <p>默认跳过（{@link EnabledIfEnvironmentVariable}），因此不会影响日常
 * {@code mvn test}。当你想验证「LangChain4j 是否真的能调通模型并正确调用工具」时，
 * 按下面步骤手动运行：
 *
 * <pre>
 * # Git Bash
 * export LLM_API_KEY=sk-xxxxxx
 * export LLM_BASE_URL=https://api.deepseek.com/v1
 * export LLM_MODEL=deepseek-v4-flash
 * cd /f/AllBigProject/FruitProject/fruit-shop-backend
 * ./mvnw test -Dtest=AiLlmManualVerificationTest
 * </pre>
 *
 * <p><b>注意</b>：本测试会真实调用模型（产生 token 消耗）。它使用 Mock 的
 * 数据访问层，因此<b>不依赖数据库</b>——只验证模型能否正确决定「调用哪个工具」，
 * 不验证工具内部的 SQL 结果。工具的 SQL 正确性由 {@code AiQueryServiceTest} 覆盖。
 */
@EnabledIfEnvironmentVariable(named = "LLM_API_KEY", matches = ".+")
class AiLlmManualVerificationTest {

    private AiLlmAssistant assistant;

    private AiActionProposalMapper proposalMapper;

    @BeforeEach
    void setUp() {
        System.setProperty("langchain4j.http.clientBuilderFactory",
                "dev.langchain4j.http.client.jdk.JdkHttpClientBuilderFactory");
        MerchantContext.set("MERCHANT_MANUAL_TEST", "manual-test", "USER_MANUAL_TEST");
        MerchantContext.setAiSessionId("SESSION_MANUAL_1");
        proposalMapper = mock(AiActionProposalMapper.class);

        OpenAiChatModel model = OpenAiChatModel.builder()
                .baseUrl(System.getenv().getOrDefault("LLM_BASE_URL", "https://api.deepseek.com/v1"))
                .apiKey(System.getenv("LLM_API_KEY"))
                .modelName(System.getenv().getOrDefault("LLM_MODEL", "deepseek-v4-flash"))
                .maxTokens(4096)
                .temperature(0.3)
                .logRequests(true)
                .logResponses(true)
                .build();

        // 工具内部的查询走 Mock，返回固定数据，便于确认「模型确实调用了工具」
        AiQueryService queryService = mock(AiQueryService.class);
        when(queryService.queryData(anyString(), org.mockito.ArgumentMatchers.anyMap()))
                .thenReturn(java.util.Map.of(
                        "todaySales", "1234.56",
                        "todayOrderCount", 18,
                        "lowStockCount", 3,
                        "pendingShipmentCount", 5));

        ChatMemoryStore store = new ChatMemoryStore() {
            @Override
            public List<dev.langchain4j.data.message.ChatMessage> getMessages(Object memoryId) {
                return List.of();
            }

            @Override
            public void updateMessages(Object memoryId,
                                       List<dev.langchain4j.data.message.ChatMessage> messages) {
            }

            @Override
            public void deleteMessages(Object memoryId) {
            }
        };

        assistant = AiServices.builder(AiLlmAssistant.class)
                .chatModel(model)
                .tools(new AiLlmTools(queryService, mock(AiAnalyticsService.class), proposalMapper))
                .chatMemoryProvider(id -> MessageWindowChatMemory.builder()
                        .id(id)
                        .maxMessages(20)
                        .chatMemoryStore(store)
                        .build())
                .build();
    }

    @AfterEach
    void tearDown() {
        MerchantContext.clear();
    }

    @Test
    void 模型能完成一次普通对话() {
        String reply = assistant.chat("SESSION_MANUAL_1", "你好，你能做什么？");

        assertNotNull(reply);
        assertTrue(!reply.isBlank(), "模型应返回非空回复");
        System.out.println("【模型回复】" + reply);
    }

    @Test
    void 模型能调用只读工具并引用返回的数据() {
        String reply = assistant.chat("SESSION_MANUAL_2", "今天店铺经营情况怎么样？");

        assertNotNull(reply);
        System.out.println("【模型回复】" + reply);
        // Mock 返回 todaySales=1234.56；若模型回复中出现该数字，说明工具链路已打通
        assertTrue(reply.contains("1234") || reply.contains("18") || reply.contains("订单"),
                "模型应基于工具返回的数据作答，实际回复：" + reply);
    }

    /**
     * 写操作链路验证：模型应生成 pending 提案，而<b>不直接修改业务数据</b>。
     *
     * <p>这是「人在回路」设计的核心断言——工具层只落提案，真正执行要等商家确认。
     */
    @Test
    void 模型对修改类请求生成pending提案而不直接执行() {
        String reply = assistant.chat("SESSION_MANUAL_3", "把商品 P_TEST_1 的库存改成 88");

        assertNotNull(reply);
        System.out.println("【模型回复】" + reply);

        ArgumentCaptor<AiActionProposal> captor = ArgumentCaptor.forClass(AiActionProposal.class);
        verify(proposalMapper).insert(captor.capture());
        AiActionProposal saved = captor.getValue();

        assertTrue("pending".equals(saved.getStatus()),
                "写工具必须只落 pending 提案，实际：" + saved.getStatus());
        assertTrue(saved.getToolName().startsWith("propose") || "update_stock".equals(saved.getToolName()),
                "应调用库存调整类写工具，实际：" + saved.getToolName());
        System.out.println("【生成提案】" + saved.getToolName() + " args=" + saved.getArgsJson());
    }

    /** 说明用：保留对 AiMessageMapper 的引用，便于将来接真实 DB 记忆时参考。 */
    @SuppressWarnings("unused")
    private AiMessageMapper referenceMapper() {
        return mock(AiMessageMapper.class);
    }
}
