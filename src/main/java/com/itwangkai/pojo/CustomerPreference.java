package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class CustomerPreference {
    private String id;
    @JsonIgnore
    private String merchantId;
    private String customerId;
    private String category;
    private Integer sortOrder;
    private LocalDateTime createdAt;
}
