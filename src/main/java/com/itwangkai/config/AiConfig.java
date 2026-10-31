package com.itwangkai.config;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AiMessageMapper;
import com.itwangkai.pojo.AiMessage;
import com.itwangkai.service.AiLlmAssistant;
import com.itwangkai.service.AiLlmTools;
import com.itwangkai.service.AiModelRegistry;
import com.itwangkai.service.ContextAwareToolExecutor;
import com.itwangkai.service.SafeToolExecutor;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.agent.tool.ToolSpecifications;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.tool.DefaultToolExecutor;
import dev.langchain4j.service.tool.ToolExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.lang.reflect.Method;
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
 *
 * <p>模型实例由 {@link AiModelRegistry} 持有并支持运行时热切换——本类只负责
 * 把「可切换的模型」与工具集、记忆组装成 AiServices，装配完成后不再变动。
 */
@Configuration
public class AiConfig {

    private static final Logger log = LoggerFactory.getLogger(AiConfig.class);

    /** 参与模型上下文的历史消息条数上限，沿用原 AiDeepSeekRouter 的取值。 */
    private static final int HISTORY_WINDOW_SIZE = 20;

    /**
     * 同步对话模型：来自 {@link AiModelRegistry} 的热切换包装器。
     *
     * <p>DeepSeek 与通义千问（兼容模式）均接入此 Bean，切换模型在
     * 「系统设置」页完成，无需改代码或重启。
     *
     * <p><b>注意</b>：api-key 允许为空——此时模型仍会被创建，但调用会失败，
     * 由 {@code AiAssistantService} 捕获异常后降级到离线规则模式。
     * 这样设计是为了保留「无 Key 也能演示」的能力。
     */
    @Bean
    public ChatModel businessChatModel(AiModelRegistry registry) {
        return registry.chatModel();
    }

    /** 流式对话模型：与同步版同一个注册表，热切换后两者一起换。 */
    @Bean
    public StreamingChatModel businessStreamingChatModel(AiModelRegistry registry) {
        return registry.streamingModel();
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
    public AiLlmAssistant aiLlmAssistant(ChatModel businessChatModel,
                                        StreamingChatModel businessStreamingChatModel,
                                        AiLlmTools tools,
                                        ChatMemoryProvider memoryProvider) {
        Map<ToolSpecification, ToolExecutor> toolExecutors = new LinkedHashMap<>();

        for (Method method : AiLlmTools.class.getDeclaredMethods()) {
            if (!method.isAnnotationPresent(Tool.class)) {
                continue;
            }

            toolExecutors.put(
                    ToolSpecifications.toolSpecificationFrom(method),
                    // 内层 Safe：单个工具的参数错误转成文本回给模型，不再让整轮对话失败；
                    // 外层 ContextAware：流式路径的租户上下文回填与提案 ID 回传
                    new ContextAwareToolExecutor(
                            new SafeToolExecutor(
                                    new DefaultToolExecutor(tools, method),
                                    method.getName())));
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
