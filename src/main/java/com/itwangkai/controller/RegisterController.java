package com.itwangkai.controller;

import com.itwangkai.pojo.Emp;
import com.itwangkai.pojo.RegisterRequest;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.EmpService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 自助注册接口（公开，无需登录）。
 *
 * <p><b>权限边界</b>：这是唯一一个「未登录可写 user 表」的入口，所以它的安全约束
 * 必须写在服务端而不是前端：
 * <ul>
 *   <li>角色强制为 {@code employee}、状态强制为 {@code active} —— 注册通道
 *       永远不能产出管理员，否则任何人都能自助提权</li>
 *   <li>入参只有账号 / 密码 / 名称（{@link RegisterRequest}），
 *       客户端传 {@code role}、{@code status}、{@code id} 会被直接忽略</li>
 *   <li>落库的 {@code merchantId} 取服务端上下文，不取请求体</li>
 * </ul>
 *
 * <p>注册成功后<b>不</b>自动签发 token：调用方拿到结果后需要再走一次
 * {@code POST /login}。这样「注册」与「登录」两条链路各自独立，
 * 登录侧的降级/审计逻辑不需要为注册再开一个旁路。
 */
@Slf4j
@RestController
public class RegisterController {

    @Autowired
    private EmpService empService;

    /**
     * 开放注册。响应契约与其它接口一致：{@code { code, msg, data }}。
     *
     * <p>校验失败（账号被占用、密码太短等）由 {@code GlobalExceptionHandler}
     * 统一兜成 {@code Result.error(消息)}，前端直接展示 {@code msg} 即可。
     */
    @PostMapping("/register")
    public Result register(@RequestBody RegisterRequest request) {
        // 只记录账号，不记录密码
        log.info("用户自助注册: username={}",
                request == null ? null : request.getUsername());

        Emp created = empService.register(request);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", created.getId());
        data.put("username", created.getUsername());
        data.put("name", created.getName());
        // 角色与状态由服务端决定，回显出来便于前端提示「已创建为员工账号」
        data.put("role", created.getRole());
        data.put("status", created.getStatus());

        return Result.success(data);
    }
}
