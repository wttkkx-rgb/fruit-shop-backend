package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AiSession {
    private String id;
    @JsonIgnore
    private String merchantId;
    private String createdByUserId;
    private String title;
    private LocalDateTime createdAt;
    private LocalDateTime updateTime;

    /** 关联消息 */
    private List<AiMessage> messages;
}
