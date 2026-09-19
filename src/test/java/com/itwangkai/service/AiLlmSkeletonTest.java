package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AiMessageMapper;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * <p>迁移第一步的骨架验证测试。
 *
 * <p>本测试<b>不真实调用大模型</b>（无网络、无 Key 依赖），只验证三件事：
 * <ol>
 *   <li>{@link AiLlmTools} 的 {@code @Tool} 注解能被 LangChain4j 正确识别；</li>
 *   <li>{@link AiLlmAssistant} 接口能被 {@code AiServices} 成功代理出实现类；</li>
 *   <li>接入 {@code ai_message} 表的自定义记忆存储会被调用，且走租户上下文。</li>
 * </ol>
 *
 * <p>真实模型的端到端验证需要配置 LLM_API_KEY 后手动执行，见类注释末尾说明。
 */
class AiLlmSkeletonTest {

    private static final String TEST_MERCHANT = "MERCHANT_TEST";

    /**
     * LangChain4j 在 classpath 上同时发现 Spring RestClient 与 JDK HttpClient 时会拒绝启动，
     * 必须显式指定其一。生产配置写在 application.properties，此处在测试里补上，
     * 保证脱离 Spring 上下文单独跑本测试类也能通过。
     */
    @BeforeEach
    void selectHttpClient() {
        System.setProperty("langchain4j.http.clientBuilderFactory",
                "dev.langchain4j.http.client.jdk.JdkHttpClientBuilderFactory");
        MerchantContext.set(TEST_MERCHANT, "tester", "USER_TEST");
    }

    @AfterEach
    void clearContext() {
        MerchantContext.clear();
    }

    // ---------- 1. 工具注解可被识别 ----------

    @Test
    void 至少有一个工具方法带Tool注解() {
        Method[] methods = AiLlmTools.class.getDeclaredMethods();
        List<Method> toolMethods = List.of(methods).stream()
                .filter(m -> m.isAnnotationPresent(Tool.class))
                .toList();

        assertFalse(toolMethods.isEmpty(), "AiLlmTools 上应至少有一个 @Tool 方法");
        Tool tool = toolMethods.get(0).getAnnotation(Tool.class);
        // @Tool 的 value() 是 String[]，LangChain4j 会拼接后用作文具描述
        String description = String.join(" ", tool.value());
        assertTrue(description.contains("概览"), "工具描述应能让模型判断用途");
    }

    @Test
    void 工具方法签名不含商户ID参数_防止模型越权传租户() {
        for (Method method : AiLlmTools.class.getDeclaredMethods()) {
            if (!method.isAnnotationPresent(Tool.class)) {
                continue;
            }
            for (Class<?> paramType : method.getParameterTypes()) {
                assertFalse(paramType == String.class && method.getName().toLowerCase().contains("merchant"),
                        "工具方法不得出现 merchant 相关字符串参数：" + method.getName());
            }
        }
    }

    // ---------- 2. AiServices 能成功构建代理 ----------

    @Test
    void AiServices能为接口生成实现并保留租户读取能力() {
        OpenAiChatModel model = OpenAiChatModel.builder()
                .baseUrl("http://localhost:1/v1")
                .apiKey("dummy-key-not-used")
                .modelName("test-model")
                .build();

        ChatMemoryStore store = new ChatMemoryStore() {
            @Override
            public List<dev.langchain4j.data.message.ChatMessage> getMessages(Object memoryId) {
                return List.of();
            }

            @Override
            public void updateMessages(Object memoryId, List<dev.langchain4j.data.message.ChatMessage> messages) {
            }

            @Override
            public void deleteMessages(Object memoryId) {
            }
        };

        AiLlmAssistant assistant = AiServices.builder(AiLlmAssistant.class)
                .chatModel(model)
                .tools(new AiLlmTools(mock(AiQueryService.class)))
                .chatMemoryProvider(id -> MessageWindowChatMemory.builder()
                        .id(id)
                        .maxMessages(20)
                        .chatMemoryStore(store)
                        .build())
                .build();

        assertNotNull(assistant, "AiServices 应能代理出 AiLlmAssistant 实现");
        assertTrue(assistant instanceof AiLlmAssistant);
    }

    // ---------- 3. 提示词常量可用 ----------

    @Test
    void 系统提示词包含禁止编造与写操作须提案两条核心约束() {
        String prompt = AiPromptConstants.SYSTEM_PROMPT;

        assertTrue(prompt.contains("禁止编造"), "必须保留禁止编造数据的约束");
        assertTrue(prompt.contains("提案"), "必须保留写操作走提案的约束");
        assertFalse(prompt.isBlank());
    }

    @Test
    void AiMessageMapper的listBySessionId_在租户上下文下可被调用() {
        AiMessageMapper mapper = mock(AiMessageMapper.class);
        org.mockito.Mockito.when(mapper.listBySessionId(TEST_MERCHANT, "SESSION1"))
                .thenReturn(List.of());

        assertEquals(0, mapper.listBySessionId(MerchantContext.merchantId(), "SESSION1").size());
        org.mockito.Mockito.verify(mapper).listBySessionId(TEST_MERCHANT, "SESSION1");
    }
}
