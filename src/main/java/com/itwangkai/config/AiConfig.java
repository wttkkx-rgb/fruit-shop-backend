package com.itwangkai.config;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AiMessageMapper;
import com.itwangkai.pojo.AiMessage;
import com.itwangkai.service.AiLlmAssistant;
import com.itwangkai.service.AiLlmTools;
import com.itwangkai.service.ContextAwareToolExecutor;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.agent.tool.ToolSpecifications;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.tool.DefaultToolExecutor;
import dev.langchain4j.service.tool.ToolExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.lang.reflect.Method;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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
     * 单次模型请求超时。
     *
     * <p>配置里一直有 {@code langchain4j.open-ai.chat-model.timeout=60s}，
     * 但本类是<b>手工构建</b> {@link OpenAiChatModel} 的，starter 不会自动读取
     * 这个键 —— 不在这里显式绑定，配置就是一句空话（此前也确实被忽略了）。
     */
    @Value("${langchain4j.open-ai.chat-model.timeout:60s}")
    private Duration timeout;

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

        log.info("装配 AI 对话模型：model={} baseUrl={} apiKey已配置={} timeout={} maxRetries=0",
                modelName, baseUrl, apiKey != null && !apiKey.isBlank(), timeout);
        return OpenAiChatModel.builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey == null ? "" : apiKey)
                .modelName(modelName)
                .maxTokens(maxTokens)
                .temperature(temperature)
                .timeout(timeout)
                // 不打印请求/响应体，避免日志泄露用户数据与提示词
                .logRequests(false)
                .logResponses(false)
                // 关闭自动重试，由上层统一降级。
                //
                // 这里必须显式写 0：LangChain4j 的 OpenAiChatModel **默认 maxRetries=3**，
                // 不设就会在下面这类「重试也不会好」的错误上退避重试三次：
                //   - 401/403：Key 无效、免费额度耗尽（AllocationQuota.FreeTierOnly）
                //   - 配额类 4xx：需去控制台处理，重试无意义
                // 后果是每次对话在降级前先卡约 2 分钟，商家以为系统坏了。
                // 关掉后失败立即返回，上层马上走本地规则并追加 FALLBACK_NOTICE。
                .maxRetries(0)
                .build();
    }

    /**
     * OpenAI 兼容协议<b>流式</b>对话模型，与 {@link #businessChatModel()} 同源同参，
     * 供 {@code AiLlmAssistant#chatStream}（SSE 推流）使用。
     *
     * <p>参数与同步版保持一字不差（base-url / key / model / 温度 / 超时），
     * 切换模型仍然只改配置。流式模型没有 maxRetries 概念，失败由上层
     * {@code AiAssistantService} 捕获后降级到本地规则分析，与同步路径一致。
     */
    @Bean
    public OpenAiStreamingChatModel businessStreamingChatModel() {
        log.info("装配 AI 流式对话模型：model={} baseUrl={} apiKey已配置={} timeout={}",
                modelName, baseUrl, apiKey != null && !apiKey.isBlank(), timeout);
        return OpenAiStreamingChatModel.builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey == null ? "" : apiKey)
                .modelName(modelName)
                .maxTokens(maxTokens)
                .temperature(temperature)
                .timeout(timeout)
                .logRequests(false)
                .logResponses(false)
                .build();
    }

    /**
     * 对话记忆提供者：进程内热缓存 + {@code ai_message} 表冷兜底。
     *
     * <p><b>为什么必须用缓存而不是直接读写数据库</b>（这是迁移中最容易踩的坑）：
     * LangChain4j 的工具调用循环（{@code ToolService.executeInferenceAndToolsLoop}）
     * 在<b>每一轮</b>推理前都会重新调用 {@code ChatMemoryStore.getMessages()} 拿完整
     * 对话上下文。它期望的是「自己上一轮写进去的内容，这一轮能原样读回来」。
     *
     * <p>而这些中间消息里包含 assistant 的 {@code tool_calls} 与 tool 的执行结果，
     * 属于 OpenAI 协议的<b>结构化消息</b>；{@code ai_message} 表只有扁平的
     * {@code role/content} 两列，<b>无法表达</b>这种结构。若把存储实现写成
     * 「读数据库、不写」，则第二轮读出的是空列表，框架直接抛
     * {@code IllegalArgumentException: messages cannot be null or empty}，
     * 表现为「纯聊天正常、一用工具就报错」。
     *
     * <p>因此策略是：
     * <ul>
     *   <li>{@code getMessages}：优先返回内存缓存；缓存缺失时从数据库加载历史对话做冷启动；</li>
     *   <li>{@code updateMessages}：只更新内存缓存——框架负责窗口裁剪，这里不做业务落库；</li>
     *   <li>{@code deleteMessages}：同时清缓存，避免会话删除后残留上下文。</li>
     * </ul>
     *
     * <p><b>业务落库不受影响</b>：对商家可见的 user / assistant 消息仍由
     * {@code AiAssistantService.sendMessage} 显式写入 {@code ai_message} 表，
     * 与这里的缓存职责完全不重叠，也不会产生重复记录。
     *
     * <p><b>租户隔离</b>：冷启动读取时使用 {@link MerchantContext#merchantId()}，
     * 与业务代码保持同一套约束；缓存键带上商家 ID，防止线程池复用导致跨租户串会话。
     */
    @Bean
    public ChatMemoryProvider chatMemoryProvider(AiMessageMapper aiMessageMapper) {
        return sessionId -> MessageWindowChatMemory.builder()
                .id(sessionId)
                .maxMessages(HISTORY_WINDOW_SIZE)
                .chatMemoryStore(new HybridChatMemoryStore(aiMessageMapper))
                .build();
    }

    /**
     * AI 助手 Bean：把模型（同步 + 流式）、工具集、记忆组装成可注入的声明式接口实现。
     *
     * <p><b>工具为什么不用 {@code .tools(tools)} 自动装配</b>：自动装配生成的工具
     * 执行器依赖 ThreadLocal 传租户上下文，同步路径没问题；但流式路径的工具跑在
     * HTTP 客户端线程上，ThreadLocal 不跟随。这里反射扫描 {@code @Tool} 方法，
     * 为每个工具套一层 {@link ContextAwareToolExecutor}——按会话 ID 从
     * {@code AiStreamContextRegistry} 取回上下文再执行。同步路径没有登记，
     * 包装器直接透传，行为不变。
     */
    @Bean
    public AiLlmAssistant aiLlmAssistant(OpenAiChatModel businessChatModel,
                                        OpenAiStreamingChatModel businessStreamingChatModel,
                                        AiLlmTools tools,
                                        ChatMemoryProvider memoryProvider) {
        Map<ToolSpecification, ToolExecutor> toolExecutors = new LinkedHashMap<>();

        for (Method method : AiLlmTools.class.getDeclaredMethods()) {
            if (!method.isAnnotationPresent(Tool.class)) {
                continue;
            }

            toolExecutors.put(
                    ToolSpecifications.toolSpecificationFrom(method),
                    new ContextAwareToolExecutor(new DefaultToolExecutor(tools, method)));
        }

        return AiServices.builder(AiLlmAssistant.class)
                .chatModel(businessChatModel)
                .streamingChatModel(businessStreamingChatModel)
                .tools(toolExecutors)
                .chatMemoryProvider(memoryProvider)
                // 关闭自动重试，由上层统一做降级处理，避免重复计费
                .build();
    }

    /**
     * 流式对话的执行线程池：虚拟线程 per-task。
     *
     * <p>一次流式对话只在此提交一个编排任务（调用 {@code start()} 后即返回），
     * 纯 I/O 等待、并发量等于「同时在打字的商家数」，虚拟线程最合适——
     * 不占平台线程，也不会像固定池那样在高峰期排队。与会话/锁相关的
     * 真正并发控制仍由数据库行锁承担，这里只做线程供给。
     */
    @Bean(name = "aiStreamExecutor", destroyMethod = "close")
    public ExecutorService aiStreamExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /**
     * 混合记忆存储：内存缓存承载工具循环的中间消息，数据库承载历史对话冷启动。
     *
     * <p>实现要点与原因见 {@link #chatMemoryProvider} 的注释。
     *
     * <p>缓存用 {@link ConcurrentHashMap}，值是不可变列表，天然线程安全。
     * 缓存条目在会话删除时清理；长期不活跃的会话由数据库冷启动兜底，
     * 不会因为缓存被回收而丢失历史。
     */
    static class HybridChatMemoryStore implements dev.langchain4j.store.memory.chat.ChatMemoryStore {

        /** 缓存上限，防止会话数量无限增长撑爆内存。超出后按写入顺序淘汰最旧条目。 */
        private static final int MAX_CACHED_SESSIONS = 200;

        private final AiMessageMapper mapper;

        /**
         * key = 商家ID + ':' + 会话ID，避免不同商家出现同名会话时串数据。
         * 用 LinkedHashMap 的访问顺序做 LRU 淘汰。
         */
        private final Map<String, List<dev.langchain4j.data.message.ChatMessage>> cache =
                Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(
                            Map.Entry<String, List<dev.langchain4j.data.message.ChatMessage>> eldest) {
                        return size() > MAX_CACHED_SESSIONS;
                    }
                });

        HybridChatMemoryStore(AiMessageMapper mapper) {
            this.mapper = mapper;
        }

        @Override
        public List<dev.langchain4j.data.message.ChatMessage> getMessages(Object memoryId) {
            String key = cacheKey(memoryId);

            List<dev.langchain4j.data.message.ChatMessage> cached = cache.get(key);

            if (cached != null) {
                return cached;
            }

            // 缓存未命中：从 ai_message 表冷启动，加载该会话的历史对话。
            List<AiMessage> rows = mapper.listBySessionId(MerchantContext.merchantId(), String.valueOf(memoryId));
            List<dev.langchain4j.data.message.ChatMessage> history = rows.stream()
                    .map(HybridChatMemoryStore::toChatMessage)
                    .filter(java.util.Objects::nonNull)
                    .toList();

            cache.put(key, history);
            return history;
        }

        @Override
        public void updateMessages(Object memoryId, List<dev.langchain4j.data.message.ChatMessage> messages) {
            // 框架在每轮推理后回写「它认为的完整上下文」，其中包含工具调用的结构化消息。
            // 这里只更新缓存，不回写数据库——原因见 chatMemoryProvider 注释。
            cache.put(cacheKey(memoryId), List.copyOf(messages));
        }

        @Override
        public void deleteMessages(Object memoryId) {
            cache.remove(cacheKey(memoryId));
        }

        private static String cacheKey(Object memoryId) {
            return MerchantContext.merchantId() + ':' + memoryId;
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
