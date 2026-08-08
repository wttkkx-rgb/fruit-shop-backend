package com.itwangkai.interceptor;

import com.alibaba.fastjson.JSONObject;
import com.itwangkai.pojo.Result;
import com.itwangkai.utils.JwtUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

@Slf4j
@Component
public class LoginCheckInterceptor implements HandlerInterceptor {

    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {

        // 跨域预检请求直接放行
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        //获取请求url
        String requestURI = request.getRequestURI().toString();
        log.info("请求url:{}",requestURI);

        //判断请求url是否是登录接口
        if (requestURI.contains("/login")) {
            log.info("登录接口");
            return true;
        }

        //判断请求头中的token
        String jwt = request.getHeader("token");
        log.info("jwt:{}",jwt);

        //判断token是否为空
        if(!StringUtils.hasLength(jwt)){
            log.info("token为空");
            Result error = Result.error("NOT_LOGIN");
            //手动转换为json字符串
            String noLoginError = JSONObject.toJSONString(error);
            response.getWriter().write(noLoginError);
            return false;
        }

        //解析token，如果解析失败，返回错误信息
        try {
            JwtUtils.parseJWT(jwt);
        } catch (Exception e) {
            log.info("JWT解析失败,返回错误", e);
            Result error = Result.error("NOT_LOGIN");
            //手动转换为json字符串
            String noLoginJson = JSONObject.toJSONString(error);
            response.getWriter().write(noLoginJson);
            return false;
        }

        //如果解析成功，返回true
        log.info("JWT解析成功");
        return true;
    }

    @Override// 目标方法执行后执行，返回值为void
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler, @Nullable ModelAndView modelAndView) throws Exception {
        System.out.println("postHandle ...");
    }

    @Override// 目标方法执行完成后执行，返回值为void 最后执行
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, @Nullable Exception ex) throws Exception {
        System.out.println("afterCompletion ...");
    }

}

