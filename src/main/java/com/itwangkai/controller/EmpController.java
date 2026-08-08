package com.itwangkai.controller;

import com.itwangkai.pojo.Emp;
import com.itwangkai.pojo.PageBean;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.EmpService;
import lombok.extern.java.Log;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.annotations.Delete;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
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
                       @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate hireDate,
                       @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime lastLoginAt) {
        PageBean pageBean = empService.page(page,pageSize,name,gender,hireDate,lastLoginAt);

        return Result.success(pageBean);
    }



    @PostMapping
    public Result add(Emp emp) {
        log.info(" 添加员工: {}", emp);
        empService.add(emp);
        return Result.success();
    }


    @DeleteMapping("/{ids:\\d+(?:,\\d+)*}")
    public Result delete(@PathVariable List<Integer> ids) {
        log.info(" 删除员工: {}", ids);
        empService.delete(ids);
        return Result.success();
    }

    @GetMapping("/{id:\\d+}")
    public Result getById(@PathVariable Integer id) {
        log.info(" 根据id查询员工: {}", id);
        Emp emp = empService.getById(id);
        return Result.success(emp);
    }

    @PutMapping
    public Result update( @RequestBody Emp emp) {
        log.info(" 更新员工: {}", emp);
        empService.update(emp);
        return Result.success();
    }


























}
