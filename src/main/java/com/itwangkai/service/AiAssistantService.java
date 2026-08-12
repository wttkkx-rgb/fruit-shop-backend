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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class AiAssistantService {

    private static final String WELCOME_MESSAGE =
            "您好，我是 AI 经营助手。您可以询问销售、订单、库存、客户或售后情况。";

    @Autowired
    private AiPromptMapper aiPromptMapper;

    @Autowired
    private AiSessionMapper aiSessionMapper;

    @Autowired
    private AiAnalyticsService aiAnalyticsService;

    @Autowired
    private DeepSeekClient deepSeekClient;

    @Autowired
    private AiQueryService aiQueryService;

    @Autowired
    private AiActionProposalMapper aiActionProposalMapper;

    @org.springframework.beans.factory.annotation.Value("${deepseek.api-key:}")
    private String deepSeekApiKey;

    @org.springframework.beans.factory.annotation.Value("${deepseek.model:deepseek-v4-flash}")
    private String deepSeekModel;

    private AiDeepSeekRouter deepSeekRouter;

    @Autowired
    private AiMessageMapper aiMessageMapper;

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private ProductMapper productMapper;

    public Map<String, Object> overview() {
        List<Order> orders = orderMapper.list(MerchantContext.MERCHANT_ID);
        List<Product> products = productMapper.list(MerchantContext.MERCHANT_ID);

        LocalDate statsDate = orders.stream()
                .map(order -> order.getCreatedAt().toLocalDate())
                .max(LocalDate::compareTo)
                .orElse(LocalDate.now());

        BigDecimal todaySales = orders.stream()
                .filter(order -> order.getCreatedAt().toLocalDate().equals(statsDate))
                .map(order -> order.getTotalAmount() == null
                        ? BigDecimal.ZERO : order.getTotalAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        long todayOrderCount = orders.stream()
                .filter(order -> order.getCreatedAt().toLocalDate().equals(statsDate))
                .count();

        long lowStockCount = products.stream()
                .filter(product -> (product.getStock() == null ? 0 : product.getStock()) < 10)
                .count();

        long pendingShipmentCount = orders.stream()
                .filter(order -> "pendingShipment".equals(order.getOrderStatus()))
                .count();

        Map<String, Object> result = new HashMap<>();
        result.put("todaySales", todaySales);
        result.put("todayOrderCount", todayOrderCount);
        result.put("lowStockCount", lowStockCount);
        result.put("pendingShipmentCount", pendingShipmentCount);

        return result;
    }

    public List<AiPrompt> prompts() {
        return aiPromptMapper.listEnabled(MerchantContext.MERCHANT_ID);
    }

    public List<AiMessage> activeMessages() {
        AiSession session = getOrCreateActiveSession();

        return enrichProposals(aiMessageMapper.listBySessionId(
                MerchantContext.MERCHANT_ID, session.getId()));
    }

    private AiDeepSeekRouter deepSeekRouter() {
        if (deepSeekRouter == null) {
            deepSeekRouter = new AiDeepSeekRouter(deepSeekClient, aiQueryService,
                    aiActionProposalMapper, aiMessageMapper, deepSeekApiKey, deepSeekModel,
                    content -> generateReply(content));
        }
        return deepSeekRouter;
    }

    private List<AiMessage> enrichProposals(List<AiMessage> messages) {
        for (AiMessage message : messages) {
            if (message.getActionProposalId() != null) {
                AiActionProposal proposal = aiActionProposalMapper.getById(
                        MerchantContext.MERCHANT_ID, message.getActionProposalId());
                if (proposal != null) {
                    message.setActionProposalStatus(proposal.getStatus());
                }
            }
        }
        return messages;
    }

    @Transactional
    public AiSession createSession(String title) {
        LocalDateTime now = LocalDateTime.now();
        String sessionId = IdUtils.next("SESSION");

        AiSession session = new AiSession();
        session.setId(sessionId);
        session.setMerchantId(MerchantContext.MERCHANT_ID);
        session.setTitle(title == null || title.isBlank() ? "新会话" : title);
        session.setCreatedAt(now);
        session.setUpdateTime(now);

        aiSessionMapper.insert(session);

        insertWelcomeMessage(sessionId, now);

        return detail(sessionId);
    }

    public List<AiSession> sessionList() {
        List<AiSession> sessions = aiSessionMapper.list(MerchantContext.MERCHANT_ID);

        sessions.forEach(session -> session.setMessages(enrichProposals(
                aiMessageMapper.listBySessionId(
                        MerchantContext.MERCHANT_ID, session.getId()))));

        return sessions;
    }

    public AiSession detail(String id) {
        AiSession session = aiSessionMapper.getById(MerchantContext.MERCHANT_ID, id);

        if (session == null) {
            return null;
        }

        session.setMessages(enrichProposals(aiMessageMapper.listBySessionId(
                MerchantContext.MERCHANT_ID, session.getId())));

        return session;
    }

    @Transactional
    public AiSession activate(String id) {
        AiSession session = aiSessionMapper.getById(MerchantContext.MERCHANT_ID, id);

        if (session == null) {
            throw new RuntimeException("会话不存在");
        }

        aiSessionMapper.touch(id, LocalDateTime.now());

        return detail(id);
    }

    @Transactional
    public List<AiMessage> sendMessage(String content) {
        String normalizedContent = content == null ? "" : content.trim();

        if (normalizedContent.isEmpty()) {
            throw new RuntimeException("消息内容不能为空");
        }

        AiSession session = getOrCreateActiveSession();
        LocalDateTime now = LocalDateTime.now();

        List<AiMessage> existingMessages = aiMessageMapper.listBySessionId(
                MerchantContext.MERCHANT_ID, session.getId());

        boolean firstUserMessage = existingMessages.stream()
                .noneMatch(message -> "user".equals(message.getRole()));

        AiMessage userMessage = new AiMessage();
        userMessage.setId(IdUtils.next("MSG"));
        userMessage.setMerchantId(MerchantContext.MERCHANT_ID);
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

        AiDeepSeekRouter.ReplyOutcome outcome =
                deepSeekRouter().reply(normalizedContent, session.getId());
        String reply = outcome.text();

        AiMessage assistantMessage = new AiMessage();
        assistantMessage.setId(IdUtils.next("MSG"));
        assistantMessage.setMerchantId(MerchantContext.MERCHANT_ID);
        assistantMessage.setSessionId(session.getId());
        assistantMessage.setRole("assistant");
        assistantMessage.setContent(reply);
        assistantMessage.setActionProposalId(outcome.actionProposalId());
        assistantMessage.setCreatedAt(now.plusSeconds(2));

        aiMessageMapper.insert(assistantMessage);

        aiSessionMapper.touch(session.getId(), assistantMessage.getCreatedAt());

        return enrichProposals(aiMessageMapper.listBySessionId(
                MerchantContext.MERCHANT_ID, session.getId()));
    }

    @Transactional
    public List<AiMessage> clear() {
        AiSession session = getOrCreateActiveSession();
        LocalDateTime now = LocalDateTime.now();

        aiMessageMapper.deleteBySessionId(MerchantContext.MERCHANT_ID, session.getId());
        aiActionProposalMapper.deleteBySession(MerchantContext.MERCHANT_ID, session.getId());
        aiSessionMapper.updateTitle(session.getId(), "新会话", now);

        insertWelcomeMessage(session.getId(), now);

        return aiMessageMapper.listBySessionId(
                MerchantContext.MERCHANT_ID, session.getId());
    }

    @Transactional
    public List<AiSession> deleteSession(String id) {
        aiMessageMapper.deleteBySessionId(MerchantContext.MERCHANT_ID, id);
        aiActionProposalMapper.deleteBySession(MerchantContext.MERCHANT_ID, id);
        aiSessionMapper.deleteById(MerchantContext.MERCHANT_ID, id);

        List<AiSession> remaining = sessionList();

        if (remaining.isEmpty()) {
            createSession("新会话");
            return sessionList();
        }

        return remaining;
    }

    private AiSession getOrCreateActiveSession() {
        List<AiSession> sessions = aiSessionMapper.list(MerchantContext.MERCHANT_ID);

        if (!sessions.isEmpty()) {
            return sessions.get(0);
        }

        return createSession("新会话");
    }

    private void insertWelcomeMessage(String sessionId, LocalDateTime time) {
        AiMessage welcome = new AiMessage();
        welcome.setId(IdUtils.next("MSG"));
        welcome.setMerchantId(MerchantContext.MERCHANT_ID);
        welcome.setSessionId(sessionId);
        welcome.setRole("assistant");
        welcome.setContent(WELCOME_MESSAGE);
        welcome.setCreatedAt(time);

        aiMessageMapper.insert(welcome);
    }

    private String generateReply(String content) {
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
}
