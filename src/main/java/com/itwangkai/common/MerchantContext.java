package com.itwangkai.common;

import com.itwangkai.utils.JwtUtils;
import com.itwangkai.utils.RoleUtils;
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

    /**
     * JWT 中承载角色码的声明名。
     *
     * <p>与 merchantId 一样属于鉴权依据，只由服务端签发、由服务端解析，
     * 前端即便篡改 localStorage 里的角色展示文案也影响不到这里的判定。
     */
    public static final String CLAIM_ROLE = "role";

    /**
     * JWT 中承载「是否必须先改密码」的声明名。
     *
     * <p>放在 JWT 里而不是每次请求查库：这个标记只在登录那一刻决定要不要拦，
     * 改完密码会让前端重新登录、重新签发，不存在长期过期的问题。
     */
    public static final String CLAIM_MUST_CHANGE_PASSWORD = "mustChangePassword";

    /** 单商家演示模式的兜底值，仅在未登录的公开接口下使用。 */
    private static final String DEFAULT_MERCHANT_ID = "MERCHANT0001";

    private static final String DEFAULT_OPERATOR = "管理员";

    private static final ThreadLocal<String> MERCHANT_ID_HOLDER = new ThreadLocal<>();

    private static final ThreadLocal<String> OPERATOR_NAME_HOLDER = new ThreadLocal<>();

    private static final ThreadLocal<String> USER_ID_HOLDER = new ThreadLocal<>();

    /**
     * 当前登录用户的角色码。
     *
     * <p>由拦截器从已验签的 JWT 解析写入，是 {@link #isAdmin()} 的唯一数据来源。
     * 未登录（公开接口）时为空，{@link #isAdmin()} 按「最小权限」返回 {@code false}。
     */
    private static final ThreadLocal<String> ROLE_HOLDER = new ThreadLocal<>();

    /**
     * 当前对话所归属的 AI 会话 ID。
     *
     * <p>AI 工具在生成写操作提案时需要知道「这条提案属于哪个会话」。若把 sessionId
     * 做成 {@code @Tool} 参数交给模型填写，模型就有机会伪造归属会话，跨会话写入
     * 提案记录。因此改由 {@code AiAssistantService.sendMessage} 在发起模型调用前
     * 写入本上下文，工具侧只读不写。
     */
    private static final ThreadLocal<String> AI_SESSION_ID_HOLDER = new ThreadLocal<>();

    /**
     * 本轮对话中最后一次写操作生成的提案 ID。
     *
     * <p><b>为什么需要这个上下文</b>：写工具（{@code propose_*}）运行在模型回调的
     * 线程里，它生成的提案 ID 原本只能通过「工具返回文本」传回上层——而上层能拿到的
     * 是<b>模型加工后</b>的回复。模型经常把工具返回改写成自然语言（例如
     * 「已为你生成待确认操作」），把内部的 {@code [PROPOSAL_ID:…]} 标记丢掉，
     * 导致提案虽然落库却无法回填到消息上，前端因此渲染不出「确认执行」按钮，
     * 提案永远卡在 pending。
     *
     * <p>把它放进 {@link ThreadLocal} 后，上层可以在模型返回后<b>确定性</b>地取到
     * 提案 ID，不再依赖模型是否愿意原样回抄一段内部标记。
     *
     * <p>与其它上下文一样是请求级的：{@code AiAssistantService} 在发起模型调用前
     * 清空、调用后读取，由拦截器在请求结束时统一 {@link #clear()}。
     */
    private static final ThreadLocal<String> AI_PROPOSAL_ID_HOLDER = new ThreadLocal<>();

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

        // 角色码统一走 RoleUtils 归一化：JWT 里可能是旧中文值，
        // 归一化后 isAdmin() 只认 admin，未知值一律落到 employee
        setRole(claims.get(CLAIM_ROLE, String.class));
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
     * 手动写入角色码，供测试或非 HTTP 场景使用。
     *
     * <p>入参先经 {@link RoleUtils#normalize(String)} 收敛，因此传中文「管理员」
     * 或英文 {@code admin} 效果一致；传 {@code null} 视为员工。
     */
    public static void setRole(String rawRole) {
        ROLE_HOLDER.set(RoleUtils.normalize(rawRole));
    }

    /**
     * 当前登录用户的角色码，取值必为 {@code admin} 或 {@code employee}。
     */
    public static String role() {
        return RoleUtils.normalize(ROLE_HOLDER.get());
    }

    /**
     * 当前登录用户是否管理员。
     *
     * <p>未登录、角色缺失或角色值无法识别时一律返回 {@code false}——
     * 权限判定必须 fail-closed，宁可拒绝合法请求也不能放行越权请求。
     */
    public static boolean isAdmin() {
        return RoleUtils.isAdmin(ROLE_HOLDER.get());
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
     * 记录本轮对话生成的提案 ID，由写工具在落库成功后调用。
     *
     * <p>只保留<b>最后一次</b>写入的值：多轮工具调用时，最终生效的是最后一次提案，
     * 这与原先「从文本里取最后一个标记」的语义一致。
     */
    public static void setAiProposalId(String proposalId) {
        if (StringUtils.hasText(proposalId)) {
            AI_PROPOSAL_ID_HOLDER.set(proposalId);
        }
    }

    /**
     * 读取本轮对话生成的提案 ID；没有提案时返回 {@code null}。
     */
    public static String aiProposalId() {
        return AI_PROPOSAL_ID_HOLDER.get();
    }

    /**
     * 清空本轮提案记录，由 {@code AiAssistantService} 在发起模型调用<b>之前</b>调用。
     *
     * <p>必须先清空：线程池会复用线程，若不清空则上一次请求残留的提案 ID 会被
     * 误当成这一次的结果回填，导致消息挂上不相干的提案。
     */
    public static void clearAiProposalId() {
        AI_PROPOSAL_ID_HOLDER.remove();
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
        ROLE_HOLDER.remove();
        AI_SESSION_ID_HOLDER.remove();
        AI_PROPOSAL_ID_HOLDER.remove();
    }
}
