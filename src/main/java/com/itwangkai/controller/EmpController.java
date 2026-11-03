package com.itwangkai.controller;

import com.itwangkai.anno.RequireAdmin;
import com.itwangkai.common.MerchantContext;
import com.itwangkai.pojo.Emp;
import com.itwangkai.pojo.PageBean;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.EmpService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 员工（登录用户）管理接口。
 *
 * <p><b>权限边界</b>（2026-09-22 引入，此前完全没有任何鉴权）：
 * <ul>
 *   <li>列表 / 新建 / 删除 —— {@link RequireAdmin}，员工一律拒绝，
 *       由 {@code AdminCheckInterceptor} 在进入本类之前拦下</li>
 *   <li>{@code PUT /merchant} —— 员工可以改<b>自己</b>的姓名、头像、密码
 *       （顶部「用户设置」在用），但不能改别人，也不能改职位与账号状态</li>
 *   <li>{@code GET /merchant/{id}} —— 员工只能查自己</li>
 * </ul>
 *
 * <p>为什么 {@code PUT} 不能整个标 {@code @RequireAdmin}：前端有个合法的
 * 自助场景会走同一个接口（{@code updateEmployeeProfile} 提交自己的 id）。
 * 把它整体锁死会让「用户设置」对所有非管理员失效，所以这里按<b>操作对象</b>区分，
 * 而不是按接口区分。
 */
@Slf4j
@RestController
@RequestMapping("/merchant")
public class EmpController {

    @Autowired
    private EmpService empService;

    @RequireAdmin
    @GetMapping
    public Result page(@RequestParam(defaultValue = "1") Integer page,
                       @RequestParam(defaultValue = "10") Integer pageSize,
                       String name, String gender,
                       @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime hireDate,
                       @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime lastLoginAt) {
        PageBean pageBean = empService.page(page, pageSize, name, gender, hireDate, lastLoginAt);

        return Result.success(pageBean);
    }

    /**
     * 员工统计（全库口径），供列表页顶部四张卡片使用。
     *
     * <p>必须声明在 {@code @GetMapping("/{id}")} 之前？
     * 其实不必 —— Spring 的路径匹配里精确字面量优先于路径变量，
     * {@code /merchant/statistics} 不会被 {@code /merchant/{id}} 抢走。
     * 放在这里只是让「列表 → 统计 → 单个」读起来顺一些。
     */
    @RequireAdmin
    @GetMapping("/statistics")
    public Result statistics() {
        return Result.success(empService.statistics());
    }

    @RequireAdmin
    @PostMapping
    public Result add(Emp emp) {
        log.info("添加员工: username={}", emp == null ? null : emp.getUsername());
        empService.add(emp);

        return Result.success();
    }

    @RequireAdmin
    @DeleteMapping("/{ids}")
    public Result delete(@PathVariable List<String> ids) {
        log.info("删除员工: {}", ids);
        empService.delete(ids);

        return Result.success();
    }

    /**
     * 重置员工密码。
     *
     * <p>临时密码由服务端随机生成，<b>明文只在这个响应里出现一次</b>，
     * 库里存的仍是盐值 + 摘要。同时把目标账号标记为「必须改密」，
     * 员工下次登录会被前端强制要求换掉。
     *
     * <p>路径用 {@code POST /merchant/{id}/reset-password} 而不是复用
     * {@code PUT /merchant}：那个接口对所有员工开放（自助改资料），
     * 挂在这里就等于任何员工都能重置别人的密码。
     */
    @RequireAdmin
    @PostMapping("/{id}/reset-password")
    public Result resetPassword(@PathVariable String id) {
        log.info("重置员工密码: targetId={} operator={}", id, MerchantContext.userId());

        String temporaryPassword = empService.resetPassword(id);

        Map<String, Object> data = new HashMap<>();
        data.put("temporaryPassword", temporaryPassword);
        data.put("mustChangePassword", true);

        return Result.success(data);
    }

    @GetMapping("/{id}")
    public Result getById(@PathVariable String id) {
        // 员工只能查自己；构造他人 id 猜测也拿不到数据
        if (!MerchantContext.isAdmin() && !Objects.equals(id, MerchantContext.userId())) {
            log.warn("拒绝越权查询员工信息: userId={} targetId={}", MerchantContext.userId(), id);
            return Result.error("无权查看其他员工信息");
        }

        log.info("根据id查询员工: {}", id);
        Emp emp = empService.getById(id);

        // 查不到要显式报错：原先直接 success(emp) 会把 null 当成功返回，
        // 前端拿到 code=1 + data=null 去渲染详情页就是白屏。
        // 商品/订单/客户/会话的详情接口都是这个约定，这里补齐。
        return emp == null
                ? Result.error("员工不存在")
                : Result.success(emp);
    }

    @PutMapping
    public Result update(@RequestBody Emp emp) {
        if (emp == null) {
            return Result.error("员工信息不能为空");
        }

        if (!MerchantContext.isAdmin()) {
            // 非管理员只能改自己
            if (!Objects.equals(emp.getId(), MerchantContext.userId())) {
                log.warn("拒绝越权修改员工信息: userId={} targetId={}",
                        MerchantContext.userId(), emp.getId());
                return Result.error("无权修改其他员工信息");
            }

            // 自助场景只允许改姓名/头像/密码。职位与账号状态必须挡住：
            // 否则任何一个员工都能把自己提成管理员、或把别人的账号停用
            if (emp.getRole() != null || emp.getStatus() != null || emp.getHireDate() != null) {
                log.warn("拒绝员工自助修改受保护字段: userId={}", MerchantContext.userId());
                return Result.error("无权修改职位、账号状态或入职日期");
            }
        }

        log.info("更新员工: id={}", emp.getId());
        empService.update(emp);

        return Result.success();
    }
}
