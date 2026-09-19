package com.itwangkai.service.impl;

import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.EmpMapper;
import com.itwangkai.pojo.Emp;
import com.itwangkai.pojo.PageBean;
import com.itwangkai.service.EmpService;
import com.itwangkai.utils.IdUtils;
import com.itwangkai.utils.PasswordUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class EmpServiceImpl implements EmpService {

    @Autowired
    private EmpMapper empMapper;

    @Override
    public PageBean page(Integer page, Integer pageSize, String name, String gender,
                         LocalDateTime hireDate, LocalDateTime lastLoginAt) {
        PageHelper.startPage(page, pageSize);

        List<Emp> empList = empMapper.list(name, gender, hireDate, lastLoginAt);
        Page<Emp> p = (Page<Emp>) empList;

        return new PageBean(p.getTotal(), p.getResult());
    }

    @Override
    @Transactional
    public void add(Emp emp) {
        if (!StringUtils.hasText(emp.getUsername())) {
            throw new IllegalArgumentException("登录账号不能为空");
        }

        if (empMapper.countByUsername(emp.getUsername()) > 0) {
            throw new IllegalArgumentException("登录账号已存在：" + emp.getUsername());
        }

        // 明文密码只用于当次摘要计算，不落库
        String rawPassword = StringUtils.hasText(emp.getPassword())
                ? emp.getPassword()
                : "123456";
        String salt = PasswordUtils.generateSalt();

        emp.setId(IdUtils.next("USR"));
        emp.setMerchantId(MerchantContext.merchantId());
        emp.setPasswordSalt(salt);
        emp.setPasswordHash(PasswordUtils.hash(salt, rawPassword));
        emp.setPassword(null);

        emp.setHireDate(LocalDate.now());
        emp.setLastLoginAt(LocalDateTime.now());

        if (!StringUtils.hasText(emp.getStatus())) {
            emp.setStatus("active");
        }

        empMapper.insert(emp);
    }

    @Override
    @Transactional
    public void delete(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("请选择要删除的员工");
        }

        empMapper.delete(ids);
    }

    @Override
    public Emp getById(String id) {
        return empMapper.getById(id);
    }

    @Override
    @Transactional
    public void update(Emp emp) {
        // 若前端提交了新密码，则重新生成盐值与摘要；否则不动密码字段
        if (StringUtils.hasText(emp.getPassword())) {
            String salt = PasswordUtils.generateSalt();
            emp.setPasswordSalt(salt);
            emp.setPasswordHash(PasswordUtils.hash(salt, emp.getPassword()));
            emp.setPassword(null);
        } else {
            emp.setPasswordSalt(null);
            emp.setPasswordHash(null);
        }

        empMapper.update(emp);
    }

    @Override
    public Emp login(Emp emp) {
        if (emp == null
                || !StringUtils.hasText(emp.getUsername())
                || !StringUtils.hasText(emp.getPassword())) {
            throw new IllegalArgumentException("请输入账号和密码");
        }

        // 明文密码仅在 SQL 内参与摘要计算，不落库
        Emp authenticated = empMapper.getByUsernameAndPassword(emp);

        if (authenticated != null) {
            empMapper.updateLastLoginAt(authenticated.getId(), LocalDateTime.now());

            // 清空敏感字段，避免被序列化返回给前端
            authenticated.setPassword(null);
            authenticated.setPasswordSalt(null);
            authenticated.setPasswordHash(null);
        }

        return authenticated;
    }
}
