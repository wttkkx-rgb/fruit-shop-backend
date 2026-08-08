package com.itwangkai.controller;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.pojo.AfterSales;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.AfterSalesService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/merchant/after-sales")
public class AfterSalesController {

    @Autowired
    private AfterSalesService afterSalesService;

    @GetMapping
    public Result page(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer pageSize,
            String keyword, String afterSalesType, String status) {
        return Result.success(afterSalesService.page(
                keyword, afterSalesType, status, page, pageSize));
    }

    @GetMapping("/{id}")
    public Result getById(@PathVariable String id) {
        AfterSales afterSales = afterSalesService.detail(id);

        return afterSales == null
                ? Result.error("售后申请不存在")
                : Result.success(afterSales);
    }

    @PatchMapping("/{id}/status")
    public Result updateStatus(
            @PathVariable String id,
            @RequestBody Map<String, String> body,
            HttpServletRequest request) {
        String status = body == null ? null : body.get("status");
        String remark = body == null ? null : body.get("merchantRemark");

        return Result.success(afterSalesService.updateStatus(
                id, status, remark, MerchantContext.operatorName(request)));
    }
}
