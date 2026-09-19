package com.itwangkai.utils;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Map;

/**
 * JWT 生成与解析工具。
 *
 * <p>密钥不再硬编码，统一从 {@code jwt.secret} 读取，推荐用环境变量
 * {@code JWT_SECRET} 注入。生成与解析共用同一个 {@link SecretKey} 实例，
 * 避免此前三处重复字面量的问题。
 */
@Component
public class JwtUtils {

    private static final Logger log = LoggerFactory.getLogger(JwtUtils.class);

    /** HMAC-SHA256 要求密钥至少 256 位（32 字节）。 */
    private static final int MIN_SECRET_BYTES = 32;

    /** 示例占位密钥，出现即拒绝启动，防止误用。 */
    private static final String DEV_PLACEHOLDER = "dev-only-change-me";

    private static SecretKey secretKey;

    private static long expireMillis;

    @Value("${jwt.secret:}")
    private String secret;

    @Value("${jwt.expire-millis:86400000}")
    private long configuredExpireMillis;

    @PostConstruct
    void init() {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "未配置 JWT 密钥。请设置环境变量 JWT_SECRET（至少 "
                            + MIN_SECRET_BYTES + " 个字符的随机串）。");
        }

        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);

        // 先判占位值，再判长度：占位串本身也短，顺序反了会让这条提示永远打不出来
        if (DEV_PLACEHOLDER.equals(secret)) {
            throw new IllegalStateException(
                    "JWT_SECRET 仍是示例占位值，必须替换为真实随机密钥后再启动。");
        }

        if (keyBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "JWT_SECRET 过短（当前 " + keyBytes.length + " 字节，至少需要 "
                            + MIN_SECRET_BYTES + " 字节）。生成方式示例：openssl rand -base64 48");
        }

        secretKey = Keys.hmacShaKeyFor(keyBytes);
        expireMillis = configuredExpireMillis;

        log.info("JWT 密钥已加载（{} 字节），令牌有效期 {} 毫秒", keyBytes.length, expireMillis);
    }

    /**
     * 生成 JWT。
     *
     * @param claims 载荷
     * @return JWT 字符串
     */
    public static String genJWT(Map<String, Object> claims) {
        requireInitialized();

        return Jwts.builder()
                .setClaims(claims)
                .setExpiration(new Date(System.currentTimeMillis() + expireMillis))
                .signWith(secretKey)
                .compact();
    }

    /**
     * 解析 JWT，校验签名与过期时间。
     *
     * @param jwt JWT 字符串
     * @return 载荷
     */
    public static Claims parseJWT(String jwt) {
        requireInitialized();

        return Jwts.parser()
                .setSigningKey(secretKey)
                .build()
                .parseClaimsJws(jwt)
                .getBody();
    }

    private static void requireInitialized() {
        if (secretKey == null) {
            throw new IllegalStateException("JwtUtils 尚未初始化，请确认 Spring 容器已启动");
        }
    }
}
