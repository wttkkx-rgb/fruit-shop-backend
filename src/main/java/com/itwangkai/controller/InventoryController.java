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
            String keyword, String stockStatus,
            String sortField, String sortOrder) {
        return Result.success(inventoryService.inventoryList(
                keyword, stockStatus, page, pageSize, sortField, sortOrder));
    }

    @GetMapping("/low-stock")
    public Result lowStock(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer pageSize,
            String keyword, String warningStatus,
            String sortField, String sortOrder) {
        return Result.success(inventoryService.lowStockList(
                keyword, warningStatus, page, pageSize, sortField, sortOrder));
    }

    /**
     * 库存调整。
     *
     * <p>⚠️ 取字段不能用 {@code String.valueOf(body.get(key))}：键缺失时它返回的是
     * 字符串 {@code "null"}（四个字母），而不是 {@code null}。库存调整原因在库里是
     * {@code NOT NULL}，于是「前端没带 reason」会被当成「原因是 null」原样写进
     * {@code stock_record}，记录上出现一条 literal 的 {@code null}。
     * 取不到的字段这里一律返回 Java 的 {@code null}，由业务层判定「没传」。
     *
     * <p>同理 {@code Integer.valueOf(...)} 遇到 {@code "abc"} 会抛
     * {@code NumberFormatException}，兜底后前端只会看到
     * {@code For input string: "abc"} 这种英文异常原文，这里换成中文提示。
     */
    @PostMapping("/{productId}/adjustments")
    public Result adjustStock(
            @PathVariable String productId,
            @RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request) {
        return Result.success(inventoryService.adjustStock(
                productId,
                textField(body, "adjustmentType"),
                intField(body, "quantity"),
                textField(body, "reason"),
                MerchantContext.operatorName(request)));
    }

    /** 取字符串字段：缺失 / 空串 / 纯空白都算「没传」。 */
    private static String textField(Map<String, Object> body, String key) {
        Object value = body == null ? null : body.get(key);

        if (value == null) {
            return null;
        }

        String text = String.valueOf(value).trim();

        return text.isEmpty() ? null : text;
    }

    /** 取整数字段：缺失算「没传」，非数字抛可读异常。 */
    private static Integer intField(Map<String, Object> body, String key) {
        Object value = body == null ? null : body.get(key);

        if (value == null || (value instanceof String text && text.isBlank())) {
            return null;
        }

        if (value instanceof Number number) {
            return number.intValue();
        }

        try {
            return Integer.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("参数 " + key + " 格式不正确，应为整数");
        }
    }

    @GetMapping("/{productId}/records")
    public Result records(
            @PathVariable String productId,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer pageSize) {
        return Result.success(inventoryService.records(productId, page, pageSize));
    }
}
