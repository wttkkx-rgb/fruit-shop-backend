package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AiMessage {
    private String id;
    @JsonIgnore
    private String merchantId;
    private String sessionId;
    private String role;
    private String content;
    private LocalDateTime createdAt;
}
