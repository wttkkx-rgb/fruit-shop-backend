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
            String keyword, String memberLevel, String status) {
        return Result.success(customerService.page(
                keyword, memberLevel, status, page, pageSize));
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
            @RequestBody Map<String, Object> body) {
        String memberLevel = body == null ? null : String.valueOf(body.get("memberLevel"));
        String status = body == null ? null : String.valueOf(body.get("status"));
        String remark = body == null ? null : String.valueOf(body.get("remark"));

        @SuppressWarnings("unchecked")
        List<String> tags = body == null ? null : (List<String>) body.get("tags");

        @SuppressWarnings("unchecked")
        List<String> preferredCategories = body == null
                ? null : (List<String>) body.get("preferredCategories");

        return Result.success(customerService.updateProfile(
                id, memberLevel, status, tags, preferredCategories, remark));
    }
}
