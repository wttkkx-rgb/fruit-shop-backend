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
import org.springframework.util.StringUtils;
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
        // 必须用带行锁的读取：两个并发确认请求若都读到 pending，
        // 会各执行业务动作一次（改两次价、发两次货）。见 AiActionProposalMapper#lockById。
        AiActionProposal proposal = requirePending(id, true);

        Map<String, Object> args = parseArgs(proposal.getArgsJson());
        String resultJson = actionExecutor.execute(proposal.getToolName(), args, operator);

        // 带 pending 条件地落库：这是重复执行的最后一道防线，
        // 拿不到 1 行说明提案已被并发请求处理掉，本次业务动作必须作废。
        int affected = proposalMapper.updateResultIfPending(MerchantContext.merchantId(), id,
                "executed", resultJson, LocalDateTime.now());

        if (affected != 1) {
            throw new RuntimeException("该提案已被处理，本次执行已作废");
        }

        insertResultMessage(proposal, "已确认执行「" + proposal.getToolName() + "」：" + resultJson);
        return Result.success(resultJson);
    }

    @PostMapping("/merchant/ai-actions/{id}/cancel")
    public Result cancel(@PathVariable String id) {
        // 与 confirm 同源：cancel 也是状态流转，必须加锁 + 条件更新。
        // 否则「取消」与「确认」并发时，后到的更新会覆盖先到的结果。
        requirePending(id, true);

        int affected = proposalMapper.updateResultIfPending(MerchantContext.merchantId(), id,
                "cancelled", null, LocalDateTime.now());

        if (affected != 1) {
            throw new RuntimeException("该提案已被处理，取消失败");
        }

        return Result.success("已取消");
    }

    @GetMapping("/merchant/ai-actions/session/{sessionId}")
    public Result list(@PathVariable String sessionId) {
        List<AiActionProposal> proposals =
                proposalMapper.listBySession(MerchantContext.merchantId(), sessionId);
        return Result.success(proposals);
    }

    /**
     * 校验提案存在且处于 {@code pending}。
     *
     * @param lock 为 {@code true} 时以 {@code SELECT ... FOR UPDATE} 读取，
     *             把「读状态 → 判断 → 执行 → 改状态」整段串行化。
     *             写操作（confirm / cancel）必须传 {@code true}；
     *             只读场景传 {@code false}，避免无谓加锁。
     */
    private AiActionProposal requirePending(String id, boolean lock) {
        AiActionProposal proposal = lock
                ? proposalMapper.lockById(MerchantContext.merchantId(), id)
                : proposalMapper.getById(MerchantContext.merchantId(), id);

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

        // 这里也要写 ai_message（外键会对会话行加 S 锁）并 touch 会话行，
        // 与 sendMessage 是同一套竞争关系。因此必须遵守相同的加锁顺序：
        // user → ai_session，否则会与并发发言互相死锁。
        String userId = MerchantContext.userId();

        if (StringUtils.hasText(userId)) {
            aiSessionMapper.lockUserId(userId);
        }

        aiSessionMapper.lockById(proposal.getSessionId());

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
