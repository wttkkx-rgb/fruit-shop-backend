package com.itwangkai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 阿里云 OSS 配置，对应 application.properties 中的 aliyun.oss.*
 * 也可用环境变量覆盖，例如 ALIYUN_OSS_ACCESSKEYID、ALIYUN_OSS_ACCESSKEYSECRET
 */
@Data
@Component
@ConfigurationProperties(prefix = "aliyun.oss")
public class OssProperties {

    /** Endpoint，例如 https://oss-cn-guangzhou.aliyuncs.com */
    private String endpoint;

    private String accessKeyId;

    private String accessKeySecret;

    private String bucketName;

    /** 可选，自定义访问域名或 CDN，例如 https://img.example.com */
    private String urlPrefix;

    /**
     * 对象键的根前缀，默认 {@code uploads/}。
     *
     * <p>改成 {@code FruitProject/images/} 之类的值只会影响<b>之后新上传</b>的对象，
     * 已经传上去的老图仍在原前缀下，地址不变 —— 所以随时可改，不用迁移数据。
     */
    private String keyPrefix = "uploads/";

    public boolean configured() {
        return hasText(endpoint)
                && hasText(accessKeyId)
                && hasText(accessKeySecret)
                && hasText(bucketName);
    }

    /**
     * 归一化后的键前缀：去掉首尾多余斜杠、末尾保证恰好一个 {@code /}。
     *
     * <p>OSS 的对象键不允许以 {@code /} 开头，而人写配置时很容易带上
     * （{@code /FruitProject/images/}）或多写几个，这里统一收口，
     * 免得拼出一条 {@code //FruitProject///images/xxx.png} 这种键。
     */
    public String objectKeyPrefix() {
        if (!hasText(keyPrefix)) {
            return "uploads/";
        }

        String trimmed = keyPrefix.trim()
                .replaceAll("^/+", "")
                .replaceAll("/+$", "");

        return trimmed.isEmpty() ? "uploads/" : trimmed + "/";
    }

    /**
     * 去掉协议前缀的 Endpoint，用于拼接默认访问地址
     */
    public String host() {
        if (!hasText(endpoint)) {
            return endpoint;
        }

        return endpoint
                .replaceFirst("^https?://", "")
                .replaceAll("/+$", "");
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
