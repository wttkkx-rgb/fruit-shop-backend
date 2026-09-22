package com.itwangkai.config;

import com.itwangkai.interceptor.AdminCheckInterceptor;
import com.itwangkai.interceptor.LoginCheckInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Arrays;
import java.util.List;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    /** 允许跨域的来源白名单，来自 app.cors.allowed-origin-patterns，逗号分隔。 */
    @Value("${app.cors.allowed-origin-patterns:}")
    private String allowedOriginPatterns;

    @Autowired
    private LoginCheckInterceptor loginCheckInterceptor;

    @Autowired
    private AdminCheckInterceptor adminCheckInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 登录接口的放行由 LoginCheckInterceptor 内部精确匹配处理，
        // 这里不再重复写 excludePathPatterns("/login")，避免两处规则不一致
        registry.addInterceptor(loginCheckInterceptor)
                .addPathPatterns("/**");

        // 顺序不能颠倒：AdminCheckInterceptor 依赖前一个拦截器把角色写进
        // MerchantContext。Spring 的 afterCompletion 逆序回调，因此上下文清理
        // 仍然发生在整条链路最后，不会出现「权限还没判、上下文已被清掉」。
        registry.addInterceptor(adminCheckInterceptor)
                .addPathPatterns("/**");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        List<String> patterns = parseAllowedOriginPatterns();

        // 未配置白名单时不注册任何跨域规则：浏览器同源策略会直接拦掉跨站请求。
        // 这样做的原因是 allowedOriginPatterns("*") 与 allowCredentials(true) 组合
        // 会对任意站点放行带 Cookie/Authorization 的请求，等同于关闭同源保护。
        if (patterns.isEmpty()) {
            return;
        }

        registry.addMapping("/**")
                .allowedOriginPatterns(patterns.toArray(String[]::new))
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                // 前端把令牌放在自定义请求头 token 里，前端代码需要能读到该头
                .exposedHeaders("token")
                .allowCredentials(true)
                .maxAge(3600);
    }

    private List<String> parseAllowedOriginPatterns() {
        if (!StringUtils.hasText(allowedOriginPatterns)) {
            return List.of();
        }

        return Arrays.stream(allowedOriginPatterns.split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                // 通配符 "*" 会让白名单失去意义，直接忽略该值
                .filter(pattern -> !"*".equals(pattern))
                .toList();
    }
}
