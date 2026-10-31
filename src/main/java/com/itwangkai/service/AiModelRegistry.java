package com.itwangkai.service;

import dev.langchain4j.model.ModelProvider;
import dev.langchain4j.model.chat.Capability;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.model.chat.request.ChatRequestParameters;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 大模型实例注册表：持有「当前生效」的同步 / 流式模型，支持运行时热切换。
 *
 * <p><b>为什么需要它</b>：{@code AiConfig} 在启动时把 OpenAi*Model 装成单例 Bean，
 * 供应商 / 密钥 / 模型名从此焊死在进程里——想换个模型只能改 .env 重启。
 * 本类把「模型实例」放进 {@link AtomicReference}，对外暴露的实现类只是把调用
 * 委托给「当前实例」：配置页保存新配置时 {@link #swap} 原地替换，
 * AiServices / 记忆 / 工具链全部不动，进行中的请求继续用旧模型跑完。
 *
 * <p><b>默认值来源</b>：启动时读环境变量（与旧行为完全一致）；
 * 配置表保存过之后由 {@code AiModelConfigService} 调 {@link #swap} 覆盖。
 */
@Service
public class AiModelRegistry {

    private static final Logger log = LoggerFactory.getLogger(AiModelRegistry.class);

    /** 一次模型装配的全部参数。 */
    public record ModelSpec(String baseUrl, String apiKey, String modelName,
                            int maxTokens, double temperature, Duration timeout) {
    }

    /** 框架用于指定 HTTP 客户端实现的系统属性名（见 langchain4j-core HttpClientBuilderLoader）。 */
    private static final String HTTP_CLIENT_FACTORY_PROPERTY = "langchain4j.http.clientBuilderFactory";

    /** JDK 内置 HttpClient 实现，避免与 Spring RestClient 实现产生二义性。 */
    private static final String JDK_HTTP_CLIENT_FACTORY =
            "dev.langchain4j.http.client.jdk.JdkHttpClientBuilderFactory";

    @Value("${langchain4j.open-ai.chat-model.base-url}")
    private String envBaseUrl;

    @Value("${langchain4j.open-ai.chat-model.api-key:}")
    private String envApiKey;

    @Value("${langchain4j.open-ai.chat-model.model-name}")
    private String envModelName;

    @Value("${langchain4j.open-ai.chat-model.max-tokens:4096}")
    private int envMaxTokens;

    @Value("${langchain4j.open-ai.chat-model.temperature:0.3}")
    private double envTemperature;

    @Value("${langchain4j.open-ai.chat-model.timeout:60s}")
    private Duration envTimeout;

    private final AtomicReference<OpenAiChatModel> chatRef = new AtomicReference<>();

    private final AtomicReference<OpenAiStreamingChatModel> streamingRef = new AtomicReference<>();

    @PostConstruct
    void init() {
        // LangChain4j 在 classpath 同时发现多套 HTTP 客户端时会拒绝启动，
        // 必须用「系统属性」二选一（注意不是 Spring 配置项）。见原 AiConfig 注释。
        if (System.getProperty(HTTP_CLIENT_FACTORY_PROPERTY) == null) {
            System.setProperty(HTTP_CLIENT_FACTORY_PROPERTY, JDK_HTTP_CLIENT_FACTORY);
        }

        swap(new ModelSpec(envBaseUrl, envApiKey, envModelName,
                envMaxTokens, envTemperature, envTimeout));
    }

    /**
     * 同步对话模型：热切换后的当前实例。
     *
     * <p>⚠️ 必须把接口暴露的<b>每一个</b>方法都委托出去，尤其是
     * {@code defaultRequestParameters()}：框架的默认实现会用它合并请求参数，
     * 包装器若漏掉这个方法，下游会拿到通用参数并在强转 OpenAI 参数类型时
     * ClassCastException（表现为「一开口就降级」）。这也是为什么用
     * 手写委托而不是只覆写 doChat 的最小实现。
     */
    public ChatModel chatModel() {
        return new ChatModel() {
            @Override
            public ChatResponse doChat(ChatRequest request) {
                return chatRef.get().doChat(request);
            }

            @Override
            public ChatRequestParameters defaultRequestParameters() {
                return chatRef.get().defaultRequestParameters();
            }

            @Override
            public List<ChatModelListener> listeners() {
                return chatRef.get().listeners();
            }

            @Override
            public ModelProvider provider() {
                return chatRef.get().provider();
            }

            @Override
            public Set<Capability> supportedCapabilities() {
                return chatRef.get().supportedCapabilities();
            }
        };
    }

    /** 流式对话模型：与同步版同一套全量委托，热切换后两者一起换。 */
    public StreamingChatModel streamingModel() {
        return new StreamingChatModel() {
            @Override
            public void doChat(ChatRequest request, StreamingChatResponseHandler handler) {
                streamingRef.get().doChat(request, handler);
            }

            @Override
            public ChatRequestParameters defaultRequestParameters() {
                return streamingRef.get().defaultRequestParameters();
            }

            @Override
            public List<ChatModelListener> listeners() {
                return streamingRef.get().listeners();
            }

            @Override
            public ModelProvider provider() {
                return streamingRef.get().provider();
            }

            @Override
            public Set<Capability> supportedCapabilities() {
                return streamingRef.get().supportedCapabilities();
            }
        };
    }

    /** 环境变量默认配置（配置表尚未保存时的生效值）。 */
    public ModelSpec envSpec() {
        return new ModelSpec(envBaseUrl, envApiKey, envModelName,
                envMaxTokens, envTemperature, envTimeout);
    }

    /** 用新配置原地替换当前模型；进行中的请求继续用旧实例跑完。 */
    public synchronized void swap(ModelSpec spec) {
        OpenAiChatModel chat = buildChatModel(spec);
        OpenAiStreamingChatModel streaming = buildStreamingModel(spec);

        chatRef.set(chat);
        streamingRef.set(streaming);

        log.info("AI 模型已切换：model={} baseUrl={} apiKey已配置={} maxTokens={} temperature={} timeout={}s",
                spec.modelName(), spec.baseUrl(), !spec.apiKey().isBlank(),
                spec.maxTokens(), spec.temperature(), spec.timeout().toSeconds());
    }

    private static OpenAiChatModel buildChatModel(ModelSpec spec) {
        return OpenAiChatModel.builder()
                .baseUrl(spec.baseUrl())
                .apiKey(spec.apiKey())
                .modelName(spec.modelName())
                .maxTokens(spec.maxTokens())
                .temperature(spec.temperature())
                .timeout(spec.timeout())
                // 不打印请求/响应体，避免日志泄露用户数据与提示词
                .logRequests(false)
                .logResponses(false)
                // 关闭自动重试：401/403/配额类错误重试无意义，只会拖慢降级。见原 AiConfig 注释。
                .maxRetries(0)
                .build();
    }

    private static OpenAiStreamingChatModel buildStreamingModel(ModelSpec spec) {
        return OpenAiStreamingChatModel.builder()
                .baseUrl(spec.baseUrl())
                .apiKey(spec.apiKey())
                .modelName(spec.modelName())
                .maxTokens(spec.maxTokens())
                .temperature(spec.temperature())
                .timeout(spec.timeout())
                .logRequests(false)
                .logResponses(false)
                .build();
    }
}
