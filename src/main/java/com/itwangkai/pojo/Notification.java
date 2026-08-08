package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class Notification {
    private String id;
    @JsonIgnore
    private String merchantId;
    private String userId;
    private String title;
    private String content;
    private String type;
    private String targetId;
    private String targetPath;
    @JsonIgnore
    private Boolean readFlag;
    private LocalDateTime readAt;
    private LocalDateTime createdAt;

    /** 对外字段 */
    private Boolean read;
    private String timeText;
}
