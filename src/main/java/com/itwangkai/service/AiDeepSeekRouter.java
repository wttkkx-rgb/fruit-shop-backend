package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.exception.DeepSeekException;
import com.itwangkai.mapper.AiActionProposalMapper;
import com.itwangkai.mapper.AiMessageMapper;
import com.itwangkai.pojo.AiActionProposal;
import com.itwangkai.pojo.AiMessage;
import com.itwangkai.utils.IdUtils;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** DeepSeek 对话路由：组装历史与工具，处理 tool_calls，写操作生成待确认提案。 */
public class AiDeepSeekRouter {

    public record ReplyOutcome(String text, String actionProposalId) {
    }

    private static final int MAX_ROUNDS = 3;
    private static final int HISTORY_LIMIT = 20;

    private final DeepSeekClient deepSeekClient;
    private final AiQueryService aiQueryService;
    private final AiActionProposalMapper aiActionProposalMapper;
    private final AiMessageMapper aiMessageMapper;
    private final String apiKey;
    private final String model;
    private final Function<String, String> offlineReply;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AiDeepSeekRouter(DeepSeekClient deepSeekClient, AiQueryService aiQueryService,
                            AiActionProposalMapper aiActionProposalMapper, AiMessageMapper aiMessageMapper,
                            String apiKey, String model, Function<String, String> offlineReply) {
        this.deepSeekClient = deepSeekClient;
        this.aiQueryService = aiQueryService;
        this.aiActionProposalMapper = aiActionProposalMapper;
        this.aiMessageMapper = aiMessageMapper;
        this.apiKey = apiKey;
        this.model = model;
        this.offlineReply = offlineReply;
    }

    public ReplyOutcome reply(String content, String sessionId) {
        if (apiKey == null || apiKey.isBlank()) {
            return new ReplyOutcome(offlineReply.apply(content), null);
        }
        try {
            return replyWithDeepSeek(content, sessionId);
        } catch (DeepSeekException e) {
            return new ReplyOutcome(offlineReply.apply(content)
                    + "\n\n（大模型服务暂不可用，已使用本地分析）", null);
        } catch (Exception e) {
            return new ReplyOutcome(offlineReply.apply(content)
                    + "\n\n（大模型服务暂不可用，已使用本地分析）", null);
        }
    }

    private ReplyOutcome replyWithDeepSeek(String content, String sessionId) {
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", AiTools.SYSTEM_PROMPT));
        List<AiMessage> history = aiMessageMapper.listBySessionId(
                MerchantContext.merchantId(), sessionId);
        int start = Math.max(0, history.size() - HISTORY_LIMIT);
        for (int i = start; i < history.size(); i++) {
            AiMessage message = history.get(i);
            messages.add(Map.of("role", message.getRole(), "content", message.getContent()));
        }
        messages.add(Map.of("role", "user", "content", content));

        String proposalId = null;
        DeepSeekClient.ResponseMessage finalMessage = null;
        for (int round = 0; round < MAX_ROUNDS; round++) {
            DeepSeekClient.ChatResponse response = deepSeekClient.chat(
                    messages, AiTools.toolSchemas(), model, 4096);
            DeepSeekClient.ResponseMessage message = response.firstMessage();
            if (message == null) {
                break;
            }
            finalMessage = message;
            List<DeepSeekClient.ToolCall> calls = message.toolCalls();
            if (calls == null || calls.isEmpty()) {
                break;
            }
            for (DeepSeekClient.ToolCall call : calls) {
                String toolName = call.functionName();
                Map<String, Object> args = AiTools.parseArgs(call.arguments());
                appendToolCall(messages, message, call);
                if (AiTools.READ_TOOLS.contains(toolName)) {
                    String result = aiQueryService.query(toolName, args);
                    messages.add(Map.of("role", "tool", "tool_call_id", call.id(), "content", result));
                } else if (AiTools.WRITE_TOOLS.contains(toolName)) {
                    proposalId = createProposal(sessionId, toolName, args);
                    messages.add(Map.of("role", "tool", "tool_call_id", call.id(),
                            "content", "提案已生成（ID=" + proposalId + "），等待用户确认后执行。"));
                    break;
                } else {
                    messages.add(Map.of("role", "tool", "tool_call_id", call.id(),
                            "content", "未知工具: " + toolName));
                }
            }
            if (proposalId != null) {
                break;
            }
        }
        String text = (finalMessage == null || finalMessage.content() == null
                || finalMessage.content().isBlank())
                ? (proposalId == null ? offlineReply.apply(content) : "我已生成待确认操作，请确认后执行。")
                : finalMessage.content();
        return new ReplyOutcome(text, proposalId);
    }

    private void appendToolCall(List<Map<String, Object>> messages,
                                DeepSeekClient.ResponseMessage message,
                                DeepSeekClient.ToolCall call) {
        Map<String, Object> assistant = new LinkedHashMap<>();
        assistant.put("role", "assistant");
        assistant.put("content", message.content() == null ? "" : message.content());
        assistant.put("tool_calls", List.of(Map.of(
                "id", call.id(),
                "type", "function",
                "function", Map.of("name", call.functionName(), "arguments", call.arguments()))));
        messages.add(assistant);
    }

    private String createProposal(String sessionId, String toolName, Map<String, Object> args) {
        LocalDateTime now = LocalDateTime.now();
        AiActionProposal proposal = new AiActionProposal();
        proposal.setId(IdUtils.next("ACTION"));
        proposal.setMerchantId(MerchantContext.merchantId());
        proposal.setSessionId(sessionId);
        proposal.setToolName(toolName);
        proposal.setArgsJson(toJson(args));
        proposal.setStatus("pending");
        proposal.setCreatedAt(now);
        aiActionProposalMapper.insert(proposal);
        return proposal.getId();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("参数序列化失败", e);
        }
    }
}
