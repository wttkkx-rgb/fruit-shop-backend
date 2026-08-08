package com.itwangkai.common;

import com.itwangkai.utils.JwtUtils;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.util.StringUtils;

/**
 * 当前演示环境商家信息。
 * 种子数据中全部业务数据使用 MERCHANT0001；
 * 后续接入商家隔离时，应从 JWT 中解析 merchantId。
 */
public final class MerchantContext {

    public static final String MERCHANT_ID = "MERCHANT0001";

    private MerchantContext() {
    }

    /**
     * 从请求头的 JWT 中解析当前操作人名称
     */
    public static String operatorName(HttpServletRequest request) {
        String token = request.getHeader("token");

        if (StringUtils.hasLength(token)) {
            try {
                Claims claims = JwtUtils.parseJWT(token);
                Object name = claims.get("name");

                if (name != null && StringUtils.hasLength(name.toString())) {
                    return name.toString();
                }
            } catch (Exception ignored) {
                // 解析失败时使用默认操作人
            }
        }

        return "管理员";
    }
}
