package com.itwangkai.controller;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AiActionProposalMapper;
import com.itwangkai.mapper.AiMessageMapper;
import com.itwangkai.mapper.AiSessionMapper;
import com.itwangkai.pojo.AiActionProposal;
import com.itwangkai.pojo.AiMessage;
import com.itwangkai.pojo.AiSession;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.AiActionExecutor;
import com.itwangkai.utils.IdUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
public class AiActionController {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final AiActionProposalMapper proposalMapper;
    private final AiActionExecutor actionExecutor;
    private final AiMessageMapper aiMessageMapper;
    private final AiSessionMapper aiSessionMapper;

    public AiActionController(AiActionProposalMapper proposalMapper, AiActionExecutor actionExecutor,
                              AiMessageMapper aiMessageMapper, AiSessionMapper aiSessionMapper) {
        this.proposalMapper = proposalMapper;
        this.actionExecutor = actionExecutor;
        this.aiMessageMapper = aiMessageMapper;
        this.aiSessionMapper = aiSessionMapper;
    }

    @PostMapping("/merchant/ai-actions/{id}/confirm")
    public Result confirm(@PathVariable String id, HttpServletRequest request) {
        return confirm(id, MerchantContext.operatorName(request));
    }

    /** 供测试直接调用。 */
    @Transactional
    Result confirm(String id, String operator) {
        AiActionProposal proposal = requirePending(id);
        Map<String, Object> args = parseArgs(proposal.getArgsJson());
        String resultJson = actionExecutor.execute(proposal.getToolName(), args, operator);
        proposalMapper.updateResult(MerchantContext.merchantId(), id, "executed",
                resultJson, LocalDateTime.now());
        insertResultMessage(proposal, "已确认执行「" + proposal.getToolName() + "」：" + resultJson);
        return Result.success(resultJson);
    }

    @PostMapping("/merchant/ai-actions/{id}/cancel")
    public Result cancel(@PathVariable String id) {
        AiActionProposal proposal = requirePending(id);
        proposalMapper.updateResult(MerchantContext.merchantId(), id, "cancelled", null, LocalDateTime.now());
        return Result.success("已取消");
    }

    @GetMapping("/merchant/ai-actions/session/{sessionId}")
    public Result list(@PathVariable String sessionId) {
        List<AiActionProposal> proposals =
                proposalMapper.listBySession(MerchantContext.merchantId(), sessionId);
        return Result.success(proposals);
    }

    private AiActionProposal requirePending(String id) {
        AiActionProposal proposal = proposalMapper.getById(MerchantContext.merchantId(), id);
        if (proposal == null) {
            throw new RuntimeException("提案不存在");
        }
        if (!"pending".equals(proposal.getStatus())) {
            throw new RuntimeException("提案已处理，无法重复操作");
        }
        return proposal;
    }

    /**
     * 把提案里存下来的 {@code args_json} 还原为参数 Map，交给执行器。
     *
     * <p>原先借用 {@code AiTools.parseArgs}，那个类已随 LangChain4j 迁移删除——
     * 参数序列化/反序列化本就是本控制器的职责，就地实现不必再依赖 AI 侧的常量类。
     */
    static Map<String, Object> parseArgs(String json) {
        try {
            return OBJECT_MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            throw new IllegalArgumentException("提案参数解析失败: " + json, e);
        }
    }

    private void insertResultMessage(AiActionProposal proposal, String content) {
        AiSession session = aiSessionMapper.getById(
                MerchantContext.merchantId(), proposal.getSessionId());
        if (session == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        AiMessage message = new AiMessage();
        message.setId(IdUtils.next("MSG"));
        message.setMerchantId(MerchantContext.merchantId());
        message.setSessionId(proposal.getSessionId());
        message.setRole("assistant");
        message.setContent(content);
        message.setActionProposalId(proposal.getId());
        message.setCreatedAt(now);
        aiMessageMapper.insert(message);
        aiSessionMapper.touch(proposal.getSessionId(), now);
    }
}
