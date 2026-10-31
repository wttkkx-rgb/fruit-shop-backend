package com.itwangkai.pojo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * AI 大模型运行时配置（对应单行表 {@code ai_model_config}，id 恒为 1）。
 *
 * <p>管理员在「系统设置」页修改并保存后，模型热切换、无需重启。
 * 表里没有记录时，各字段由环境变量默认值兜底（见 {@code AiModelRegistry}）。
 */
@Data
public class AiModelConfig {

    /** OpenAI 兼容协议地址，如 https://api.deepseek.com/v1。 */
    private String baseUrl;

    /**
     * API 密钥。写路径上允许传空串——含义是「保留原值不修改」，
     * 这样前端回显时只需展示掩码，不必把明文密钥再传回后端。
     */
    private String apiKey;

    /** 模型名，如 deepseek-flash / qwen-plus。 */
    private String modelName;

    /** 单次回复 token 上限。思考型模型（deepseek 系）建议不低于 2048。 */
    private Integer maxTokens;

    /** 采样温度 0~2。 */
    private BigDecimal temperature;

    /** 单次请求超时（秒）。 */
    private Integer timeoutSeconds;

    /** 最后修改人（审计字段）。 */
    private String updatedBy;

    /** 最后修改时间（审计字段）。 */
    private LocalDateTime updatedAt;
}
