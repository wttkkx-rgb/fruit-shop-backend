package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class LogisticsTimeline {
    private String id;
    @JsonIgnore
    private String merchantId;
    private String shippingId;
    private String title;
    private String description;
    private LocalDateTime eventTime;
    private LocalDateTime createdAt;
}
