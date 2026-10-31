package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AiActionProposalMapper;
import com.itwangkai.pojo.AiActionProposal;
import com.itwangkai.utils.IdUtils;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * <p>暴露给大模型的工具集。方法上的 {@code @Tool} 注解会被 LangChain4j 自动转换成
 * JSON Schema（工具名、参数类型、参数描述），无需再手写——原先
 * {@code AiTools.toolSchemas()} 里那 132 行手工 Map 拼装因此可以删除。
 *
 * <p>工具分三类，共 20 个：
 * <ul>
 *   <li><b>8 个只读查询</b>（{@code query_*}）：转发 {@link AiQueryService}，返回真实数据 JSON；</li>
 *   <li><b>6 个分析洞察</b>（{@code analyze_*}）：转发 {@link AiAnalyticsService}，
 *       把原先 1011 行里闲置的 17 个分析方法用起来（当前先接 6 个高频的）；</li>
 *   <li><b>6 个写操作</b>（{@code propose_*}）：<b>只生成 pending 提案，绝不直接落库</b>，
 *       等商家点确认后由 {@code AiActionController} 执行。</li>
 * </ul>
 *
 * <p><b>安全边界（务必遵守）</b>：
 * <ul>
 *   <li>方法签名里<b>绝不出现 merchantId 参数</b>，模型无从传入其他商家标识；</li>
 *   <li>租户标识一律从 {@link MerchantContext} 读取，取自登录态 ThreadLocal；</li>
 *   <li>写操作只生成 pending 提案，<b>绝不直接落库</b>，必须由商家二次确认。</li>
 * </ul>
 *
 * <p>参数全部使用强类型（{@code String} / {@code Integer} / {@code Double}），
 * 由 LangChain4j 自动完成 JSON → Java 的类型转换与 {@code @P} 描述的 schema 生成。
 */
@Component
public class AiLlmTools {

    /** 提案 ID 在工具返回文本中的标记前缀，供上层 {@link AiAssistantService} 提取。 */
    public static final String PROPOSAL_ID_PREFIX = "[PROPOSAL_ID:";

    private final AiQueryService queryService;
    private final AiAnalyticsService analyticsService;
    private final AiActionProposalMapper proposalMapper;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AiLlmTools(AiQueryService queryService, AiAnalyticsService analyticsService,
                      AiActionProposalMapper proposalMapper) {
        this.queryService = queryService;
        this.analyticsService = analyticsService;
        this.proposalMapper = proposalMapper;
    }

    // ==================================================================
    // 一、只读查询工具（8 个）—— 转发 AiQueryService，业务逻辑零改动
    // ==================================================================

    @Tool("查询今日经营概览：今日销售额、订单数、低库存商品数、待发货订单数")
    public String queryOverview() {
        return readQuery("query_overview", Map.of());
    }

    @Tool("查询商品库存列表，低库存优先排序。可按商品名关键字过滤")
    public String queryInventory(@P("商品名关键字，可选") String keyword) {
        return readQuery("query_inventory", singleArg("keyword", keyword));
    }

    @Tool("查询近 7 天热销商品排行")
    public String queryHotProducts() {
        return readQuery("query_hot_products", Map.of());
    }

    @Tool("查询订单列表。状态可选值：pendingPayment 待付款 / pendingShipment 待发货 / "
            + "shipped 已发货 / completed 已完成 / afterSale 售后中 / cancelled 已取消")
    public String queryOrders(@P("订单状态，可选；不传则返回全部") String status) {
        return readQuery("query_orders", singleArg("status", status));
    }

    @Tool("查询售后申请列表。状态可选值：pending 待处理 / processing 处理中 / "
            + "approved 已同意 / completed 已完成 / rejected 已拒绝")
    public String queryAfterSales(@P("售后状态，可选；不传则返回全部") String status) {
        return readQuery("query_after_sales", singleArg("status", status));
    }

    @Tool("查询商品列表，可按名称关键字过滤")
    public String queryProducts(@P("商品名关键字，可选") String keyword) {
        return readQuery("query_products", singleArg("keyword", keyword));
    }

    @Tool("查询客户列表，可按姓名或手机号关键字过滤")
    public String queryCustomers(@P("客户姓名或手机号关键字，可选") String keyword) {
        return readQuery("query_customers", singleArg("keyword", keyword));
    }

    @Tool("查询存在风险的物流订单（超时未签收、轨迹停滞等）")
    public String queryLogistics() {
        return readQuery("query_logistics", Map.of());
    }

    // ==================================================================
    // 二、分析洞察工具（6 个）—— 转发 AiAnalyticsService 闲置的分析方法
    // ==================================================================

