package com.itwangkai.utils;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Map;

public class JwtUtils {

    private static final String SECRET = "itwangkaiitwangkaiitwangkai12345678";
    private static final long expireTime = 1000 * 60 * 60 * 24;


    /**
     * 生成JWT
     * @param claims 载荷
     * @return JWT
     */
    public static String genJWT(Map<String, Object> claims) {
        // 密钥：必须足够长！至少32个字符
        String secret = "itwangkaiitwangkaiitwangkai12345678";
        SecretKey secretKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));

        String jwt = Jwts.builder()
                .setClaims(claims)// 设置载荷
                .setExpiration(new Date(System.currentTimeMillis() + 3600000))// 设置过期时间
                .signWith(secretKey) // 传入密钥，自动识别算法
                .compact();// 生成JWT

        return jwt;
    }

    /**
     * 解析JWT
     * @param jwt JWT
     * @return 载荷
     */
    public static Claims parseJWT(String jwt) {
        String secret = "itwangkaiitwangkaiitwangkai12345678";
        SecretKey secretKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));

        Claims claims = Jwts.parser()
                .setSigningKey(secretKey)
                .build()
                .parseClaimsJws(jwt) // 校验签名+过期时间
                .getBody();

        return claims;
    }
}
