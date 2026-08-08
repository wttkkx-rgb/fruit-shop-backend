package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 售后申请
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class AfterSales {
    private String id;
    @JsonIgnore
    private String merchantId;
    private String afterSalesNo;
    private String orderId;
    private String orderProductId;
    private String customerId;
    private String afterSalesType;
    private String reason;
    private BigDecimal refundAmount;
    private String status;
    private List<String> evidenceImages;
    private String merchantRemark;
    private LocalDateTime createdAt;
    private LocalDateTime updateTime;

    /** 以下字段由关联表组装 */
    private String orderNo;
    private String customerName;
    private String customerPhone;
    private OrderProduct product;
    private List<AfterSalesTimeline> processingTimeline;
}
