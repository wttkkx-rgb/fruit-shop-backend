package com.itwangkai.controller;

import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.OrderService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/merchant/orders")
public class OrderController {

    @Autowired
    private OrderService orderService;

    @GetMapping
    public Result page(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer pageSize,
            String keyword, String orderStatus, String paymentStatus,
            String sortField, String sortOrder) {
        return Result.success(orderService.page(
                keyword, orderStatus, paymentStatus, page, pageSize, sortField, sortOrder));
    }

    @GetMapping("/{id}")
    public Result getById(@PathVariable String id) {
        Order order = orderService.detail(id);

        return order == null
                ? Result.error("订单不存在")
                : Result.success(order);
    }
}
