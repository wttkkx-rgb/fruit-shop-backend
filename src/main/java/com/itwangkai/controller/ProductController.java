package com.itwangkai.controller;

import com.itwangkai.pojo.Product;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.ProductService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/merchant/products")
public class ProductController {

    @Autowired
    private ProductService productService;

    @GetMapping
    public Result page(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer pageSize,
            String keyword, String status, String stockStatus,
            String sortField, String sortOrder) {
        return Result.success(productService.page(
                keyword, status, stockStatus, page, pageSize, sortField, sortOrder));
    }

    @GetMapping("/{id}")
    public Result getById(@PathVariable String id) {
        Product product = productService.getById(id);

        return product == null
                ? Result.error("商品不存在")
                : Result.success(product);
    }

    @PostMapping
    public Result create(@RequestBody Product product) {
        return Result.success(productService.create(product));
    }

    @PutMapping("/{id}")
    public Result update(@PathVariable String id,
                         @RequestBody Product product) {
        return Result.success(productService.update(id, product));
    }

    @PatchMapping("/{id}/status")
    public Result updateStatus(@PathVariable String id,
                               @RequestBody Map<String, String> body) {
        String status = body == null ? null : body.get("status");

        return Result.success(productService.updateStatus(id, status));
    }

    @DeleteMapping("/{id}")
    public Result delete(@PathVariable String id) {
        productService.delete(id);

        return Result.success();
    }
}
