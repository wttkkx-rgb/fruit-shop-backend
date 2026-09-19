package com.itwangkai.controller;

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
import java.util.List;

@Slf4j
@RestController
@RequestMapping("/merchant")
public class EmpController {

    @Autowired
    private EmpService empService;

    @GetMapping
    public Result page(@RequestParam(defaultValue = "1") Integer page,
                       @RequestParam(defaultValue = "10") Integer pageSize,
                       String name, String gender,
                       @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime hireDate,
                       @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime lastLoginAt) {
        PageBean pageBean = empService.page(page, pageSize, name, gender, hireDate, lastLoginAt);

        return Result.success(pageBean);
    }

    @PostMapping
    public Result add(Emp emp) {
        log.info("添加员工: username={}", emp == null ? null : emp.getUsername());
        empService.add(emp);

        return Result.success();
    }

    @DeleteMapping("/{ids}")
    public Result delete(@PathVariable List<String> ids) {
        log.info("删除员工: {}", ids);
        empService.delete(ids);

        return Result.success();
    }

    @GetMapping("/{id}")
    public Result getById(@PathVariable String id) {
        log.info("根据id查询员工: {}", id);
        Emp emp = empService.getById(id);

        return Result.success(emp);
    }

    @PutMapping
    public Result update(@RequestBody Emp emp) {
        log.info("更新员工: id={}", emp == null ? null : emp.getId());
        empService.update(emp);

        return Result.success();
    }
}
