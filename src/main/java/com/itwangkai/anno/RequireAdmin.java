package com.itwangkai.anno;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记「仅管理员可访问」的接口。
 *
 * <p>由 {@code AdminCheckInterceptor} 读取并强制校验，是本项目引入权限模型后
 * 唯一的接口级鉴权开关。标注在方法上即生效；标注在类上表示该 Controller
 * 全部方法都要求管理员（方法级注解优先级更高，可用于在类级注解下开洞）。
 *
 * <p><b>为什么用注解而不是在拦截器里写路径白名单</b>：路径白名单会和
 * {@code @RequestMapping} 的写法脱钩——改一次路由前缀、加一个子路径，
 * 白名单就静默失效，而失效的表现是「越权访问成功」，没人会发现。
 * 注解跟着方法走，重构路由时不会丢。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface RequireAdmin {
}
