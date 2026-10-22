package com.itwangkai.controller;

import com.itwangkai.pojo.Customer;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.CustomerService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/merchant/customers")
public class CustomerController {

    @Autowired
    private CustomerService customerService;

    @GetMapping
    public Result page(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer pageSize,
            String keyword, String memberLevel, String status,
            String sortField, String sortOrder) {
        return Result.success(customerService.page(
                keyword, memberLevel, status, page, pageSize, sortField, sortOrder));
    }

    @GetMapping("/{id}")
    public Result getById(@PathVariable String id) {
        Customer customer = customerService.detail(id);

        return customer == null
                ? Result.error("客户不存在")
                : Result.success(customer);
    }

    @PutMapping("/{id}/profile")
    public Result updateProfile(
            @PathVariable String id,
            @RequestBody(required = false) Map<String, Object> body) {
        return Result.success(customerService.updateProfile(
                id,
                textField(body, "memberLevel"),
                textField(body, "status"),
                listField(body, "tags"),
                listField(body, "preferredCategories"),
                textField(body, "remark")));
    }

    /**
     * 取字符串字段；键不存在或值为 null 时返回 null，语义是「本次不修改」。
     *
     * <p>⚠️ 不能用 {@code String.valueOf(body.get(key))}：键缺失时它返回的是
     * 四个字母 {@code "null"}，会被当成真实值写进库。客户备注曾因此被写成
     * {@code null}，会员等级则撞 enum 约束报「数据库操作失败」。
     */
    private static String textField(Map<String, Object> body, String key) {
        Object value = body == null ? null : body.get(key);

        return value == null ? null : String.valueOf(value).trim();
    }

    /**
     * 取字符串数组字段；键不存在或不是数组时返回 null，语义是「本次不修改」。
     *
     * <p>显式传空数组才是「清空」，两者必须区分开 —— 否则一个只改会员等级的
     * 请求会把该客户的标签和偏好全部删掉。
     */
    private static List<String> listField(Map<String, Object> body, String key) {
        Object value = body == null ? null : body.get(key);

        if (!(value instanceof List<?> list)) {
            return null;
        }

        return list.stream()
                .filter(java.util.Objects::nonNull)
                .map(String::valueOf)
                .toList();
    }
}
