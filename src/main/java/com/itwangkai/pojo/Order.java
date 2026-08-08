package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class Order {
    private String id;
    @JsonIgnore
    private String merchantId;
    private String orderNo;
    private String customerId;
    private String customerName;
    private String customerPhone;
    private String receiverAddress;
    private BigDecimal goodsAmount;
    private BigDecimal shippingFee;
    private BigDecimal discountAmount;
    private BigDecimal totalAmount;
    private String orderStatus;
    private String paymentStatus;
    private LocalDateTime paidAt;
    private LocalDateTime createdAt;
    private LocalDateTime updateTime;

    /** 以下字段由关联表组装 */
    private List<OrderProduct> products;
    private String shippingCompany;
    private String trackingNo;
    private String shippingRemark;
    private LocalDateTime shippedAt;
    private List<LogisticsTimeline> logisticsTimeline;
}
