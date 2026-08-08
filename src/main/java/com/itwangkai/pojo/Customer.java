package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 客户
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class Customer {
    private String id;
    @JsonIgnore
    private String merchantId;
    private String name;
    private String phone;
    private String avatar;
    private String city;
    private String memberLevel;
    private String status;
    private LocalDateTime registeredAt;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updateTime;

    /** 以下字段由订单数据聚合或关联表组装 */
    private Integer orderCount;
    private BigDecimal totalSpent;
    private LocalDateTime lastOrderAt;
    private List<String> tags;
    private List<String> preferredCategories;
}
