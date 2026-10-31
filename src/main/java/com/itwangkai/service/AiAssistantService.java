package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AiActionProposalMapper;
import com.itwangkai.mapper.AiMessageMapper;
import com.itwangkai.mapper.AiPromptMapper;
import com.itwangkai.mapper.AiSessionMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.pojo.AiActionProposal;
import com.itwangkai.pojo.AiMessage;
import com.itwangkai.pojo.AiPrompt;
import com.itwangkai.pojo.AiSession;
import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.Product;
import com.itwangkai.utils.IdUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * <p>AI 经营助手业务服务。
 *
 * <p>迁移到 LangChain4j 后，本类的职责收敛为<b>会话与消息的持久化</b>：
 * <ul>
 *   <li>会话生命周期：新建 / 列表 / 切换激活 / 删除 / 清空；</li>
 *   <li>消息落库：用户消息先入库，再调用模型，最后把助手回复入库；</li>
 *   <li>提案状态回填：把助手消息关联的提案状态补进返回值，供前端渲染按钮；</li>
 *   <li>降级兜底：模型不可用时退回本地规则分析（{@code AiTopic}）。</li>
 * </ul>
 *
 * <p>原先手写的「组装消息 → 解析 tool_calls → 回填结果 → 再问一轮」编排循环
 * （{@code AiDeepSeekRouter}，152 行）已由 {@link AiLlmAssistant} 声明式接口 +
 * LangChain4j 运行时接管；工具调用、多轮循环、参数解析均由框架负责。
 *
 * <p><b>唯一需要注意的交接点</b>：写工具生成的提案 ID 藏在工具返回文本里
 * （见 {@link AiLlmTools#PROPOSAL_ID_PREFIX}），框架不会把它单独暴露出来。
 * 因此这里在模型返回后从文本中提取一次，写入 {@code actionProposalId}。
 */
@Service
public class AiAssistantService {

    private static final Logger log = LoggerFactory.getLogger(AiAssistantService.class);

    private static final String WELCOME_MESSAGE =
            "您好，我是 AI 经营助手。您可以询问销售、订单、库存、客户或售后情况。";

    /** 模型不可用时追加到本地分析结果后的提示语。 */
    private static final String FALLBACK_NOTICE = "\n\n（大模型服务暂不可用，已使用本地分析）";

    @Autowired
    private AiPromptMapper aiPromptMapper;

    @Autowired
    private AiSessionMapper aiSessionMapper;

    @Autowired
    private AiAnalyticsService aiAnalyticsService;

    @Autowired
    private AiLlmAssistant aiLlmAssistant;

    @Autowired
    private AiActionProposalMapper aiActionProposalMapper;

    /**
     * 模型配置服务：判断「是否配置了 API Key」改为运行时动态读取——
     * 管理员在系统设置页保存配置后立即生效，本类不再持有启动期的静态快照。
     *
     * <p>未配置时直接走本地分析，连模型都不调——否则每次对话都要等一轮网络超时
     * 才降级，商家体验很差。
     */
    @Autowired
    private AiModelConfigService aiModelConfigService;

    /**
     * 自身代理。用于在类内部调用带 {@code @Transactional} 的方法时，仍能走 Spring AOP。
     * 用 {@code @Lazy} 避免构造期循环依赖。
     */
    @Autowired
    @Lazy
    private AiAssistantService selfProxy;

    @Autowired
    private AiMessageMapper aiMessageMapper;

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private ProductMapper productMapper;

    /**
     * 流式编排线程池（虚拟线程），见 {@code AiConfig#aiStreamExecutor}。
     * 声明为 {@link Executor} 而非具体类型：依赖越小越好替换，单测里可以直接
     * 塞一个「提交即同步执行」的实现。
     */
    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("aiStreamExecutor")
    private java.util.concurrent.Executor aiStreamExecutor;

    /**
     * AI 页顶部概览：订单三个数字一次聚合查询、低库存走既有商品聚合，
     * 不再把整表实体读进内存过滤（与 Dashboard 的全量加载是两回事，
     * 那边的重构另算）。
     */
    public Map<String, Object> overview() {
        LocalDate statsDate = LocalDate.now();

        Map<String, Object> orderStats =
                orderMapper.overviewStatistics(MerchantContext.merchantId(), statsDate);
        Map<String, Object> productStats =
                productMapper.inventoryStatistics(MerchantContext.merchantId());

        Map<String, Object> result = new HashMap<>();
        result.put("todaySales", orderStats == null
                ? BigDecimal.ZERO : numberToBigDecimal(orderStats.get("todaySales")));
        result.put("todayOrderCount", longValueOf(orderStats, "todayOrderCount"));
        result.put("pendingShipmentCount", longValueOf(orderStats, "pendingShipmentCount"));
        result.put("lowStockCount", longValueOf(productStats, "lowStockCount"));

        return result;
    }

    private static BigDecimal numberToBigDecimal(Object value) {
        return value instanceof Number number
                ? new BigDecimal(number.toString()) : BigDecimal.ZERO;
    }

    private static long longValueOf(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);

        return value instanceof Number number ? number.longValue() : 0L;
    }

    public List<AiPrompt> prompts() {
        return aiPromptMapper.listEnabled(MerchantContext.merchantId());
    }

    public List<AiMessage> activeMessages() {
        AiSession session = getOrCreateActiveSession();

        return enrichProposals(aiMessageMapper.listBySessionId(
                MerchantContext.merchantId(), session.getId()));
    }

    private List<AiMessage> enrichProposals(List<AiMessage> messages) {
        for (AiMessage message : messages) {
            if (message.getActionProposalId() != null) {
                AiActionProposal proposal = aiActionProposalMapper.getById(
                        MerchantContext.merchantId(), message.getActionProposalId());
                if (proposal != null) {
                    message.setActionProposalStatus(proposal.getStatus());
                }
            }
        }
        return messages;
    }

    /**
     * 新建会话并置为当前激活会话。
     *
     * <p><b>为什么第一件事是锁 user 行</b>（与 {@link #lockUserThenSession} 同一约定）：
     * <ol>
     *   <li>{@code insert ai_session} 时，{@code created_by_user_id} 的外键
     *       {@code fk_ai_session_user} 会让 InnoDB 对 <b>user 行加 S 锁</b>；</li>
     *   <li>末尾 {@code setActive} 执行 {@code update user ...}，
     *       要把它<b>升级为 X 锁</b>。</li>
     * </ol>
     * 两个并发建会话的请求就会双双「持 S 等 X」互相死锁 —— 与
     * {@code sendMessage} 曾经踩的坑完全同型，只是这次换成了 user 表。
     *
     * <p>先 {@code SELECT ... FOR UPDATE} 拿 X 锁，把升级消灭在起点。
     * 注意本方法会被 {@code self()} 从已持锁的事务里调用（如
     * {@link #getOrCreateActiveSession}），此时是同事务重入加锁，不会自锁。
     */
    @Transactional
    public AiSession createSession(String title) {
        LocalDateTime now = LocalDateTime.now();
        String sessionId = IdUtils.next("SESSION");
        String merchantId = MerchantContext.merchantId();
        String userId = MerchantContext.userId();

        // 顺序约定：先锁 user 行，再碰 ai_session（全项目统一，不可颠倒）。
        if (StringUtils.hasText(userId)) {
            aiSessionMapper.lockUserId(userId);
        }

        AiSession session = new AiSession();
        session.setId(sessionId);
        session.setMerchantId(merchantId);
        session.setCreatedByUserId(userId);
        session.setTitle(title == null || title.isBlank() ? "新会话" : title);
        session.setCreatedAt(now);
        session.setUpdateTime(now);

        aiSessionMapper.insert(session);

        insertWelcomeMessage(sessionId, now);

        // 新建的会话即成为当前激活会话
        if (StringUtils.hasText(userId)) {
            aiSessionMapper.setActive(merchantId, userId, sessionId);
        }

        return detail(sessionId);
    }

    public List<AiSession> sessionList() {
        List<AiSession> sessions = aiSessionMapper.list(MerchantContext.merchantId());

        sessions.forEach(session -> session.setMessages(enrichProposals(
                aiMessageMapper.listBySessionId(
                        MerchantContext.merchantId(), session.getId()))));

        return sessions;
    }

    public AiSession detail(String id) {
        AiSession session = aiSessionMapper.getById(MerchantContext.merchantId(), id);

        if (session == null) {
            return null;
        }

        session.setMessages(enrichProposals(aiMessageMapper.listBySessionId(
                MerchantContext.merchantId(), session.getId())));

        return session;
    }

    @Transactional
    public AiSession activate(String id) {
        AiSession session = aiSessionMapper.getById(MerchantContext.merchantId(), id);

        if (session == null) {
            throw new RuntimeException("会话不存在");
        }

        // 先拿 X 锁：本方法末尾要 touch 该行，且 setActive 会更新 user 行。
        // 用统一的 lockUserThenSession 保证顺序恒为 user → ai_session，
        // 与 sendMessage 交错时不会互相等待。
        lockUserThenSession(id);

        // 切换激活会话：写入 user.active_ai_session_id，而不是只更新 update_time。
        // 原实现只 touch 时间戳，靠「最新时间」间接表示激活，一旦会话因发消息
        // 被 touch，激活目标就会被悄悄改变。
        String userId = MerchantContext.userId();

        if (StringUtils.hasText(userId)) {
            aiSessionMapper.setActive(MerchantContext.merchantId(), userId, id);
        }

        aiSessionMapper.touch(id, LocalDateTime.now());

        return detail(id);
    }

    /**
     * <p><b>为什么不做整体 {@code @Transactional}</b>（这是并发性能的关键）：
     * 一次模型调用要 4–6 秒（多轮工具调用时更久）。若把它包在事务里，
     * 事务会独占 {@code user} 行的 X 锁整整这几秒，同一用户的并发请求只能串行排队
     * ——实测 4 个并发请求最慢要 34.6 秒。
     *
     * <p>因此拆成「短事务写 + 无事务调模型 + 短事务写」三段：锁只在毫秒级持有，
     * 模型调用期间不占用任何数据库资源。两条写路径各自仍是原子的，
     * 且都以同样的 user → ai_session 顺序加锁。
     *
     * <p>代价：若模型调用期间会话被删除，第二段写入会失败并抛出异常，
     * 用户消息已经落库——这属于罕见竞态，且失败后前端会提示重试，
     * 远优于让所有并发请求排 30 秒队。
     */
    public List<AiMessage> sendMessage(String content) {
        String normalizedContent = content == null ? "" : content.trim();

        if (normalizedContent.isEmpty()) {
            throw new RuntimeException("消息内容不能为空");
        }

        // 第一段：短事务——锁定会话、写入用户消息。
        String sessionId = self().beginUserTurn(normalizedContent);

        // 中间段：不持有任何数据库锁，调用模型（可能耗时数秒）。
        AiReplyOutcome outcome = generateReply(normalizedContent, sessionId);

        // 第二段：短事务——写入助手回复并刷新会话时间。
        self().finishAssistantTurn(sessionId, outcome);

        return enrichProposals(aiMessageMapper.listBySessionId(
                MerchantContext.merchantId(), sessionId));
    }

    /**
     * <p>流式版发送消息：与 {@link #sendMessage} 同样的三段式结构，只是中间段
     * 从「整块等回复」变成「SSE 边生成边推」。三段复用同一对方法
     * {@link #beginUserTurn} / {@link #finishAssistantTurn}，落库行为与
     * 锁顺序（user → ai_session）完全一致。
     *
     * <p><b>线程与上下文</b>：
     * <ul>
     *   <li>第一段跑在请求线程上（毫秒级短事务），此时 ThreadLocal 还在；
     *       参数校验失败也从这里抛出，由 {@code GlobalExceptionHandler} 走普通
     *       JSON 错误返回——前端据此提示，不会开一条空流。</li>
     *   <li>编排任务提交到虚拟线程池。回调（增量/完成/失败）在 LangChain4j 的
     *       HTTP 客户端线程上触发，各回调自行从
     *       {@link AiStreamContextRegistry} 重建 ThreadLocal，用完即清。</li>
     *   <li>写工具产生的提案 ID 无法用 ThreadLocal 跨线程回传，由
     *       {@code ContextAwareToolExecutor} 捕获进登记上下文的原子引用，
     *       完成回调从那里读取。</li>
     * </ul>
     *
     * <p><b>降级语义与同步版一致</b>：未配 Key 直接本地分析；模型报错或空回复
     * 走本地分析 + FALLBACK_NOTICE——都以 complete 收尾并把结果落库，
     * 前端不需要为「模型挂了」做特殊分支。
     *
     * @param content 用户输入
     * @param sink    事件出口，见 {@link AiStreamSink}
     */
    public void sendMessageStreaming(String content, AiStreamSink sink) {
        String normalizedContent = content == null ? "" : content.trim();

        if (normalizedContent.isEmpty()) {
            throw new RuntimeException("消息内容不能为空");
        }

        // 第一段：请求线程上的短事务，写用户消息、定会话。
        String sessionId = self().beginUserTurn(normalizedContent);

        AiStreamContextRegistry.StreamContext context = new AiStreamContextRegistry.StreamContext(
                MerchantContext.merchantId(),
                MerchantContext.operatorName(),
                MerchantContext.userId(),
                sessionId,
                new AtomicReference<>());

        AiStreamContextRegistry.register(context);

        aiStreamExecutor.execute(() -> runStream(context, sessionId, normalizedContent, sink));
    }

    /** 流式编排：跑在虚拟线程上，只负责发起订阅；真正的收尾都在回调里。 */
    private void runStream(AiStreamContextRegistry.StreamContext context,
                           String sessionId, String content, AiStreamSink sink) {
        try {
            if (!aiModelConfigService.isConfigured()) {
                log.info("未配置 LLM API Key，流式路径直接本地分析。sessionId={}", sessionId);
                completeWithLocalAnalysis(context, sessionId, content, sink);
                return;
            }

            ProposalMarkerFilter filter = new ProposalMarkerFilter();

            aiLlmAssistant.chatStream(sessionId, content)
                    .onPartialResponse(delta -> sinkOnDelta(sink, filter, delta))
                    .onCompleteResponse(response -> completeStream(
                            context, sessionId, content,
                            response.aiMessage() == null ? null : response.aiMessage().text(),
                            filter, sink))
                    .onError(error -> {
                        log.warn("流式模型调用失败，降级本地分析。sessionId={} cause={}",
                                sessionId, error.toString());
                        completeWithLocalAnalysis(context, sessionId, content, sink);
                    })
                    .start();
        } catch (Exception e) {
            // chatStream 装配/发起阶段就抛异常：连增量都没有，直接走兜底
            log.warn("流式调用发起失败，降级本地分析。sessionId={} cause={}",
                    sessionId, e.toString());
            completeWithLocalAnalysis(context, sessionId, content, sink);
        } finally {
            // 编排线程到此结束；回调线程各自从登记表重建上下文
            MerchantContext.clear();
        }
    }

    private void sinkOnDelta(AiStreamSink sink, ProposalMarkerFilter filter, String delta) {
        try {
            String visible = filter.feed(delta);

            if (!visible.isEmpty()) {
                sink.onDelta(visible);
            }
        } catch (Exception e) {
            // 前端断开等发送失败不应打断模型流程——回复照常生成、照常落库
            log.debug("推送增量失败（客户端可能已断开）。cause={}", e.toString());
        }
    }

    /**
     * 模型正常完成：冲洗过滤器残余 → 定稿文本 → 落库 → 下发完整消息列表。
     * 跑在模型回调线程上，必须先重建 ThreadLocal 再做任何数据库操作。
     */
    private void completeStream(AiStreamContextRegistry.StreamContext context,
                                String sessionId, String content, String rawText,
                                ProposalMarkerFilter filter, AiStreamSink sink) {
        try {
            restoreContext(context);

            try {
                String visibleTail = filter.flush();

                if (!visibleTail.isEmpty()) {
                    sink.onDelta(visibleTail);
                }
            } catch (Exception e) {
                log.debug("推送收尾增量失败（客户端可能已断开）。cause={}", e.toString());
            }

            AiReplyOutcome outcome;

            if (!StringUtils.hasText(rawText)) {
                log.warn("大模型流式返回内容为空，降级本地分析。sessionId={}", sessionId);
                outcome = new AiReplyOutcome(localReply(content) + FALLBACK_NOTICE, null);
            } else {
                // 优先取上下文里的提案 ID（工具线程捕获，确定性可靠）；
                // 文本兜底解析与同步路径同源
                String proposalId = context.proposalId().get();

                if (proposalId == null) {
                    proposalId = extractProposalId(rawText);
                }

                outcome = new AiReplyOutcome(stripProposalMarker(rawText), proposalId);
            }

            finishAndEmit(context, sessionId, outcome, sink);
        } catch (Exception e) {
            // 落库失败等极端情况：登记表必须清掉，否则会话上下文泄漏
            log.error("流式回复收尾失败。sessionId={}", sessionId, e);
            unregisterQuietly(context);
            MerchantContext.clear();

            try {
                sink.onError("回复生成失败，请稍后重试");
            } catch (Exception ignored) {
                // 出口也断了，无能为力
            }
        }
    }

    /** 模型失败或未配 Key：与同步路径同语义，本地分析兜底并照常落库。 */
    private void completeWithLocalAnalysis(AiStreamContextRegistry.StreamContext context,
                                           String sessionId, String content, AiStreamSink sink) {
        try {
            restoreContext(context);

            AiReplyOutcome outcome =
                    new AiReplyOutcome(localReply(content) + FALLBACK_NOTICE, null);

            finishAndEmit(context, sessionId, outcome, sink);
        } catch (Exception e) {
            log.error("流式本地兜底失败。sessionId={}", sessionId, e);
            unregisterQuietly(context);
            MerchantContext.clear();

            try {
                sink.onError("回复生成失败，请稍后重试");
            } catch (Exception ignored) {
                // 出口也断了，无能为力
            }
        }
    }

    /**
     * 第二段短事务 + 下发完整消息列表。落库失败时向上抛，
     * 由调用方统一走「注销登记 + 清上下文 + onError」的兜底。
     */
    private void finishAndEmit(AiStreamContextRegistry.StreamContext context,
                               String sessionId, AiReplyOutcome outcome, AiStreamSink sink) {
        self().finishAssistantTurn(sessionId, outcome);

        List<AiMessage> messages = enrichProposals(aiMessageMapper.listBySessionId(
                context.merchantId(), sessionId));

        AiStreamContextRegistry.unregister(sessionId);
        MerchantContext.clear();

        sink.onComplete(messages);
    }

    private void restoreContext(AiStreamContextRegistry.StreamContext context) {
        MerchantContext.set(context.merchantId(), context.operatorName(), context.userId());
        MerchantContext.setAiSessionId(context.sessionId());
    }

    private void unregisterQuietly(AiStreamContextRegistry.StreamContext context) {
        AiStreamContextRegistry.unregister(context.sessionId());
    }

    /**
     * 第一段写路径：取/建激活会话，写入用户消息，必要时更新标题。
     *
     * <p>必须经 {@code self()} 调用才能让 {@code @Transactional} 生效。
     *
     * @return 本次消息所属的会话 ID
     */
    @Transactional
    String beginUserTurn(String normalizedContent) {
        // 关键：在写任何子表之前，按「user → ai_session」顺序取 X 锁。
        // 这里交给 getOrCreateActiveSession(true) 一并完成 —— 因为激活会话 ID
        // 本身存在 user 行里，必须在持 user 锁的状态下读取，否则会锁错对象。
        AiSession session = getOrCreateActiveSession(true);
        LocalDateTime now = LocalDateTime.now();

        boolean firstUserMessage = aiMessageMapper
                .listBySessionId(MerchantContext.merchantId(), session.getId())
                .stream()
                .noneMatch(message -> "user".equals(message.getRole()));

        AiMessage userMessage = new AiMessage();
        userMessage.setId(IdUtils.next("MSG"));
        userMessage.setMerchantId(MerchantContext.merchantId());
        userMessage.setSessionId(session.getId());
        userMessage.setRole("user");
        userMessage.setContent(normalizedContent);
        userMessage.setCreatedAt(now);

        aiMessageMapper.insert(userMessage);

        if (firstUserMessage) {
            String title = normalizedContent.length() > 18
                    ? normalizedContent.substring(0, 18)
                    : normalizedContent;

            aiSessionMapper.updateTitle(session.getId(), title, now);
        }

        return session.getId();
    }

    /**
     * 第二段写路径：写入助手回复并刷新会话时间。
     *
     * <p>与 {@link #beginUserTurn} 使用同一套 user → ai_session 加锁顺序，
     * 因此两条路径并发交错时不会死锁。
     */
    @Transactional
    void finishAssistantTurn(String sessionId, AiReplyOutcome outcome) {
        lockUserThenSession(sessionId);

        LocalDateTime createdAt = LocalDateTime.now();

        AiMessage assistantMessage = new AiMessage();
        assistantMessage.setId(IdUtils.next("MSG"));
        assistantMessage.setMerchantId(MerchantContext.merchantId());
        assistantMessage.setSessionId(sessionId);
        assistantMessage.setRole("assistant");
        assistantMessage.setContent(outcome.text());
        assistantMessage.setActionProposalId(outcome.actionProposalId());
        assistantMessage.setCreatedAt(createdAt);

        aiMessageMapper.insert(assistantMessage);

        aiSessionMapper.touch(sessionId, createdAt);
    }

    @Transactional
    public List<AiMessage> clear() {
        // 同 sendMessage：必须带着锁拿到会话，且锁顺序为 user → ai_session。
        AiSession session = getOrCreateActiveSession(true);
        LocalDateTime now = LocalDateTime.now();

        aiMessageMapper.deleteBySessionId(MerchantContext.merchantId(), session.getId());
        aiActionProposalMapper.deleteBySession(MerchantContext.merchantId(), session.getId());
        aiSessionMapper.updateTitle(session.getId(), "新会话", now);

        insertWelcomeMessage(session.getId(), now);

        return aiMessageMapper.listBySessionId(
                MerchantContext.merchantId(), session.getId());
    }

    @Transactional
    public List<AiSession> deleteSession(String id) {
        // 先占住 user 行与会话行（顺序 user → ai_session）：后面要删它的子记录
        // （消息/提案）再删它本身，统一在这套 X 锁保护下进行，避免与并发写消息互相等待。
        AiSession existing = aiSessionMapper.getById(MerchantContext.merchantId(), id);

        if (existing != null) {
            lockUserThenSession(id);
        }

        aiMessageMapper.deleteBySessionId(MerchantContext.merchantId(), id);
        aiActionProposalMapper.deleteBySession(MerchantContext.merchantId(), id);
        aiSessionMapper.deleteById(MerchantContext.merchantId(), id);

        List<AiSession> remaining = sessionList();

        if (remaining.isEmpty()) {
            // 注意：这里必须用 self() 而不是直接写 createSession(...)。
            // 同类内部直接调用不走 Spring 代理，内部方法的 @Transactional 会失效，
            // 会话与欢迎语将不在同一事务内，失败时留下没有欢迎语的空会话。
            self().createSession("新会话");

            return sessionList();
        }

        return remaining;
    }

    /**
     * 取得自身的 Spring 代理，用于需要跨代理调用以让 {@code @Transactional} 生效的场景。
     *
     * <p>用 {@code @Lazy} 注入自身是为了避免构造期循环依赖；只有在真正调用时才解析代理。
     */
    private AiAssistantService self() {
        return selfProxy;
    }

    /**
     * 取当前激活会话；没有会话时通过代理新建一个，保证新建流程的事务语义。
     *
     * <p>激活目标以 {@code user.active_ai_session_id} 为准（见 01_schema.sql），
     * 为空时回退到该商家最新创建的会话；两者都没有则新建。
     *
     * <p>注意这里不能直接写 {@code createSession("新会话")}：同类内部调用不走
     * Spring 代理，内部的 {@code @Transactional} 会静默失效，会话与欢迎语将
     * 不在同一事务内，失败时会留下没有欢迎语的空会话。
     */
    private AiSession getOrCreateActiveSession() {
        return getOrCreateActiveSession(false);
    }

    /**
     * 取当前激活会话，可选地在返回前对 {@code user} + {@code ai_session} 行加排他锁。
     *
     * <p>激活目标以 {@code user.active_ai_session_id} 为准（见 01_schema.sql），
     * 为空时回退到该商家最新创建的会话；两者都没有则新建。
     *
     * <p><b>为什么锁必须在这个方法里做</b>（这是死锁修复的关键）：
     * 会话的选定依赖 {@code user.active_ai_session_id} 这个<b>易变</b>字段。
     * 若先无锁地选出会话 A，再去加锁，另一个并发请求可能已把激活会话改成 B
     * —— 于是两个事务锁住了不同的行，锁顺序约定形同虚设。
     * 因此必须「先锁 user 行、在持锁状态下读激活 ID、再锁对应会话行」。
     *
     * <p>{@code lock=true} 时事务内已持有 X 锁，调用方不得再自行加锁
     * （InnoDB 同事务重复加同类锁是可重入的，但重复调用会多一次往返）。
     *
     * <p>注意这里不能直接写 {@code createSession("新会话")}：同类内部调用不走
     * Spring 代理，内部的 {@code @Transactional} 会静默失效，会话与欢迎语将
     * 不在同一事务内，失败时会留下没有欢迎语的空会话。
     *
     * @param lock 是否在返回前对相关行加 X 锁（写路径应为 {@code true}）
     */
    private AiSession getOrCreateActiveSession(boolean lock) {
        String merchantId = MerchantContext.merchantId();
        String userId = MerchantContext.userId();
        boolean hasUser = StringUtils.hasText(userId);

        // 顺序约定：先 user 行，再 ai_session 行（全项目统一，不可颠倒）。
        // 持锁后再读激活 ID，避免「读到的 A」与「将要锁的 B」不一致。
        String activeId = null;

        if (hasUser && lock) {
            activeId = aiSessionMapper.lockUserId(userId);
        }

        if (hasUser) {
            AiSession active = StringUtils.hasText(activeId)
                    // 用持锁时读到的 ID 直取，确保与加锁对象一致
                    ? aiSessionMapper.getById(merchantId, activeId)
                    : aiSessionMapper.getActive(merchantId, userId);

            if (active != null) {
                if (lock) {
                    aiSessionMapper.lockById(active.getId());
                }

                return active;
            }
        }

        AiSession latest = aiSessionMapper.getLatest(merchantId);

        if (latest != null) {
            if (lock) {
                aiSessionMapper.lockById(latest.getId());
            }

            return latest;
        }

        return self().createSession("新会话");
    }

    /**
     * 对「用户行 + 会话行」按统一顺序加排他锁。
     *
     * <p>用于已知会话 ID、但要自行完成加锁的写路径（清空、删除、切换激活）。
     * 顺序恒为 <b>user → ai_session</b>，与 {@link #getOrCreateActiveSession(boolean)}
     * 保持一致 —— 这是全项目唯一的加锁顺序约定，新增写路径必须遵守。
     */
    private void lockUserThenSession(String sessionId) {
        String userId = MerchantContext.userId();

        if (StringUtils.hasText(userId)) {
            aiSessionMapper.lockUserId(userId);
        }

        aiSessionMapper.lockById(sessionId);
    }

    private void insertWelcomeMessage(String sessionId, LocalDateTime time) {
        AiMessage welcome = new AiMessage();
        welcome.setId(IdUtils.next("MSG"));
        welcome.setMerchantId(MerchantContext.merchantId());
        welcome.setSessionId(sessionId);
        welcome.setRole("assistant");
        welcome.setContent(WELCOME_MESSAGE);
        welcome.setCreatedAt(time);

        aiMessageMapper.insert(welcome);
    }

    /** 助手一次回复的结果：正文 + 关联的待确认提案 ID（无提案时为 {@code null}）。 */
    record AiReplyOutcome(String text, String actionProposalId) {
    }

    /**
     * 调用大模型生成回复，失败时降级为本地规则分析。
     *
     * <p>三层降级，从快到慢：
     * <ol>
     *   <li>未配置 API Key → 直接本地分析，不发网络请求；</li>
     *   <li>模型调用抛异常（超时、限流、网关错误）→ 记录日志后本地分析；</li>
     *   <li>模型返回空白内容 → 本地分析。</li>
     * </ol>
     *
     * <p>注意 {@code MerchantContext.setAiSessionId} 必须在调用模型<b>之前</b>写入：
     * 写工具（{@code propose_*}）依赖它来确定提案归属的会话，而工具运行在模型
     * 回调的线程里。同时用 try/finally 清理，避免线程池复用导致串会话。
     */
    private AiReplyOutcome generateReply(String content, String sessionId) {
        if (!aiModelConfigService.isConfigured()) {
            log.info("未配置 LLM API Key，使用本地规则分析。sessionId={}", sessionId);
            return new AiReplyOutcome(localReply(content), null);
        }

        MerchantContext.setAiSessionId(sessionId);

        // 必须先清空：线程池会复用线程，残留的上次提案 ID 会被误挂到本次消息上。
        MerchantContext.clearAiProposalId();

        try {
            String text = aiLlmAssistant.chat(sessionId, content);

            if (!StringUtils.hasText(text)) {
                log.warn("大模型返回内容为空，降级本地分析。sessionId={}", sessionId);
                return new AiReplyOutcome(localReply(content) + FALLBACK_NOTICE, null);
            }

            // 优先取上下文里的提案 ID（写工具落库时写入，确定性可靠）；
            // 文本解析仅作兼容兜底：老版本或模型恰好原样回抄标记时仍能识别。
            String proposalId = MerchantContext.aiProposalId();

            if (proposalId == null) {
                proposalId = extractProposalId(text);
            }

            return new AiReplyOutcome(stripProposalMarker(text), proposalId);
        } catch (Exception e) {
            log.warn("大模型调用失败，降级本地分析。sessionId={} cause={}", sessionId, e.toString());
            return new AiReplyOutcome(localReply(content) + FALLBACK_NOTICE, null);
        } finally {
            MerchantContext.setAiSessionId(null);
            MerchantContext.clearAiProposalId();
        }
    }

    /**
     * 从模型回复中提取提案 ID。
     *
     * <p>写工具返回的标记形如 {@code [PROPOSAL_ID:ACTION...] 提案已生成…}。
     * 提取后写进助手消息的 {@code action_proposal_id}，前端据此渲染确认按钮。
     * 取<b>最后一个</b>匹配——多轮工具调用时，最终生效的是最后一次提案。
     */
    static String extractProposalId(String text) {
        if (text == null) {
            return null;
        }

        int marker = text.lastIndexOf(AiLlmTools.PROPOSAL_ID_PREFIX);

        if (marker < 0) {
            return null;
        }

        int start = marker + AiLlmTools.PROPOSAL_ID_PREFIX.length();
        int end = text.indexOf(']', start);

        if (end <= start) {
            return null;
        }

        String id = text.substring(start, end).trim();

        return id.isEmpty() ? null : id;
    }

    /**
     * 去掉回复正文里的提案标记，避免把内部 ID 裸露给商家看到。
     *
     * <p>模型有时会把工具返回原文照抄进回复，所以这里统一清理一次。
     */
    static String stripProposalMarker(String text) {
        if (text == null) {
            return null;
        }

        int marker = text.indexOf(AiLlmTools.PROPOSAL_ID_PREFIX);

        if (marker < 0) {
            return text;
        }

        int end = text.indexOf(']', marker + AiLlmTools.PROPOSAL_ID_PREFIX.length());
        String cleaned = end < 0
                ? text.substring(0, marker)
                : text.substring(0, marker) + text.substring(end + 1);

        return cleaned.replaceAll("\\s+\\n", "\n").trim();
    }

    /**
     * 本地规则分析——模型不可用时的兜底。
     *
     * <p>保留迁移前的行为：先用 {@link AiTopic} 归类问题，再调用对应分析引擎，
     * 最后格式化为 Markdown。
     */
    private String localReply(String content) {
        // 纯寒暄先处理：否则「你好，今天怎么样」会被 TODAY_OVERVIEW 的
        // 「今天」关键词命中，回一份概览表，看起来像没听懂用户的话。
        if (AiTopic.isGreeting(content)) {
            return localGreetingReply();
        }

        AiTopic topic = AiTopic.classify(content);
        Map<String, Object> result = switch (topic) {
            case TODAY_OVERVIEW -> aiAnalyticsService.todayOverview();
            case HOT_PRODUCTS -> aiAnalyticsService.hotProducts();
            case INVENTORY_RISK -> aiAnalyticsService.inventoryRisk();
            case ORDER_PRIORITY -> aiAnalyticsService.orderPriority();
            case CUSTOMER_REPURCHASE -> aiAnalyticsService.customerRepurchase();
            case AFTER_SALES_REVIEW -> aiAnalyticsService.afterSalesReview();
            case MARGIN_OPPORTUNITY -> aiAnalyticsService.marginOpportunity();
            case SLOW_MOVING -> aiAnalyticsService.slowMoving();
            case REPLENISHMENT_PLAN -> aiAnalyticsService.replenishmentPlan();
            case MEMBER_OPERATION -> aiAnalyticsService.memberOperation();
            case REGION_ANALYSIS -> aiAnalyticsService.regionAnalysis();
            case CATEGORY_TREND -> aiAnalyticsService.categoryTrend();
            case CANCELLED_ORDERS -> aiAnalyticsService.cancelledOrders();
            case LOGISTICS_RISK -> aiAnalyticsService.logisticsRisk();
            case PRICING_ADVICE -> aiAnalyticsService.pricingAdvice();
            case ACTIVITY_PLAN -> aiAnalyticsService.activityPlan();
            case CUSTOMER_CHURN -> aiAnalyticsService.customerChurn();
            case PURCHASE_ADVICE -> aiAnalyticsService.purchaseAdvice();
            case DAILY_REPORT -> aiAnalyticsService.dailyReport();
            case TOMORROW_PRIORITIES -> aiAnalyticsService.tomorrowPriorities();
            default -> aiAnalyticsService.todayOverview();
        };
        String reply = formatReply(result);
        if (topic == AiTopic.UNKNOWN) {
            reply += "\n\n您可以点击左侧推荐问题，或直接询问：库存、热销、售后、会员、物流、日报等。";
        }
        return reply;
    }

    /**
     * 离线模式下的寒暄回复。
     *
     * <p>直接给出「我是谁 + 能做什么 + 怎么问」三件事，并附上可直接点击的示例问题，
     * 而不是硬塞一份经营概览表。
     */
    private String localGreetingReply() {
        return "您好，我是您的 AI 经营助手。\n\n"
                + "我可以基于店铺真实数据帮您做这些事：\n"
                + "- 看经营情况：今日概览、经营日报、明日重点\n"
                + "- 管商品库存：库存预警、补货计划、滞销分析、毛利机会\n"
                + "- 管订单售后：待发货订单、物流风险、售后处理\n"
                + "- 管客户会员：复购分析、客户流失、会员运营\n\n"
                + "您可以直接问我，例如：\n"
                + "- 今天经营情况怎么样？\n"
                + "- 哪些商品库存不足？\n"
                + "- 近 7 天热销商品排行\n"
                + "- 有哪些待发货订单？\n\n"
                + "需要调整库存、价格或处理售后时，我会先生成待确认操作，"
                + "由您确认后才会真正执行。";
    }

    /** 将分析引擎的结构化结果格式化为 Markdown 文本。 */
    static String formatReply(Map<String, Object> result) {
        StringBuilder reply = new StringBuilder();
        Object title = result.get("title");
        Object summary = result.get("summary");
        if (title != null && !String.valueOf(title).isBlank()) {
            reply.append("**").append(title).append("**\n\n");
        }
        if (summary != null && !String.valueOf(summary).isBlank()) {
            reply.append(summary).append("\n\n");
        }
        @SuppressWarnings("unchecked")
        List<Map<String, String>> columns = (List<Map<String, String>>) result.get("columns");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        if (columns != null && !columns.isEmpty() && rows != null && !rows.isEmpty()) {
            reply.append("| ");
            reply.append(columns.stream().map(c -> c.get("label")).collect(Collectors.joining(" | ")));
            reply.append(" |\n| ");
            reply.append(columns.stream().map(c -> "---").collect(Collectors.joining(" | ")));
            reply.append(" |\n");
            for (Map<String, Object> row : rows) {
                reply.append("| ");
                reply.append(columns.stream()
                        .map(c -> String.valueOf(
                                row.get(c.get("key")) == null ? "" : row.get(c.get("key"))))
                        .collect(Collectors.joining(" | ")));
                reply.append(" |\n");
            }
            reply.append("\n");
        }
        @SuppressWarnings("unchecked")
        List<String> advice = (List<String>) result.get("advice");
        if (advice != null && !advice.isEmpty()) {
            reply.append("建议：\n");
            for (String item : advice) {
                reply.append("- ").append(item).append("\n");
            }
        }
        return reply.toString().trim();
    }

    /**
     * 增量文本的提案标记过滤器（流式专用）。
     *
     * <p>同步路径在<b>落库前</b>对完整文本做一次 {@link #stripProposalMarker}；
     * 流式路径的问题是标记可能随增量已经推给了前端——商家会先看到一闪而过的
     * {@code [PROPOSAL_ID:ACTION…]}。本过滤器按「尾部扣留」解决跨块截断：
     * 每次只放行「不可能再成为标记开头」的字符，把可能是标记前缀的尾部
     * （最长 {@code [PROPOSAL_ID:} 的长度减一）扣到下一块；流结束时
     * {@link #flush()} 冲洗残余并截掉不完整的标记尾巴。
     */
    static final class ProposalMarkerFilter {

        private static final String MARKER = AiLlmTools.PROPOSAL_ID_PREFIX;

        private final StringBuilder pending = new StringBuilder();

        /**
         * 喂入一块增量，返回本次可以安全下发的部分（可能为空串）。
         *
         * <p>只靠「标记前缀扣留」即可保证正确性：尾部只要还是
         * {@code [PROPOSAL_ID:} 的前缀（最长 12 字符），就一直扣到下一块；
         * 一旦凑成完整标记就地剥掉。不需要额外按长度截断——那样反而会把
         * 不含标记的正常内容也卡住不放。
         */
        String feed(String delta) {
            if (delta == null || delta.isEmpty()) {
                return "";
            }

            pending.append(delta);

            String combined = pending.toString();
            StringBuilder out = new StringBuilder();
            int i = 0;

            while (i < combined.length()) {
                String rest = combined.substring(i);

                if (rest.startsWith(MARKER)) {
                    int close = combined.indexOf(']', i + MARKER.length());

                    if (close < 0) {
                        break;  // 闭合符还没到，从标记开头整段扣住
                    }

                    i = close + 1;  // 剥掉整个标记，不进输出
                    continue;
                }

                if (isMarkerPrefix(rest)) {
                    break;  // 尾部可能是标记开头，扣住等下一块
                }

                out.append(combined.charAt(i));
                i++;
            }

            pending.setLength(0);
            pending.append(combined.substring(i));

            return out.toString();
        }

        /** 流结束：把扣留的残余全部放行，并截掉可能残留的不完整标记。 */
        String flush() {
            String rest = pending.toString();
            pending.setLength(0);

            if (rest.isEmpty()) {
                return "";
            }

            StringBuilder out = new StringBuilder();
            int i = 0;

            while (i < rest.length()) {
                String tail = rest.substring(i);

                if (tail.startsWith(MARKER)) {
                    int close = rest.indexOf(']', i + MARKER.length());

                    if (close < 0) {
                        break;  // 不完整标记，直接丢弃
                    }

                    i = close + 1;
                    continue;
                }

                if (isMarkerPrefix(tail)) {
                    break;  // 残缺前缀，丢弃
                }

                out.append(rest.charAt(i));
                i++;
            }

            return out.toString();
        }

        /** rest 是否为 MARKER 的真前缀（比 MARKER 短且是它的开头）。 */
        private static boolean isMarkerPrefix(String rest) {
            return rest.length() < MARKER.length() && MARKER.startsWith(rest);
        }
    }
}
