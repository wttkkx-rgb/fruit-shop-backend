package com.itwangkai.controller;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.InventoryService;
import jakarta.servlet.http.HttpServletRequest;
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
@RequestMapping("/merchant/inventory")
public class InventoryController {

    @Autowired
    private InventoryService inventoryService;

    @GetMapping
    public Result page(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer pageSize,
            String keyword, String stockStatus) {
        return Result.success(inventoryService.inventoryList(
                keyword, stockStatus, page, pageSize));
    }

    @GetMapping("/low-stock")
    public Result lowStock(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer pageSize,
            String keyword, String warningStatus) {
        return Result.success(inventoryService.lowStockList(
                keyword, warningStatus, page, pageSize));
    }

    @PostMapping("/{productId}/adjustments")
    public Result adjustStock(
            @PathVariable String productId,
            @RequestBody Map<String, Object> body,
            HttpServletRequest request) {
        String adjustmentType = body == null ? null : String.valueOf(body.get("adjustmentType"));
        Object quantityValue = body == null ? null : body.get("quantity");
        Integer quantity = quantityValue == null
                ? null : Integer.valueOf(quantityValue.toString());
        String reason = body == null ? null : String.valueOf(body.get("reason"));

        return Result.success(inventoryService.adjustStock(
                productId, adjustmentType, quantity, reason,
                MerchantContext.operatorName(request)));
    }

    @GetMapping("/{productId}/records")
    public Result records(
            @PathVariable String productId,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer pageSize) {
        return Result.success(inventoryService.records(productId, page, pageSize));
    }
}
