package com.itwangkai.interceptor;

import com.alibaba.fastjson2.JSONObject;
import com.itwangkai.anno.RequireAdmin;
import com.itwangkai.common.MerchantContext;
import com.itwangkai.pojo.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

/**
 * 管理员权限拦截器。
 *
 * <p><b>背景</b>：本项目的登录拦截器只校验「令牌是否有效」，不区分身份。
 * 结果是一个 disabled 之外的任意账号——哪怕是最普通的店员——都能调
 * {@code POST /merchant} 建一个管理员账号、或 {@code DELETE /merchant/USR0001}
 * 把店长删掉。这是明确的高危缺陷。
 *
 * <p><b>职责</b>：只做一件事——若处理方法（或其所在类）标注了
 * {@link RequireAdmin}，则要求 {@link MerchantContext#isAdmin()} 为真，否则拒绝。
 * 没有标注的接口一律放行，因此本拦截器是<b>逐接口 opt-in</b> 的，
 * 不会误伤现存业务接口。
 *
 * <p><b>为什么能信任 {@link MerchantContext} 里的角色</b>：该值由
 * {@code LoginCheckInterceptor} 从<b>已验签</b>的 JWT 中解析写入。
 * 前端可以随便改 localStorage 里的展示角色，但改不动签名，
 * 所以伪造角色只会让界面显示得好看，真正的请求照样被这里拦下。
 *
 * <p>注册顺序必须在 {@code LoginCheckInterceptor} <b>之后</b>：
 * 依赖它先把角色写进上下文；同时 Spring 的 {@code afterCompletion} 是逆序回调的，
 * 这样上下文清理仍然发生在链路最末。
 */
@Slf4j
@Component
public class AdminCheckInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {

        // 静态资源、跨域预检等非方法处理对象：没有可判定的接口语义，直接放行
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }

        if (!requiresAdmin(handlerMethod)) {
            return true;
        }

        if (MerchantContext.isAdmin()) {
            return true;
        }

        log.warn("越权访问被拒绝：userId={} role={} {} {}",
                MerchantContext.userId(), MerchantContext.role(),
                request.getMethod(), request.getRequestURI());

        reject(response);

        return false;
    }

    /**
     * 判断该处理方法是否要求管理员。
     *
     * <p>方法级与类级注解取<b>并集</b>，不做「方法级可豁免类级」的例外开关：
     * 否则类上标了 {@code @RequireAdmin} 之后，任何一个方法只要顺手加一行注解
     * 就能把自己从鉴权里摘出去，而这种「静默开洞」在代码评审里极难被发现。
     */
    private boolean requiresAdmin(HandlerMethod handlerMethod) {
        if (AnnotationUtils.findAnnotation(handlerMethod.getMethod(), RequireAdmin.class) != null) {
            return true;
        }

        return AnnotationUtils.findAnnotation(handlerMethod.getBeanType(), RequireAdmin.class) != null;
    }

    /**
     * 返回业务层失败响应。
     *
     * <p>沿用本项目 {@code Result} 契约（HTTP 200 + {@code code}），与
     * {@code LoginCheckInterceptor} 的 {@code NOT_LOGIN} 处理保持一致：
     * 前端 {@code request.js} 只看 {@code code}，不看 HTTP 状态码。
     */
    private void reject(HttpServletResponse response) throws Exception {
        Result forbidden = Result.error("无权访问：该操作仅管理员可执行");
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(JSONObject.toJSONString(forbidden));
    }

    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler,
                           @Nullable ModelAndView modelAndView) throws Exception {
        // 无需额外处理
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                @Nullable Exception ex) throws Exception {
        // 上下文由 LoginCheckInterceptor 统一清理，这里不重复清理
    }
}
