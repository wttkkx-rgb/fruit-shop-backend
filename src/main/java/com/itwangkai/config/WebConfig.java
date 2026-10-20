package com.itwangkai.config;

import com.itwangkai.interceptor.AdminCheckInterceptor;
import com.itwangkai.interceptor.LoginCheckInterceptor;
import com.itwangkai.service.LocalFileStorageService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Arrays;
import java.util.List;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    /** 本地上传图片的访问路径，与 LocalFileStorageService 返回的地址保持一致。 */
    private static final String UPLOADS_PATTERN = "/uploads/**";

    /** 允许跨域的来源白名单，来自 app.cors.allowed-origin-patterns，逗号分隔。 */
    @Value("${app.cors.allowed-origin-patterns:}")
    private String allowedOriginPatterns;

    @Autowired
    private LoginCheckInterceptor loginCheckInterceptor;

    @Autowired
    private AdminCheckInterceptor adminCheckInterceptor;

    @Autowired
    private LocalFileStorageService localFileStorageService;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 登录接口的放行由 LoginCheckInterceptor 内部精确匹配处理，
        // 这里不再重复写 excludePathPatterns("/login")，避免两处规则不一致。
        //
        // 唯一的例外是 /uploads/**：那是本地上传图片的静态访问路径，不是接口。
        // 浏览器用 <img src> 取图时不会带 token 请求头，挂上拦截器会一律
        // NOT_LOGIN，图片全变破图；而且静态资源没有「写操作」可言，
        // 在这里排除不影响任何接口的鉴权。
        registry.addInterceptor(loginCheckInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(UPLOADS_PATTERN);

        // 顺序不能颠倒：AdminCheckInterceptor 依赖前一个拦截器把角色写进
        // MerchantContext。Spring 的 afterCompletion 逆序回调，因此上下文清理
        // 仍然发生在整条链路最后，不会出现「权限还没判、上下文已被清掉」。
        registry.addInterceptor(adminCheckInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(UPLOADS_PATTERN);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // 本地图片：把 app.upload.local-dir 目录挂到 /uploads/** 上。
        // 注意 frontend 拿到的是 /api/uploads/...，nginx 去掉 /api 前缀后
        // 正好命中这里（见 LocalFileStorageService）。
        registry.addResourceHandler(UPLOADS_PATTERN)
                .addResourceLocations(localFileStorageService.root().toUri().toString());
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
