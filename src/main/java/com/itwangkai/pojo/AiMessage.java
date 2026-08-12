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
    private String actionProposalId;
    /** 透传字段，不落库：assistant 消息关联提案时由服务填充状态。 */
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private String actionProposalStatus;
    private LocalDateTime createdAt;
}
