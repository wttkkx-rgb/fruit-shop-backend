package com.itwangkai.service.impl;

import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.itwangkai.mapper.EmpMapper;
import com.itwangkai.pojo.Emp;
import com.itwangkai.pojo.PageBean;
import com.itwangkai.service.EmpService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class EmpServiceImpl implements EmpService {

    @Autowired
    private EmpMapper empMapper;
    @Override
    public PageBean page(Integer page, Integer pageSize, String name, String gender, LocalDate hireDate, LocalDateTime lastLoginAt) {
        // 分页查询
        PageHelper.startPage(page, pageSize);

        // 分页查询员工
        List<Emp> empList = empMapper.list(name, gender, hireDate, lastLoginAt);
        Page<Emp> p = (Page<Emp>) empList;

        //封装分页结果
        PageBean pageBean = new PageBean(p.getTotal(), p.getResult());

        return pageBean;
       }

    @Override
    public void add(Emp emp) {
        emp.setHireDate(LocalDate.now());
        emp.setLastLoginAt(LocalDateTime.now());
        empMapper.insert(emp);
    }

    @Override
    public void delete(List<Integer> ids) {
        empMapper.delete(ids);
    }

    @Override
    public Emp getById(Integer id) {
        return empMapper.getById(id);
    }

    @Override
    public void update(Emp emp) {
        emp.setLastLoginAt(LocalDateTime.now());
        empMapper.update(emp);
    }

    public Emp login(Emp emp) {
        return empMapper.getByUsernameAndPassword(emp);
    }
}
