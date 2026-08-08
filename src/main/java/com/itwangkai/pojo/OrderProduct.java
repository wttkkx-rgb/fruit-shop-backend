package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单商品明细
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class OrderProduct {
    private String id;
    @JsonIgnore
    private String merchantId;
    private String orderId;
    private String productId;
    private String name;
    private String image;
    private String spec;
    private Integer quantity;
    private BigDecimal price;
    private BigDecimal subtotal;
    private LocalDateTime createdAt;
}
