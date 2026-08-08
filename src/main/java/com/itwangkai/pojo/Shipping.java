package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class Shipping {
    private String id;
    @JsonIgnore
    private String merchantId;
    private String orderId;
    private String shippingCompany;
    private String trackingNo;
    private String shippingRemark;
    private LocalDateTime shippedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updateTime;
}
