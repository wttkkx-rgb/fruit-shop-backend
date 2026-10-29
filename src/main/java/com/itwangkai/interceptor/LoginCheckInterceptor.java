package com.itwangkai.interceptor;

import com.alibaba.fastjson2.JSONObject;
import com.itwangkai.common.MerchantContext;
import com.itwangkai.pojo.Result;
import com.itwangkai.utils.JwtUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

import java.util.Set;

/**
 * 登录校验拦截器。
 *
 * <p>校验通过后会把 JWT 中的 merchantId / name 写入 {@link MerchantContext}，
 * 请求结束时清理，避免线程复用串租户。
 *
 * <p><b>白名单必须是精确匹配</b>：早期用 {@code contains("/login")}，
 * 那样任何形如 {@code /xxx/login} 的新路由都会被静默放行，属于典型的越权隐患。
 */
@Slf4j
@Component
public class LoginCheckInterceptor implements HandlerInterceptor {

    /** 免登录路径，精确匹配 requestURI。 */
    private static final String LOGIN_URI = "/login";

    /**
     * 自助注册路径，精确匹配 requestURI。
     *
     * <p>注册必然是未登录状态发起的，所以它必须和登录一样免鉴权。
     * 放行只代表「不用带 token」，接口本身的安全约束（角色强制为员工、
     * 不接受客户端传入 role/status）由 {@code RegisterController} +
     * {@code EmpServiceImpl#register} 保证，与拦截器无关 —— 不要把
     * 「免登录」和「免校验」混为一谈。
     */
    private static final String REGISTER_URI = "/register";

    /** 探活端点，供容器编排与负载均衡调用，无需登录。 */
    private static final String HEALTH_URI = "/actuator/health";

    /** 免登录白名单。用集合 + 精确匹配，避免未来新增路径被意外放行。 */
    private static final Set<String> WHITELIST = Set.of(LOGIN_URI, REGISTER_URI, HEALTH_URI);

    @Value("${logging.request-uri:false}")
    private boolean logRequestUri;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {

        // 跨域预检请求直接放行
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String requestURI = request.getRequestURI();

        if (logRequestUri) {
            log.debug("请求url:{}", requestURI);
        }

        if (WHITELIST.contains(requestURI)) {
            return true;
        }

        String jwt = request.getHeader("token");

        if (!StringUtils.hasLength(jwt)) {
            log.debug("token 为空，拒绝访问 {}", requestURI);
            return reject(response);
        }

        try {
            // 校验签名与过期时间，同时写入请求级商家上下文
            MerchantContext.setFromJwt(jwt);
        } catch (Exception e) {
            log.debug("JWT 解析失败，拒绝访问 {}：{}", requestURI, e.getMessage());
            return reject(response);
        }

        return true;
    }

    private boolean reject(HttpServletResponse response) throws Exception {
        Result error = Result.error("NOT_LOGIN");
        String noLoginJson = JSONObject.toJSONString(error);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(noLoginJson);

        return false;
    }

    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler,
                           @Nullable ModelAndView modelAndView) throws Exception {
        // 无需额外处理
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                @Nullable Exception ex) throws Exception {
        // 清理线程上下文，防止线程池复用导致跨租户串数据
        MerchantContext.clear();
    }
}
