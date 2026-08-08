package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商品
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class Product {
    private String id;
    @JsonIgnore
    private String merchantId;
    private String sku;
    private String name;
    private String category;
    private String subtitle;
    private String image;
    private BigDecimal price;
    private BigDecimal originalPrice;
    private Integer stock;
    private String origin;
    private String shippingPlace;
    private String shelfLife;
    private String storageMethod;
    private String description;
    private String status;
    private Integer sales;
    @JsonIgnore
    private Boolean deleted;
    private LocalDateTime createdAt;
    private LocalDateTime updateTime;
}
