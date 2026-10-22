package com.itwangkai.controller;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.pojo.Emp;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.EmpService;
import com.itwangkai.utils.JwtUtils;
import com.itwangkai.utils.RoleUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

@Slf4j
@RestController
public class LoginController {

    @Autowired
    private EmpService empService;

    @PostMapping("/login")
    public Result login(@RequestBody Emp emp) {
        // 不打印明文密码，只记录账号
        log.info("员工登录: username={}", emp == null ? null : emp.getUsername());

        Emp e = empService.login(emp);

        if (e == null) {
            return Result.error("账号或密码错误");
        }

        Map<String, Object> claims = new HashMap<>();
        claims.put("id", e.getId());
        // merchantId 是租户隔离的依据，必须由服务端签发，
        // 后续请求由拦截器解析后写入 MerchantContext
        claims.put(MerchantContext.CLAIM_MERCHANT_ID, e.getMerchantId());
        claims.put(MerchantContext.CLAIM_NAME, e.getName());
        claims.put("username", e.getUsername());
        // 角色码统一归一化为 admin / employee 再签发：库里可能残留历史中文值，
        // 出网前收敛一次，后续所有鉴权点就只需认两种取值
        claims.put(MerchantContext.CLAIM_ROLE, RoleUtils.normalize(e.getRole()));
        claims.put("avatar", e.getAvatar() == null ? "" : e.getAvatar());
        // 管理员重置过密码的账号，登录时带上这个标记，前端据此强制改密。
        // 用 Boolean.TRUE.equals 而不是直接放 Boolean：库里该列可能为 null（历史数据）。
        claims.put(MerchantContext.CLAIM_MUST_CHANGE_PASSWORD,
                Boolean.TRUE.equals(e.getMustChangePassword()));

        String jwt = JwtUtils.genJWT(claims);

        return Result.success(jwt);
    }
}
