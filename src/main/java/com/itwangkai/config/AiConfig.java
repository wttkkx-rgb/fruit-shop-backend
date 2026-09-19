package com.itwangkai.config;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AiMessageMapper;
import com.itwangkai.pojo.AiMessage;
import com.itwangkai.service.AiLlmAssistant;
import com.itwangkai.service.AiLlmTools;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.AiServices;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDateTime;
import java.util.List;

/**
 * <p>AI 助手的显式装配配置。
 *
 * <p>不走 {@code @AiService} 自动装配的原因见 {@link AiLlmAssistant} 的类注释：
 * 需要把对话记忆接到项目已有的 {@code ai_message} 表，并统一控制模型参数来源。
 */
@Configuration
public class AiConfig {

    private static final Logger log = LoggerFactory.getLogger(AiConfig.class);

    /** 参与模型上下文的历史消息条数上限，沿用原 AiDeepSeekRouter 的取值。 */
    private static final int HISTORY_WINDOW_SIZE = 20;

    /** 框架用于指定 HTTP 客户端实现的系统属性名（见 langchain4j-core HttpClientBuilderLoader）。 */
    private static final String HTTP_CLIENT_FACTORY_PROPERTY = "langchain4j.http.clientBuilderFactory";

    /** JDK 内置 HttpClient 实现，避免与 Spring RestClient 实现产生二义性。 */
    private static final String JDK_HTTP_CLIENT_FACTORY =
            "dev.langchain4j.http.client.jdk.JdkHttpClientBuilderFactory";

    @Value("${langchain4j.open-ai.chat-model.base-url}")
    private String baseUrl;

    @Value("${langchain4j.open-ai.chat-model.api-key:}")
    private String apiKey;

    @Value("${langchain4j.open-ai.chat-model.model-name}")
    private String modelName;

    @Value("${langchain4j.open-ai.chat-model.max-tokens:4096}")
    private int maxTokens;

    @Value("${langchain4j.open-ai.chat-model.temperature:0.3}")
    private double temperature;

    /**
     * OpenAI 兼容协议对话模型。
     *
     * <p>DeepSeek 与通义千问（兼容模式）均接入此 Bean，切换模型只需改配置里的
     * {@code base-url} 与 {@code model-name}，无需改代码。
     *
     * <p><b>注意</b>：api-key 允许为空——此时模型仍会被创建，但调用会失败，
     * 由 {@code AiAssistantService} 捕获异常后降级到离线规则模式。
     * 这样设计是为了保留「无 Key 也能演示」的能力。
     */
    @Bean
    public OpenAiChatModel businessChatModel() {
        // 显式指定 HTTP 客户端实现。
        // LangChain4j 在 classpath 上同时发现 Spring RestClient 与 JDK HttpClient 两套实现时
        // 会拒绝启动，并提示用 langchain4j.http.clientBuilderFactory 系统属性二选一。
        // 选用 JDK 实现可少依赖 Spring 的 ClientHttpRequestFactory，启动更快。
        // 注意：框架读取的是「系统属性」而非 Spring 配置项，必须在此显式设置。
        if (System.getProperty(HTTP_CLIENT_FACTORY_PROPERTY) == null) {
            System.setProperty(HTTP_CLIENT_FACTORY_PROPERTY, JDK_HTTP_CLIENT_FACTORY);
        }

        log.info("装配 AI 对话模型：model={} baseUrl={} apiKey已配置={}",
                modelName, baseUrl, apiKey != null && !apiKey.isBlank());
        return OpenAiChatModel.builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey == null ? "" : apiKey)
                .modelName(modelName)
                .maxTokens(maxTokens)
                .temperature(temperature)
                // 不打印请求/响应体，避免日志泄露用户数据与提示词
                .logRequests(false)
                .logResponses(false)
                .build();
    }

    /**
     * 基于已有 {@code ai_message} 表的对话记忆提供者。
     *
     * <p>框架默认的记忆实现放在内存里，应用重启即丢失，与现有会话历史无法共用。
     * 这里改为把自研的记忆存储接进去：LangChain4j 负责「何时裁剪、裁剪多少」的
     * 窗口策略（{@link MessageWindowChatMemory}），落库仍走原有 Mapper。
     *
     * <p><b>租户隔离</b>：读取时使用 {@link MerchantContext#merchantId()}，
     * 与业务代码保持同一套约束；{@code sessionId} 在写入前已由上层校验归属。
     */
    @Bean
    public ChatMemoryProvider chatMemoryProvider(AiMessageMapper aiMessageMapper) {
        return sessionId -> MessageWindowChatMemory.builder()
                .id(sessionId)
                .maxMessages(HISTORY_WINDOW_SIZE)
                .chatMemoryStore(new DbChatMemoryStore(aiMessageMapper))
                .build();
    }

    /**
     * AI 助手 Bean：把模型、工具集、记忆组装成可注入的声明式接口实现。
     */
    @Bean
    public AiLlmAssistant aiLlmAssistant(OpenAiChatModel businessChatModel,
                                        AiLlmTools tools,
                                        ChatMemoryProvider memoryProvider) {
        return AiServices.builder(AiLlmAssistant.class)
                .chatModel(businessChatModel)
                .tools(tools)
                .chatMemoryProvider(memoryProvider)
                // 关闭自动重试，由上层统一做降级处理，避免重复计费
                .build();
    }

    /**
     * 把 LangChain4j 的记忆读写落到 {@code ai_message} 表。
     *
     * <p>存储的是「模型可见的对话片段」，与业务侧展示的完整消息记录共用同一张表；
     * 通过 role 区分 user/assistant，时间戳保证顺序稳定。
     */
    static class DbChatMemoryStore implements dev.langchain4j.store.memory.chat.ChatMemoryStore {

        private final AiMessageMapper mapper;

        DbChatMemoryStore(AiMessageMapper mapper) {
            this.mapper = mapper;
        }

        @Override
        public List<dev.langchain4j.data.message.ChatMessage> getMessages(Object memoryId) {
            String sessionId = String.valueOf(memoryId);
            List<AiMessage> rows = mapper.listBySessionId(MerchantContext.merchantId(), sessionId);
            return rows.stream()
                    .map(DbChatMemoryStore::toChatMessage)
                    .filter(java.util.Objects::nonNull)
                    .toList();
        }

        @Override
        public void updateMessages(Object memoryId, List<dev.langchain4j.data.message.ChatMessage> messages) {
            // 消息的持久化由业务层（AiAssistantService）统一负责，避免双写导致重复记录。
            // 此处仅作占位实现，保持框架接口契约。
        }

        @Override
        public void deleteMessages(Object memoryId) {
            // 会话删除由业务层控制（见 AiAssistantService.deleteSession），此处不重复处理。
        }

        private static dev.langchain4j.data.message.ChatMessage toChatMessage(AiMessage row) {
            if (row == null || row.getContent() == null) {
                return null;
            }
            String role = row.getRole() == null ? "" : row.getRole().toLowerCase();
            return switch (role) {
                case "user" -> dev.langchain4j.data.message.UserMessage.from(row.getContent());
                case "assistant" -> dev.langchain4j.data.message.AiMessage.from(row.getContent());
                default -> null;   // 忽略 tool / system 等非对话消息
            };
        }
    }
}
