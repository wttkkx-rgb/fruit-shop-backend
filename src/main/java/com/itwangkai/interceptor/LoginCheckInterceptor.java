package com.itwangkai.interceptor;

import com.alibaba.fastjson.JSONObject;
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

/**
 * 登录校验拦截器。
 *
 * <p>校验通过后会把 JWT 中的 merchantId / name 写入 {@link MerchantContext}，
 * 请求结束时清理，避免线程复用串租户。
 */
@Slf4j
@Component
public class LoginCheckInterceptor implements HandlerInterceptor {

    /** 免登录路径，精确匹配 requestURI。 */
    private static final String LOGIN_URI = "/login";

    /** 探活端点，供容器编排与负载均衡调用，无需登录。 */
    private static final String HEALTH_URI = "/actuator/health";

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

        // 登录接口放行；用精确匹配而非 contains，避免未来新增
        // 含 "/login" 字样的路径被意外放行
        if (LOGIN_URI.equals(requestURI) || HEALTH_URI.equals(requestURI)) {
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
