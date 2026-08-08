package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 库存变动记录
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class StockRecord {
    private String id;
    @JsonIgnore
    private String merchantId;
    private String productId;
    private String productName;
    private String adjustmentType;
    private String adjustmentLabel;
    private Integer quantity;
    private Integer beforeStock;
    private Integer afterStock;
    private String reason;
    private String operatorUserId;
    private String operator;
    private LocalDateTime createdAt;
}
