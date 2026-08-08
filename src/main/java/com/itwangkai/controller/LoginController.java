package com.itwangkai.controller;

import com.itwangkai.pojo.Emp;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.EmpService;
import com.itwangkai.utils.JwtUtils;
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
        log.info("员工登录:{}", emp);
        Emp e = empService.login(emp);

        // 登录成功
        if (e != null) {
            Map<String, Object> claims = new HashMap<>();
            claims.put("id", e.getId());
            claims.put("name", e.getName());
            claims.put("username", e.getUsername());
            claims.put("avatar", e.getAvatar() == null ? "" : e.getAvatar());

            String jwt = JwtUtils.genJWT(claims); // jwt包含登录的员工信息
            return Result.success(jwt);
        }

        //登录失败，返回失败响应
        return Result.error("登录失败");

    }
}
