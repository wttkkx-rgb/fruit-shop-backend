package com.itwangkai.controller;

import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.ShippingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/merchant/shipping")
public class ShippingController {

    @Autowired
    private ShippingService shippingService;

    @GetMapping
    public Result page(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer pageSize,
            String keyword, String shippingStatus) {
        return Result.success(shippingService.page(
                keyword, shippingStatus, page, pageSize));
    }

    @GetMapping("/{id}")
    public Result getById(@PathVariable String id) {
        Order order = shippingService.detail(id);

        return order == null
                ? Result.error("订单不存在")
                : Result.success(order);
    }

    @PostMapping("/{id}")
    public Result ship(@PathVariable String id,
                       @RequestBody Map<String, String> body) {
        String company = body == null ? null : body.get("shippingCompany");
        String trackingNo = body == null ? null : body.get("trackingNo");
        String remark = body == null ? null : body.get("shippingRemark");

        return Result.success(shippingService.ship(
                id, company, trackingNo, remark));
    }
}
