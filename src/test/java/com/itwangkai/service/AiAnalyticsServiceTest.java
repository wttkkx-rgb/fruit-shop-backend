package com.itwangkai.service;

import com.itwangkai.pojo.AfterSales;
import com.itwangkai.pojo.Customer;
import com.itwangkai.pojo.LogisticsTimeline;
import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.OrderProduct;
import com.itwangkai.pojo.Product;
import com.itwangkai.pojo.Shipping;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiAnalyticsServiceTest {

    private static Product product(String id, String name, String category,
                                   String price, String originalPrice, int stock) {
        Product product = new Product();
        product.setId(id);
        product.setName(name);
        product.setCategory(category);
        product.setPrice(new BigDecimal(price));
        product.setOriginalPrice(new BigDecimal(originalPrice));
        product.setStock(stock);
        return product;
    }

    private static Order order(String id, String customerId, String status,
                               LocalDateTime paidAt, String totalAmount) {
        Order order = new Order();
        order.setId(id);
        order.setOrderNo(id);
        order.setCustomerId(customerId);
        order.setOrderStatus(status);
        order.setPaidAt(paidAt);
        order.setTotalAmount(new BigDecimal(totalAmount));
        return order;
    }

    private static OrderProduct orderProduct(String id, String orderId, String productId,
                                             int quantity, String subtotal) {
        OrderProduct op = new OrderProduct();
        op.setId(id);
        op.setOrderId(orderId);
        op.setProductId(productId);
        op.setQuantity(quantity);
        op.setSubtotal(new BigDecimal(subtotal));
        return op;
    }

    private static Customer customer(String id, String name, String city, String level) {
        Customer customer = new Customer();
        customer.setId(id);
        customer.setName(name);
        customer.setCity(city);
        customer.setMemberLevel(level);
        return customer;
    }

    private static AiAnalyticsService.Context sampleContext() {
        AiAnalyticsService.Context ctx = new AiAnalyticsService.Context();
        ctx.products = List.of(
                product("P1", "红富士苹果", "苹果", "10.00", "12.00", 8),
                product("P2", "云南蓝莓", "蓝莓", "15.00", "18.00", 3),
                product("P3", "海南芒果", "芒果", "20.00", "20.00", 50));
        // 基准取「今天中午」而不是 now()：用 now().minusHours(...) 在午夜前后跑
        // 会把订单算到昨天，今日类统计断言随执行时间漂移（凌晨跑必挂）
        LocalDateTime now = LocalDate.now().atTime(12, 0);
        ctx.orders = List.of(
                order("O1", "C1", "completed", now.minusHours(2), "60.00"),
                order("O2", "C2", "pendingShipment", now.minusHours(1), "30.00"),
                order("O3", "C1", "cancelled", now.minusDays(10), "20.00"));
        ctx.orderProducts = List.of(
                orderProduct("OP1", "O1", "P1", 4, "40.00"),
                orderProduct("OP2", "O1", "P2", 1, "15.00"),
                orderProduct("OP3", "O2", "P2", 1, "15.00"),
                orderProduct("OP4", "O3", "P1", 1, "10.00"));
        ctx.customers = List.of(
                customer("C1", "客户A", "上海", "vip"),
                customer("C2", "客户B", "北京", "gold"),
                customer("C3", "客户C", "广州", "normal"));
        ctx.customerAggregates = Map.of(
                "C1", Map.of("orderCount", 2, "totalSpent", 80.00, "lastOrderAt", now.minusHours(2)),
                "C2", Map.of("orderCount", 1, "totalSpent", 30.00, "lastOrderAt", now.minusHours(1)),
                "C3", Map.of("orderCount", 3, "totalSpent", 120.00, "lastOrderAt", now.minusDays(40)));
        ctx.afterSales = List.of();
        ctx.shippings = List.of();
        ctx.logistics = List.of();
        return ctx;
    }

    private static AiAnalyticsService.Context afterSalesContext() {
        AiAnalyticsService.Context ctx = sampleContext();
        AfterSales refund = new AfterSales();
        refund.setId("A1");
        refund.setAfterSalesType("refundOnly");
        refund.setReason("水果破损");
        refund.setStatus("pending");
        AfterSales replacement = new AfterSales();
        replacement.setId("A2");
        replacement.setAfterSalesType("replacement");
        replacement.setReason("错发漏发");
        replacement.setStatus("completed");
        ctx.afterSales = List.of(refund, replacement);
        return ctx;
    }

    private static AiAnalyticsService.Context logisticsContext() {
        AiAnalyticsService.Context ctx = sampleContext();
        Shipping stale = new Shipping();
        stale.setId("S1");
        stale.setOrderId("O1");
        stale.setShippingCompany("顺丰速运");
        stale.setShippedAt(LocalDateTime.now().minusDays(6));
        Shipping fine = new Shipping();
        fine.setId("S2");
        fine.setOrderId("O2");
        fine.setShippingCompany("中通快递");
        fine.setShippedAt(LocalDateTime.now().minusHours(5));
        LogisticsTimeline inTransit = new LogisticsTimeline();
        inTransit.setId("L1");
        inTransit.setShippingId("S1");
        inTransit.setTitle("运输中");
        inTransit.setEventTime(LocalDateTime.now().minusDays(2));
        LogisticsTimeline delivered = new LogisticsTimeline();
        delivered.setId("L2");
        delivered.setShippingId("S2");
        delivered.setTitle("已签收");
        delivered.setEventTime(LocalDateTime.now().minusHours(1));
        ctx.shippings = List.of(stale, fine);
        ctx.logistics = List.of(inTransit, delivered);
        return ctx;
    }

    @Test
    void 今日概览统计今日成交库存与待发货() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeTodayOverview(sampleContext());

        assertEquals("今日经营概览", result.get("title"));
        String summary = String.valueOf(result.get("summary"));
        assertTrue(summary.contains("2 单"), summary);
        assertTrue(summary.contains("90.00"), summary);
        assertTrue(summary.contains("45.00"), summary);
        assertTrue(summary.contains("2 件"), summary);
        assertTrue(summary.contains("1 单"), summary);
        assertEquals(6, ((List<?>) result.get("rows")).size());
    }

    @Test
    void 无数据时今日概览返回零值不报错() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeTodayOverview(new AiAnalyticsService.Context());

        assertTrue(String.valueOf(result.get("summary")).contains("0 单"));
        assertEquals(6, ((List<?>) result.get("rows")).size());
    }

    @Test
    void 热销商品按近七天销量排序() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeHotProducts(sampleContext());

        assertEquals("热销商品", result.get("title"));
        assertTrue(String.valueOf(result.get("summary")).contains("6 件"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(2, rows.size());
        assertEquals(4, rows.get(0).get("quantity"));
        assertEquals("红富士苹果", rows.get(0).get("name"));
    }

    @Test
    void 品类趋势聚合销量() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeCategoryTrend(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(2, rows.size());
        assertEquals("苹果", rows.get(0).get("category"));
        assertEquals(4, rows.get(0).get("quantity"));
    }

    @Test
    void 毛利机会只列出折扣大且销量达标的商品() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeMarginOpportunity(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(1, rows.size());
        assertEquals("红富士苹果", rows.get(0).get("name"));
        assertEquals("8.00", String.valueOf(rows.get(0).get("potential")));
    }

    @Test
    void 滞销诊断找出高库存无销量商品() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeSlowMoving(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(1, rows.size());
        assertEquals("海南芒果", rows.get(0).get("name"));
        assertTrue(String.valueOf(result.get("advice")).contains("清仓"));
    }

    @Test
    void 定价建议覆盖高库存商品() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computePricingAdvice(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        Map<String, Object> mango = rows.stream()
                .filter(r -> "海南芒果".equals(r.get("name")))
                .findFirst()
                .orElseThrow();
        assertTrue(String.valueOf(mango.get("advice")).contains("库存偏高"));
    }

    @Test
    void 库存预警列出低库存并按库存升序() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeInventoryRisk(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(2, rows.size());
        assertEquals("云南蓝莓", rows.get(0).get("name"));
        assertEquals(4, rows.get(0).get("suggest"));
        assertEquals("红富士苹果", rows.get(1).get("name"));
    }

    @Test
    void 补货计划只输出需要补货的商品() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeReplenishmentPlan(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(1, rows.size());
        assertEquals("云南蓝莓", rows.get(0).get("name"));
        assertEquals(4, rows.get(0).get("suggest"));
    }

    @Test
    void 采购建议按建议采购量排序() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computePurchaseAdvice(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(2, rows.size());
        assertEquals("云南蓝莓", rows.get(0).get("name"));
        assertEquals(4, rows.get(0).get("suggest"));
    }

    @Test
    void 客户复购按累计消费排序() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeCustomerRepurchase(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(2, rows.size());
        assertEquals("客户C", rows.get(0).get("name"));
        assertEquals(3, rows.get(0).get("orders"));
    }

    @Test
    void 会员运营按等级分层统计() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeMemberOperation(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(4, rows.size());
        Map<String, Object> vip = rows.get(0);
        assertEquals("VIP 客户", vip.get("level"));
        assertEquals(1, vip.get("customers"));
        assertEquals("80.00", String.valueOf(vip.get("spent")));
    }

    @Test
    void 区域分析按消费金额排序() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeRegionAnalysis(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(3, rows.size());
        assertEquals("广州", rows.get(0).get("city"));
    }

    @Test
    void 客户流失识别三十天未下单客户() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeCustomerChurn(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(1, rows.size());
        assertEquals("客户C", rows.get(0).get("name"));
    }

    @Test
    void 订单分析统计各状态数量() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeOrderPriority(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(6, rows.size());
        assertTrue(String.valueOf(result.get("summary")).contains("待发货 1 单"));
        assertTrue(String.valueOf(result.get("summary")).contains("售后处理中 0 单"));
    }

    @Test
    void 售后复盘按类型聚合() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeAfterSalesReview(afterSalesContext());

        assertTrue(String.valueOf(result.get("summary")).contains("2 单"));
        assertTrue(String.valueOf(result.get("summary")).contains("待处理 1 单"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(2, rows.size());
        assertTrue(String.valueOf(result.get("advice")).contains("水果破损"));
    }

    @Test
    void 取消订单统计金额与品类() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeCancelledOrders(sampleContext());

        assertTrue(String.valueOf(result.get("summary")).contains("1 单"));
        assertTrue(String.valueOf(result.get("summary")).contains("20.00"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(1, rows.size());
        assertEquals("苹果", rows.get(0).get("category"));
    }

    @Test
    void 物流风险识别发货超时未签收() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeLogisticsRisk(logisticsContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(1, rows.size());
        assertEquals("O1", rows.get(0).get("orderNo"));
        assertTrue(String.valueOf(rows.get(0).get("risk")).contains("5 天"));
    }

    @Test
    void 经营日报汇总关键指标() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeDailyReport(sampleContext());

        String summary = String.valueOf(result.get("summary"));
        assertTrue(summary.contains("90.00"), summary);
        assertTrue(summary.contains("2 单"), summary);
        assertTrue(summary.contains("2 件"), summary);
        assertTrue(summary.contains("1 单"), summary);
    }

    @Test
    void 明日重点输出五项待办() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeTomorrowPriorities(logisticsContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(5, rows.size());
        assertEquals(1, rows.get(0).get("priority"));
        assertTrue(String.valueOf(rows.get(0).get("note")).contains("1 单"));
    }

    @Test
    void 活动策划组合热销滞销与会员() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeActivityPlan(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(3, rows.size());
        assertTrue(String.valueOf(rows.get(0).get("target")).contains("红富士苹果"));
        assertTrue(String.valueOf(rows.get(1).get("target")).contains("海南芒果"));
    }
}
