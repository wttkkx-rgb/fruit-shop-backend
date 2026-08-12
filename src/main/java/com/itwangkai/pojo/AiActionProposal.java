package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** AI 写操作提案（pending/executed/cancelled）。 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class AiActionProposal {
    private String id;
    @JsonIgnore
    private String merchantId;
    private String sessionId;
    private String toolName;
    private String argsJson;
    private String status;
    private String result;
    private String operator;
    private LocalDateTime createdAt;
    private LocalDateTime executedAt;
}
