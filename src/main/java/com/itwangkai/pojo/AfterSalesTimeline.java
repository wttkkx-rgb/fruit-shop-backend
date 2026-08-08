package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AfterSalesTimeline {
    private String id;
    @JsonIgnore
    private String merchantId;
    private String afterSalesId;
    private String status;
    private String title;
    private String remark;
    private String operatorUserId;
    private String operator;
    private LocalDateTime eventTime;
    private LocalDateTime createdAt;
}
