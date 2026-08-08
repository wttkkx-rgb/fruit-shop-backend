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

    public boolean configured() {
        return hasText(endpoint)
                && hasText(accessKeyId)
                && hasText(accessKeySecret)
                && hasText(bucketName);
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
