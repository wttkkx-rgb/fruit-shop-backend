package com.itwangkai.common;

import com.itwangkai.utils.JwtUtils;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.util.StringUtils;

/**
 * 请求级商家上下文。
 *
 * <p>租户隔离属于鉴权的一部分，必须由服务端从已校验签名的 JWT 中解析，
 * 而不是固定常量、更不能由前端传入。解析结果放入 {@link ThreadLocal}，
 * 供 Service / Mapper 层在本次请求内读取。
 *
 * <p>写入与清理统一由登录拦截器负责，业务代码只调用 {@link #merchantId()} 读取。
 * 请求结束后拦截器调用 {@link #clear()}，避免线程池复用导致跨租户串数据。
 */
public final class MerchantContext {

    /** JWT 中承载商家 ID 的声明名。 */
    public static final String CLAIM_MERCHANT_ID = "merchantId";

    /** JWT 中承载用户名的声明名。 */
    public static final String CLAIM_NAME = "name";

    /** JWT 中承载用户名（登录账号）的声明名。 */
    public static final String CLAIM_USERNAME = "username";

    /** JWT 中承载用户主键的声明名。 */
    public static final String CLAIM_USER_ID = "id";

    /** 单商家演示模式的兜底值，仅在未登录的公开接口下使用。 */
    private static final String DEFAULT_MERCHANT_ID = "MERCHANT0001";

    private static final String DEFAULT_OPERATOR = "管理员";

    private static final ThreadLocal<String> MERCHANT_ID_HOLDER = new ThreadLocal<>();

    private static final ThreadLocal<String> OPERATOR_NAME_HOLDER = new ThreadLocal<>();

    private static final ThreadLocal<String> USER_ID_HOLDER = new ThreadLocal<>();

    /**
     * 当前对话所归属的 AI 会话 ID。
     *
     * <p>AI 工具在生成写操作提案时需要知道「这条提案属于哪个会话」。若把 sessionId
     * 做成 {@code @Tool} 参数交给模型填写，模型就有机会伪造归属会话，跨会话写入
     * 提案记录。因此改由 {@code AiAssistantService.sendMessage} 在发起模型调用前
     * 写入本上下文，工具侧只读不写。
     */
    private static final ThreadLocal<String> AI_SESSION_ID_HOLDER = new ThreadLocal<>();

    private MerchantContext() {
    }

    /**
     * 解析 JWT 并写入当前请求的商家上下文，由登录拦截器在校验通过后调用。
     */
    public static void setFromJwt(String jwt) {
        Claims claims = JwtUtils.parseJWT(jwt);

        String merchantId = claims.get(CLAIM_MERCHANT_ID, String.class);

        if (StringUtils.hasText(merchantId)) {
            MERCHANT_ID_HOLDER.set(merchantId);
        }

        String name = claims.get(CLAIM_NAME, String.class);

        if (StringUtils.hasText(name)) {
            OPERATOR_NAME_HOLDER.set(name);
        }

        String userId = claims.get(CLAIM_USER_ID, String.class);

        if (StringUtils.hasText(userId)) {
            USER_ID_HOLDER.set(userId);
        }
    }

    /**
     * 手动写入上下文，供测试或非 HTTP 场景使用。
     */
    public static void set(String merchantId, String operatorName) {
        if (StringUtils.hasText(merchantId)) {
            MERCHANT_ID_HOLDER.set(merchantId);
        }

        if (StringUtils.hasText(operatorName)) {
            OPERATOR_NAME_HOLDER.set(operatorName);
        }
    }

    /**
     * 手动写入完整上下文，供测试或非 HTTP 场景使用。
     */
    public static void set(String merchantId, String operatorName, String userId) {
        set(merchantId, operatorName);

        if (StringUtils.hasText(userId)) {
            USER_ID_HOLDER.set(userId);
        }
    }

    /**
     * 当前请求的商家 ID。
     *
     * <p>正常情况下由拦截器从 JWT 解析写入；若未写入（如未登录的公开接口），
     * 退回单商家演示默认值以保持向后兼容。
     */
    public static String merchantId() {
        String merchantId = MERCHANT_ID_HOLDER.get();

        return StringUtils.hasText(merchantId) ? merchantId : DEFAULT_MERCHANT_ID;
    }

    /**
     * 当前登录用户主键。
     *
     * <p>用于读取 {@code user} 表上与用户绑定的偏好，例如
     * {@code active_ai_session_id}。未登录时返回 {@code null}，调用方需自行兜底。
     */
    public static String userId() {
        return USER_ID_HOLDER.get();
    }

    /**
     * 写入当前对话的 AI 会话 ID，由 {@code AiAssistantService} 在调用模型前设置。
     *
     * <p>与商家/用户上下文一样是请求级的，请求结束必须调用 {@link #clear()}。
     */
    public static void setAiSessionId(String sessionId) {
        if (StringUtils.hasText(sessionId)) {
            AI_SESSION_ID_HOLDER.set(sessionId);
        } else {
            AI_SESSION_ID_HOLDER.remove();
        }
    }

    /**
     * 当前对话的 AI 会话 ID，供写工具在生成提案时记录归属。
     *
     * <p>未设置时返回 {@code null}——写工具会因此报错，而不是把提案挂到错误会话下。
     */
    public static String aiSessionId() {
        return AI_SESSION_ID_HOLDER.get();
    }

    /**
     * 当前操作人名称，用于库存变动记录、售后时间线等审计字段。
     */
    public static String operatorName() {
        String operator = OPERATOR_NAME_HOLDER.get();

        return StringUtils.hasText(operator) ? operator : DEFAULT_OPERATOR;
    }

    /**
     * 从请求头的 JWT 中解析当前操作人名称。
     *
     * <p>保留该方法以兼容既有调用点：优先返回上下文中的值（拦截器已解析），
     * 上下文为空时再就地解析一次请求头。
     */
    public static String operatorName(HttpServletRequest request) {
        String operator = OPERATOR_NAME_HOLDER.get();

        if (StringUtils.hasText(operator)) {
            return operator;
        }

        if (request != null) {
            String token = request.getHeader("token");

            if (StringUtils.hasText(token)) {
                try {
                    Claims claims = JwtUtils.parseJWT(token);
                    Object name = claims.get(CLAIM_NAME);

                    if (name != null && StringUtils.hasText(name.toString())) {
                        return name.toString();
                    }
                } catch (Exception ignored) {
                    // 解析失败时使用默认操作人
                }
            }
        }

        return DEFAULT_OPERATOR;
    }

    /**
     * 清理当前线程上下文，由拦截器在请求结束后调用。
     */
    public static void clear() {
        MERCHANT_ID_HOLDER.remove();
        OPERATOR_NAME_HOLDER.remove();
        USER_ID_HOLDER.remove();
        AI_SESSION_ID_HOLDER.remove();
    }
}
