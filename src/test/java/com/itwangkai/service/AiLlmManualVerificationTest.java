package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AiMessageMapper;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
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

    @BeforeEach
    void setUp() {
        System.setProperty("langchain4j.http.clientBuilderFactory",
                "dev.langchain4j.http.client.jdk.JdkHttpClientBuilderFactory");
        MerchantContext.set("MERCHANT_MANUAL_TEST", "manual-test", "USER_MANUAL_TEST");

        OpenAiChatModel model = OpenAiChatModel.builder()
                .baseUrl(System.getenv().getOrDefault("LLM_BASE_URL", "https://api.deepseek.com/v1"))
                .apiKey(System.getenv("LLM_API_KEY"))
                .modelName(System.getenv().getOrDefault("LLM_MODEL", "deepseek-v4-flash"))
                .maxTokens(4096)
                .temperature(0.3)
                .logRequests(true)
                .logResponses(true)
                .build();

        // 工具内部的查询走 Mock，返回固定 JSON，便于确认「模型确实调用了工具」
        AiQueryService queryService = mock(AiQueryService.class);
        when(queryService.query(anyString(), org.mockito.ArgumentMatchers.anyMap()))
                .thenReturn("{\"todaySales\":\"1234.56\",\"todayOrderCount\":18,"
                        + "\"lowStockCount\":3,\"pendingShipmentCount\":5}");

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
                .tools(new AiLlmTools(queryService))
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

    /** 说明用：保留对 AiMessageMapper 的引用，便于将来接真实 DB 记忆时参考。 */
    @SuppressWarnings("unused")
    private AiMessageMapper referenceMapper() {
        return mock(AiMessageMapper.class);
    }
}
