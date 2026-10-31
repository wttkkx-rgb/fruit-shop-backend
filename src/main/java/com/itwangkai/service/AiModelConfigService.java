package com.itwangkai.service;

import com.itwangkai.mapper.AiModelConfigMapper;
import com.itwangkai.pojo.AiModelConfig;
import dev.langchain4j.model.openai.OpenAiChatModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * AI 大模型配置服务：配置表的读写、校验、掩码与连接测试。
 *
 * <p>配置优先级：{@code ai_model_config} 表有记录 → 以表为准；
 * 无记录 → 回退环境变量默认值（启动时的行为，保持向后兼容）。
 * {@link #save} 成功后立即调用 {@link AiModelRegistry#swap} 热切换，
 * 不需要重启进程。
 */
@Service
public class AiModelConfigService {

    private static final Logger log = LoggerFactory.getLogger(AiModelConfigService.class);

    /** 有效的采样温度范围。DeepSeek / 通义的协议上限都是 2。 */
    private static final double TEMPERATURE_MIN = 0.0;

    private static final double TEMPERATURE_MAX = 2.0;

    /** max_tokens 合理区间。下限太低会让思考型模型把 token 全花在推理上、回复为空。 */
    private static final int MAX_TOKENS_MIN = 128;

    private static final int MAX_TOKENS_MAX = 32768;

    /** 超时区间（秒）。下限太短会让思考型模型必然超时。 */
    private static final int TIMEOUT_MIN_SECONDS = 5;

    private static final int TIMEOUT_MAX_SECONDS = 300;

    /** 掩码里保留的明文尾字符数，帮助管理员确认是哪把钥匙。 */
    private static final int KEY_TAIL_CHARS = 4;

    /** 连接测试用的小模型参数：一次一两个 token 就够判断通没通。 */
    private static final Duration TEST_TIMEOUT = Duration.ofSeconds(20);

    private final AiModelConfigMapper mapper;

    private final AiModelRegistry registry;

    public AiModelConfigService(AiModelConfigMapper mapper, AiModelRegistry registry) {
        this.mapper = mapper;
        this.registry = registry;
    }

    /**
     * 当前生效配置：表里有记录用表，否则回退环境变量默认值。
     * 返回的是原始值（含明文密钥），仅供后端内部使用；给前端一律走 {@link #maskedView}。
     */
    public AiModelConfig effective() {
        AiModelConfig stored = mapper.getById();

        if (stored != null) {
            return stored;
        }

        AiModelRegistry.ModelSpec env = registry.envSpec();
        AiModelConfig fallback = new AiModelConfig();
        fallback.setBaseUrl(env.baseUrl());
        fallback.setApiKey(env.apiKey());
        fallback.setModelName(env.modelName());
        fallback.setMaxTokens(env.maxTokens());
        fallback.setTemperature(java.math.BigDecimal.valueOf(env.temperature()));
        fallback.setTimeoutSeconds((int) env.timeout().toSeconds());
        return fallback;
    }

    /** 给前端的视图：密钥掩码化，绝不出明文。 */
    public AiModelConfig maskedView() {
        AiModelConfig view = effective();
        view.setApiKey(maskKey(view.getApiKey()));
        return view;
    }

    /** 是否配置了 API Key（决定 AI 助手是调模型还是走本地规则降级）。 */
    public boolean isConfigured() {
        return StringUtils.hasText(effective().getApiKey());
    }

    /**
     * 保存配置并立即热切换。
     *
     * <p><b>密钥留空语义</b>：{@code apiKey} 为空表示「保留原值」——
     * 前端拿到的是掩码，回传明文既不安全也没必要。
     *
     * @param config   表单值
     * @param operator 操作人（审计）
     * @return 保存后的生效配置（密钥已掩码，可直接回显）
     */
    @Transactional
    public AiModelConfig save(AiModelConfig config, String operator) {
        validate(config);

        AiModelConfig stored = mapper.getById();

        if (!StringUtils.hasText(config.getApiKey())) {
            // 留空 = 保留原值；表里还没记录时，继承环境变量里正在用的那把钥匙，
            // 让「只改模型名/参数、不重填 Key」的首次保存也顺理成章
            config.setApiKey(stored == null
                    ? registry.envSpec().apiKey() : stored.getApiKey());
        }

        config.setUpdatedBy(operator);
        config.setUpdatedAt(LocalDateTime.now());

        mapper.upsert(config);

        registry.swap(toSpec(config));

        log.info("AI 模型配置已更新并热切换：model={} by={}", config.getModelName(), operator);

        AiModelConfig view = effective();
        view.setApiKey(maskKey(view.getApiKey()));
        return view;
    }

    /**
     * 连接测试：用表单里的参数（密钥留空则沿用已存密钥）现场发一次小请求。
     *
     * <p>构建的是<b>一次性</b>临时模型，不影响当前生效实例——
     * 测试失败不代表线上对话会坏，只是这套参数连不通。
     */
    public TestConnectionResult test(AiModelConfig probe) {
        AiModelConfig spec = new AiModelConfig();
        spec.setBaseUrl(probe.getBaseUrl());
        spec.setModelName(probe.getModelName());
        spec.setMaxTokens(probe.getMaxTokens());
        spec.setTemperature(probe.getTemperature());
        spec.setTimeoutSeconds(probe.getTimeoutSeconds());

        if (!StringUtils.hasText(probe.getApiKey())) {
            spec.setApiKey(effective().getApiKey());
        } else {
            spec.setApiKey(probe.getApiKey());
        }

        try {
            validate(spec);
        } catch (IllegalArgumentException e) {
            return new TestConnectionResult(false, e.getMessage(), 0);
        }

        OpenAiChatModel testModel = OpenAiChatModel.builder()
                .baseUrl(spec.getBaseUrl())
                .apiKey(spec.getApiKey())
                .modelName(spec.getModelName())
                .maxTokens(32)
                .temperature(0.0)
                .timeout(TEST_TIMEOUT)
                .logRequests(false)
                .logResponses(false)
                .maxRetries(0)
                .build();

        long start = System.currentTimeMillis();

        try {
            String reply = testModel.chat("ping");
            long latency = System.currentTimeMillis() - start;

            return new TestConnectionResult(true,
                    StringUtils.hasText(reply)
                            ? "连接成功，模型回复：" + reply
                            : "连接成功（模型未返回可见内容，思考型模型属正常现象）",
                    latency);
        } catch (Exception e) {
            long latency = System.currentTimeMillis() - start;
            log.info("AI 模型连接测试失败：baseUrl={} model={} cause={}",
                    spec.getBaseUrl(), spec.getModelName(), e.toString());

            return new TestConnectionResult(false, friendlyError(e), latency);
        }
    }

    /** 测试/保存共用的参数校验。 */
    private static void validate(AiModelConfig config) {
        if (!StringUtils.hasText(config.getBaseUrl())
                || !(config.getBaseUrl().startsWith("http://") || config.getBaseUrl().startsWith("https://"))) {
            throw new IllegalArgumentException("接口地址必须以 http:// 或 https:// 开头");
        }

        if (!StringUtils.hasText(config.getModelName())) {
            throw new IllegalArgumentException("模型名不能为空");
        }

        Integer maxTokens = config.getMaxTokens();

        if (maxTokens == null || maxTokens < MAX_TOKENS_MIN || maxTokens > MAX_TOKENS_MAX) {
            throw new IllegalArgumentException(
                    "maxTokens 需在 " + MAX_TOKENS_MIN + "~" + MAX_TOKENS_MAX + " 之间");
        }

        if (config.getTemperature() != null
                && (config.getTemperature().doubleValue() < TEMPERATURE_MIN
                || config.getTemperature().doubleValue() > TEMPERATURE_MAX)) {
            throw new IllegalArgumentException("温度需在 " + TEMPERATURE_MIN + "~" + TEMPERATURE_MAX + " 之间");
        }

        Integer timeout = config.getTimeoutSeconds();

        if (timeout == null || timeout < TIMEOUT_MIN_SECONDS || timeout > TIMEOUT_MAX_SECONDS) {
            throw new IllegalArgumentException(
                    "超时需在 " + TIMEOUT_MIN_SECONDS + "~" + TIMEOUT_MAX_SECONDS + " 秒之间");
        }
    }

    private AiModelRegistry.ModelSpec toSpec(AiModelConfig config) {
        return new AiModelRegistry.ModelSpec(
                config.getBaseUrl(),
                config.getApiKey() == null ? "" : config.getApiKey(),
                config.getModelName(),
                config.getMaxTokens() == null ? 4096 : config.getMaxTokens(),
                config.getTemperature() == null ? 0.3 : config.getTemperature().doubleValue(),
                Duration.ofSeconds(config.getTimeoutSeconds() == null ? 60 : config.getTimeoutSeconds()));
    }

    /** 密钥掩码：保留末 4 位帮助确认是哪把钥匙，其余一律打码。 */
    static String maskKey(String apiKey) {
        if (!StringUtils.hasText(apiKey)) {
            return "";
        }

        if (apiKey.length() <= KEY_TAIL_CHARS) {
            return "****";
        }

        return "****" + apiKey.substring(apiKey.length() - KEY_TAIL_CHARS);
    }

    /** 把底层异常翻译成商家能读懂的一句话。 */
    private static String friendlyError(Exception e) {
        String text = String.valueOf(e);

        if (text.contains("401") || text.contains("Unauthorized")) {
            return "连接失败：API Key 无效或未授权（401）";
        }

        if (text.contains("403") || text.contains("Forbidden")) {
            return "连接失败：密钥无权限或额度不足（403），请到供应商控制台确认";
        }

        if (text.contains("404")) {
            return "连接失败：接口地址或模型名不存在（404），请检查拼写";
        }

        if (text.contains("Timeout") || text.contains("timeout")) {
            return "连接失败：请求超时，请检查网络或接口地址";
        }

        return "连接失败：" + e.getClass().getSimpleName();
    }

    /** 连接测试结果。 */
    public record TestConnectionResult(boolean ok, String message, long latencyMs) {
    }

}