    @Tool("生成今日经营日报：汇总当日销售、订单、客户、库存与售后情况的完整日报")
    public String analyzeDailyReport() {
        return readQuery("analyze_daily_report", Map.of());
    }

    @Tool("生成智能补货计划：结合销量与当前库存，给出建议补货的商品和数量")
    public String analyzeReplenishmentPlan() {
        return readQuery("analyze_replenishment_plan", Map.of());
    }

    @Tool("分析客户流失风险：找出长期未复购的客户名单与挽回建议")
    public String analyzeCustomerChurn() {
        return readQuery("analyze_customer_churn", Map.of());
    }

    @Tool("分析滞销商品：找出积压时间长、动销差的商品及处理建议")
    public String analyzeSlowMoving() {
        return readQuery("analyze_slow_moving", Map.of());
    }

    @Tool("分析毛利机会：找出定价偏低或高毛利潜力商品，给出提价/组合建议")
    public String analyzeMarginOpportunity() {
        return readQuery("analyze_margin_opportunity", Map.of());
    }

    @Tool("生成明日经营重点：根据近期数据给出明天最该关注的事项清单")
    public String analyzeTomorrowPriorities() {
        return readQuery("analyze_tomorrow_priorities", Map.of());
    }

    // ==================================================================
    // 三、写操作工具（6 个）—— 只生成待确认提案，绝不直接落库
    // ==================================================================

    @Tool("生成「调整商品库存」待确认提案。用户要求修改库存时必须调用本工具，"
            + "调用后告诉用户已生成待确认操作即可，不要声称已经执行。"
            + "需要先通过 query_products 或 query_inventory 拿到商品的 productId")
    public String proposeUpdateStock(
            @P("商品 ID，必须是查询工具返回的真实 id") String productId,
            @P("新的库存数量，非负整数") Integer newStock,
            @P("调整原因，可选") String reason) {
        requireText(productId, "productId");
        if (newStock == null) {
            throw new IllegalArgumentException("缺少参数: newStock");
        }
        if (newStock < 0) {
            throw new IllegalArgumentException("库存不能为负数");
        }
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("productId", productId);
        args.put("newStock", newStock);
        putIfPresent(args, "reason", reason);
        return createProposal("update_stock", args);
    }

    @Tool("生成「订单发货」待确认提案。用户要求给订单发货时必须调用本工具")
    public String proposeShipOrder(
            @P("订单 ID，必须是查询工具返回的真实 id") String orderId,
            @P("物流公司名称") String shippingCompany,
            @P("快递单号，可选") String trackingNo) {
        requireText(orderId, "orderId");
        requireText(shippingCompany, "shippingCompany");
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("orderId", orderId);
        args.put("shippingCompany", shippingCompany);
        putIfPresent(args, "trackingNo", trackingNo);
        return createProposal("ship_order", args);
    }

    @Tool("生成「修改订单状态」待确认提案。状态流转有方向：待付款(pendingPayment)只能取消；"
            + "待发货(pendingShipment)可发货(shipped)或取消(cancelled)；已发货(shipped)只能完成(completed)；"
            + "已完成/已取消是终态，不能再变更")
    public String proposeUpdateOrderStatus(
            @P("订单 ID") String orderId,
            @P("目标状态，仅允许 shipped / completed / cancelled") String status) {
        requireText(orderId, "orderId");
        requireText(status, "status");
        return createProposal("update_order_status", twoArgs("orderId", orderId, "status", status));
    }

    @Tool("生成「处理售后申请」待确认提案。处理结果仅允许 approved 同意 / "
            + "rejected 拒绝 / completed 完成")
    public String proposeProcessAfterSales(
            @P("售后申请 ID") String afterSalesId,
            @P("处理结果状态，仅允许 approved / rejected / completed") String status,
            @P("商家备注，可选") String remark) {
        requireText(afterSalesId, "afterSalesId");
        requireText(status, "status");
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("afterSalesId", afterSalesId);
        args.put("status", status);
        putIfPresent(args, "remark", remark);
        return createProposal("process_after_sales", args);
    }

    @Tool("生成「商品上架/下架」待确认提案。目标状态仅允许 onSale 上架 / offSale 下架")
    public String proposeUpdateProductStatus(
            @P("商品 ID") String productId,
            @P("目标状态，仅允许 onSale / offSale") String status) {
        requireText(productId, "productId");
        requireText(status, "status");
        return createProposal("update_product_status", twoArgs("productId", productId, "status", status));
    }

