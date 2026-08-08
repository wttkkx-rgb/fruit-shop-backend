package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AfterSalesMapper;
import com.itwangkai.mapper.AiMessageMapper;
import com.itwangkai.mapper.AiPromptMapper;
import com.itwangkai.mapper.AiSessionMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.pojo.AfterSales;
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
import java.util.Locale;
import java.util.Map;

@Service
public class AiAssistantService {

    private static final String WELCOME_MESSAGE =
            "您好，我是 AI 经营助手。您可以询问销售、订单、库存、客户或售后情况。";

    @Autowired
    private AiPromptMapper aiPromptMapper;

    @Autowired
    private AiSessionMapper aiSessionMapper;

    @Autowired
    private AiMessageMapper aiMessageMapper;

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private ProductMapper productMapper;

    @Autowired
    private AfterSalesMapper afterSalesMapper;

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

        return aiMessageMapper.listBySessionId(
                MerchantContext.MERCHANT_ID, session.getId());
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

        sessions.forEach(session -> session.setMessages(
                aiMessageMapper.listBySessionId(
                        MerchantContext.MERCHANT_ID, session.getId())));

        return sessions;
    }

    public AiSession detail(String id) {
        AiSession session = aiSessionMapper.getById(MerchantContext.MERCHANT_ID, id);

        if (session == null) {
            return null;
        }

        session.setMessages(aiMessageMapper.listBySessionId(
                MerchantContext.MERCHANT_ID, session.getId()));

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

        String reply = generateReply(normalizedContent);

        AiMessage assistantMessage = new AiMessage();
        assistantMessage.setId(IdUtils.next("MSG"));
        assistantMessage.setMerchantId(MerchantContext.MERCHANT_ID);
        assistantMessage.setSessionId(session.getId());
        assistantMessage.setRole("assistant");
        assistantMessage.setContent(reply);
        assistantMessage.setCreatedAt(now.plusSeconds(2));

        aiMessageMapper.insert(assistantMessage);

        aiSessionMapper.touch(session.getId(), assistantMessage.getCreatedAt());

        return aiMessageMapper.listBySessionId(
                MerchantContext.MERCHANT_ID, session.getId());
    }

    @Transactional
    public List<AiMessage> clear() {
        AiSession session = getOrCreateActiveSession();
        LocalDateTime now = LocalDateTime.now();

        aiMessageMapper.deleteBySessionId(MerchantContext.MERCHANT_ID, session.getId());
        aiSessionMapper.updateTitle(session.getId(), "新会话", now);

        insertWelcomeMessage(session.getId(), now);

        return aiMessageMapper.listBySessionId(
                MerchantContext.MERCHANT_ID, session.getId());
    }

    @Transactional
    public List<AiSession> deleteSession(String id) {
        aiMessageMapper.deleteBySessionId(MerchantContext.MERCHANT_ID, id);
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
        List<Order> orders = orderMapper.list(MerchantContext.MERCHANT_ID);
        List<Product> products = productMapper.list(MerchantContext.MERCHANT_ID);
        List<AfterSales> afterSales = afterSalesMapper.list(MerchantContext.MERCHANT_ID);

        String text = content.toLowerCase(Locale.ROOT);

        if (text.contains("库存") || text.contains("补货") || text.contains("缺货")) {
            List<Product> lowStock = products.stream()
                    .filter(product -> (product.getStock() == null ? 0 : product.getStock()) < 10)
                    .sorted((first, second) -> Integer.compare(
                            first.getStock() == null ? 0 : first.getStock(),
                            second.getStock() == null ? 0 : second.getStock()))
                    .limit(3)
                    .toList();

            if (lowStock.isEmpty()) {
                return "当前库存情况整体正常，暂无需要紧急补货的商品。";
            }

            StringBuilder reply = new StringBuilder("当前库存偏低或售罄的商品有：");

            for (Product product : lowStock) {
                reply.append(product.getName())
                        .append("（剩余 ")
                        .append(product.getStock())
                        .append("），");
            }

            reply.append("建议结合近七天销量安排优先补货。");

            return reply.toString();
        }

        if (text.contains("销售") || text.contains("营业额") || text.contains("订单")) {
            long totalOrders = orders.size();
            long pendingShipment = orders.stream()
                    .filter(order -> "pendingShipment".equals(order.getOrderStatus()))
                    .count();

            return "近一段时间共成交 "
                    + totalOrders + " 单，其中待发货 " + pendingShipment
                    + " 单。整体订单稳定，建议优先处理待发货订单，并关注高客单价商品表现。";
        }

        if (text.contains("售后") || text.contains("退款")) {
            long pendingAfterSales = afterSales.stream()
                    .filter(item -> "pending".equals(item.getStatus()))
                    .count();

            return "当前共有售后申请 " + afterSales.size()
                    + " 单，其中待处理 " + pendingAfterSales
                    + " 单。建议加强缓冲包装并优化物流承运商，降低运输磕碰和配送超时带来的售后。";
        }

        if (text.contains("客户") || text.contains("会员") || text.contains("复购")) {
            return "可按会员等级、偏好品类和最近下单时间分层触达客户，向高价值客户推荐精品水果与组合礼盒。";
        }

        long lowStockCount = products.stream()
                .filter(product -> (product.getStock() == null ? 0 : product.getStock()) < 10)
                .count();

        long pendingShipment = orders.stream()
                .filter(order -> "pendingShipment".equals(order.getOrderStatus()))
                .count();

        return "今日整体经营情况良好。当前需要注意：低库存商品 "
                + lowStockCount + " 件，待发货订单 " + pendingShipment
                + " 单，建议优先处理发货和补货事项。";
    }
}
