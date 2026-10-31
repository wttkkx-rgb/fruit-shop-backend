package com.itwangkai.controller;

import com.itwangkai.anno.RequireAdmin;
import com.itwangkai.common.MerchantContext;
import com.itwangkai.pojo.AiModelConfig;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.AiModelConfigService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * AI 大模型运行时配置接口（仅管理员）。
 *
 * <p>给「系统设置」页使用：查看当前生效配置（密钥掩码）、保存并热切换、
 * 测试连接。保存成功后无需重启，下一次 AI 对话即使用新模型。
 */
@RestController
@RequireAdmin
public class AiModelConfigController {

    private final AiModelConfigService configService;

    public AiModelConfigController(AiModelConfigService configService) {
        this.configService = configService;
    }

    /** 当前生效配置。密钥已掩码；source 告诉前端这份值来自配置表还是环境变量兜底。 */
    @GetMapping("/merchant/ai-model-config")
    public Result get() {
        AiModelConfig view = configService.maskedView();

        Map<String, Object> data = new HashMap<>();
        data.put("baseUrl", view.getBaseUrl());
        data.put("apiKeyMasked", view.getApiKey());
        data.put("modelName", view.getModelName());
        data.put("maxTokens", view.getMaxTokens());
        data.put("temperature", view.getTemperature());
        data.put("timeoutSeconds", view.getTimeoutSeconds());
        data.put("updatedBy", view.getUpdatedBy());
        data.put("updatedAt", view.getUpdatedAt());
        data.put("configured", configService.isConfigured());

        return Result.success(data);
    }

    /**
     * 保存配置并热切换。
     *
     * <p>{@code apiKey} 传空串或缺失表示「保留原密钥」——前端拿到的是掩码，
     * 不回传明文。保存成功后立即生效，无需重启。
     */
    @PutMapping("/merchant/ai-model-config")
    public Result save(@RequestBody AiModelConfig config, HttpServletRequest request) {
        AiModelConfig saved = configService.save(config, MerchantContext.operatorName(request));

        Map<String, Object> data = new HashMap<>();
        data.put("baseUrl", saved.getBaseUrl());
        data.put("apiKeyMasked", saved.getApiKey());
        data.put("modelName", saved.getModelName());
        data.put("maxTokens", saved.getMaxTokens());
        data.put("temperature", saved.getTemperature());
        data.put("timeoutSeconds", saved.getTimeoutSeconds());
        data.put("updatedBy", saved.getUpdatedBy());
        data.put("updatedAt", saved.getUpdatedAt());

        return Result.success(data);
    }

    /** 连接测试：用表单当前值（密钥留空沿用已存密钥）发一次小请求，不影响线上对话。 */
    @PostMapping("/merchant/ai-model-config/test")
    public Result test(@RequestBody AiModelConfig probe) {
        AiModelConfigService.TestConnectionResult result = configService.test(probe);

        Map<String, Object> data = new HashMap<>();
        data.put("ok", result.ok());
        data.put("message", result.message());
        data.put("latencyMs", result.latencyMs());

        return Result.success(data);
    }
}