    @Tool("生成「修改商品价格」待确认提案。价格必须大于 0")
    public String proposeUpdateProductPrice(
            @P("商品 ID") String productId,
            @P("新价格（元），必须大于 0") Double price) {
        requireText(productId, "productId");
        if (price == null) {
            throw new IllegalArgumentException("缺少参数: price");
        }
        if (price <= 0) {
            throw new IllegalArgumentException("价格必须大于 0");
        }
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("productId", productId);
        args.put("price", BigDecimal.valueOf(price));
        return createProposal("update_product_price", args);
    }

    // ==================================================================
    // 四、内部实现
    // ==================================================================

    /**
     * 只读工具统一入口。
     *
     * <p>{@code analyze_*} 直接调 {@link AiAnalyticsService}；{@code query_*} 转发
     * {@link AiQueryService}。两者返回的都是结构化对象，这里统一序列化为 JSON 字符串。
     *
     * <p>先显式读一次 {@link MerchantContext#merchantId()}：把「租户上下文缺失」
     * 这类问题在工具入口就暴露出来，而不是等到 SQL 查出全量数据才被发现。
     */
    private String readQuery(String toolName, Map<String, Object> args) {
        MerchantContext.merchantId();
        Object data = switch (toolName) {
            case "query_overview", "query_inventory", "query_hot_products", "query_orders",
                 "query_after_sales", "query_products", "query_customers", "query_logistics" ->
                    queryService.queryData(toolName, args);
            case "analyze_daily_report" -> analyticsService.dailyReport();
            case "analyze_replenishment_plan" -> analyticsService.replenishmentPlan();
            case "analyze_customer_churn" -> analyticsService.customerChurn();
            case "analyze_slow_moving" -> analyticsService.slowMoving();
            case "analyze_margin_opportunity" -> analyticsService.marginOpportunity();
            case "analyze_tomorrow_priorities" -> analyticsService.tomorrowPriorities();
            default -> throw new IllegalArgumentException("未知只读工具: " + toolName);
        };
        try {
            return objectMapper.writeValueAsString(data);
        } catch (Exception e) {
            throw new IllegalArgumentException("工具结果序列化失败: " + toolName, e);
        }
    }

    /**
     * 写工具统一入口：只落一条 {@code pending} 提案，<b>不碰任何业务表</b>。
     *
     * <p>返回给模型的文本包含提案 ID，上层 {@code AiAssistantService} 会从中提取 ID
     * 写进助手消息的 {@code action_proposal_id}，前端据此渲染「确认 / 取消」按钮。
     * 这个格式一旦改动，必须同步 {@link #PROPOSAL_ID_PREFIX} 的解析逻辑。
     *
     * <p>会话 ID 取自 {@link MerchantContext#aiSessionId()}——由
     * {@code AiAssistantService.sendMessage} 在调用模型前写入。不把 sessionId 做成
     * {@code @Tool} 参数，是为了避免模型伪造提案的归属会话。
     */
    private String createProposal(String toolName, Map<String, Object> args) {
        String merchantId = MerchantContext.merchantId();
        String sessionId = MerchantContext.aiSessionId();

        if (sessionId == null || sessionId.isBlank()) {
            throw new IllegalStateException("AI 会话上下文缺失，无法生成提案");
        }

        LocalDateTime now = LocalDateTime.now();
        AiActionProposal proposal = new AiActionProposal();
        proposal.setId(IdUtils.next("ACTION"));
        proposal.setMerchantId(merchantId);
        proposal.setSessionId(sessionId);
        proposal.setToolName(toolName);
        proposal.setArgsJson(toJson(args));
        proposal.setStatus("pending");
        proposal.setCreatedAt(now);
        proposalMapper.insert(proposal);

        // 把提案 ID 写进请求上下文。上层据此确定性回填 ai_message.action_proposal_id，
        // 不再依赖模型是否原样回抄下面这段标记文本——实测模型常会改写成自然语言，
        // 把标记丢掉，导致提案落库却无法被确认。
        MerchantContext.setAiProposalId(proposal.getId());

        return PROPOSAL_ID_PREFIX + proposal.getId() + "] 提案已生成，等待用户确认后执行。";
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("提案参数序列化失败", e);
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("缺少参数: " + name);
        }
    }

    private static void putIfPresent(Map<String, Object> args, String key, String value) {
        if (value != null && !value.isBlank()) {
            args.put(key, value);
        }
    }

    /** 构造单参数 Map；值为空时返回空 Map，交给下游按「不过滤」处理。 */
    private static Map<String, Object> singleArg(String key, String value) {
        return value == null || value.isBlank() ? Map.of() : Map.of(key, value);
    }

    /** 构造双参数 Map。 */
    private static Map<String, Object> twoArgs(String k1, Object v1, String k2, Object v2) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put(k1, v1);
        map.put(k2, v2);
        return map;
    }
}
