package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AfterSalesMapper;
import com.itwangkai.mapper.CustomerMapper;
import com.itwangkai.mapper.CustomerPreferenceMapper;
import com.itwangkai.mapper.LogisticsTimelineMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.OrderProductMapper;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.mapper.ShippingMapper;
import com.itwangkai.pojo.AfterSales;
import com.itwangkai.pojo.Customer;
import com.itwangkai.pojo.CustomerPreference;
import com.itwangkai.pojo.LogisticsTimeline;
import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.OrderProduct;
import com.itwangkai.pojo.Product;
import com.itwangkai.pojo.Shipping;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** AI 经营助手离线分析引擎：只读数据库，为每个主题输出结构化结果。 */
@Service
public class AiAnalyticsService {

    static final int LOW_STOCK_THRESHOLD = 10;

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private OrderProductMapper orderProductMapper;

    @Autowired
    private ProductMapper productMapper;

    @Autowired
    private CustomerMapper customerMapper;

    @Autowired
    private CustomerPreferenceMapper customerPreferenceMapper;

    @Autowired
    private AfterSalesMapper afterSalesMapper;

    @Autowired
    private ShippingMapper shippingMapper;

    @Autowired
    private LogisticsTimelineMapper logisticsTimelineMapper;

    /** 一次加载全部分析所需数据。 */
    Context loadContext() {
        Context ctx = new Context();
        ctx.orders = orderMapper.list(MerchantContext.MERCHANT_ID);
        List<String> orderIds = ctx.orders.stream().map(Order::getId).toList();
        ctx.orderProducts = orderIds.isEmpty()
                ? List.of()
                : orderProductMapper.listByOrderIds(MerchantContext.MERCHANT_ID, orderIds);
        ctx.products = productMapper.list(MerchantContext.MERCHANT_ID);
        ctx.customers = customerMapper.list(MerchantContext.MERCHANT_ID);
        ctx.customerAggregates = new HashMap<>();
        for (Map<String, Object> row : orderMapper.aggregateByCustomer(MerchantContext.MERCHANT_ID)) {
            Object customerId = row.get("customerId");
            if (customerId != null) {
                ctx.customerAggregates.put(String.valueOf(customerId), row);
            }
        }
        List<String> customerIds = ctx.customers.stream().map(Customer::getId).toList();
        ctx.preferences = customerIds.isEmpty()
                ? List.of()
                : customerPreferenceMapper.listByCustomerIds(MerchantContext.MERCHANT_ID, customerIds);
        ctx.afterSales = afterSalesMapper.list(MerchantContext.MERCHANT_ID);
        ctx.shippings = shippingMapper.list(MerchantContext.MERCHANT_ID);
        List<LogisticsTimeline> logistics = new ArrayList<>();
        for (Shipping shipping : ctx.shippings) {
            logistics.addAll(logisticsTimelineMapper.listByShippingId(
                    MerchantContext.MERCHANT_ID, shipping.getId()));
        }
        ctx.logistics = logistics;
        return ctx;
    }

    /** 分析数据快照。测试中直接构造本对象并填充字段。 */
    static class Context {
        List<Order> orders = List.of();
        List<OrderProduct> orderProducts = List.of();
        List<Product> products = List.of();
        List<Customer> customers = List.of();
        Map<String, Map<String, Object>> customerAggregates = Map.of();
        List<CustomerPreference> preferences = List.of();
        List<AfterSales> afterSales = List.of();
        List<Shipping> shippings = List.of();
        List<LogisticsTimeline> logistics = List.of();
    }

    public Map<String, Object> todayOverview() {
        return computeTodayOverview(loadContext());
    }

    Map<String, Object> computeTodayOverview(Context ctx) {
        LocalDate today = LocalDate.now();
        List<Order> todayOrders = ctx.orders.stream()
                .filter(o -> o.getPaidAt() != null && o.getPaidAt().toLocalDate().equals(today))
                .toList();
        BigDecimal todaySales = todayOrders.stream()
                .map(o -> o.getTotalAmount() == null ? BigDecimal.ZERO : o.getTotalAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        int orderCount = todayOrders.size();
        BigDecimal avgOrder = orderCount == 0
                ? BigDecimal.ZERO
                : todaySales.divide(BigDecimal.valueOf(orderCount), 2, RoundingMode.HALF_UP);
        long lowStock = ctx.products.stream()
                .filter(p -> (p.getStock() == null ? 0 : p.getStock()) < LOW_STOCK_THRESHOLD)
                .count();
        long pendingShipment = ctx.orders.stream()
                .filter(o -> "pendingShipment".equals(o.getOrderStatus()))
                .count();
        List<Order> weekOrders = salesOrders(ctx, 7);
        Map<String, Integer> quantity = quantityByProduct(ctx, weekOrders);
        Map<String, Product> productById = productById(ctx);
        List<Map.Entry<String, Integer>> top = quantity.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(3)
                .toList();
        String hotText = top.isEmpty()
                ? "暂无"
                : top.stream()
                        .map(e -> productById.containsKey(e.getKey())
                                ? productById.get(e.getKey()).getName() + "(" + e.getValue() + "件)"
                                : e.getKey() + "(" + e.getValue() + "件)")
                        .collect(Collectors.joining("、"));
        String summary = "今日成交 " + orderCount + " 单，销售额 " + money(todaySales)
                + " 元，客单价 " + money(avgOrder) + " 元。低库存商品 " + lowStock
                + " 件，待发货订单 " + pendingShipment + " 单。";
        List<Map<String, Object>> rows = List.of(
                row("metric", "今日销售额", "value", money(todaySales) + " 元"),
                row("metric", "今日订单", "value", orderCount + " 单"),
                row("metric", "客单价", "value", money(avgOrder) + " 元"),
                row("metric", "低库存商品", "value", lowStock + " 件"),
                row("metric", "待发货订单", "value", pendingShipment + " 单"),
                row("metric", "近7天热销", "value", hotText));
        return result("今日经营概览", summary,
                List.of(col("metric", "指标"), col("value", "数值")),
                rows,
                List.of("优先处理待发货订单，保证按时发出。",
                        "低库存商品请按补货建议及时补货。"));
    }

    // ===== 通用辅助 =====

    private static Map<String, Object> result(String title, String summary,
                                              List<Map<String, String>> columns,
                                              List<Map<String, Object>> rows,
                                              List<String> advice) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("title", title);
        r.put("summary", summary);
        r.put("columns", columns);
        r.put("rows", rows);
        r.put("advice", advice);
        return r;
    }

    private static Map<String, String> col(String key, String label) {
        Map<String, String> c = new LinkedHashMap<>();
        c.put("key", key);
        c.put("label", label);
        return c;
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> r = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            r.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return r;
    }

    private static String money(BigDecimal value) {
        if (value == null) {
            return "0.00";
        }
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static List<Order> salesOrders(Context ctx, int days) {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(days);
        return ctx.orders.stream()
                .filter(o -> o.getPaidAt() != null && !o.getPaidAt().isBefore(cutoff))
                .toList();
    }

    private static Map<String, Integer> quantityByProduct(Context ctx, List<Order> orders) {
        Set<String> orderIds = orders.stream().map(Order::getId).collect(Collectors.toSet());
        Map<String, Integer> quantity = new HashMap<>();
        for (OrderProduct op : ctx.orderProducts) {
            if (orderIds.contains(op.getOrderId())) {
                quantity.merge(op.getProductId(),
                        op.getQuantity() == null ? 0 : op.getQuantity(), Integer::sum);
            }
        }
        return quantity;
    }

    private static Map<String, BigDecimal> revenueByProduct(Context ctx, List<Order> orders) {
        Set<String> orderIds = orders.stream().map(Order::getId).collect(Collectors.toSet());
        Map<String, BigDecimal> revenue = new HashMap<>();
        for (OrderProduct op : ctx.orderProducts) {
            if (orderIds.contains(op.getOrderId())) {
                revenue.merge(op.getProductId(),
                        op.getSubtotal() == null ? BigDecimal.ZERO : op.getSubtotal(), BigDecimal::add);
            }
        }
        return revenue;
    }

    private static Map<String, Product> productById(Context ctx) {
        return ctx.products.stream().collect(Collectors.toMap(Product::getId, p -> p));
    }

    private static Map<String, Customer> customerById(Context ctx) {
        return ctx.customers.stream().collect(Collectors.toMap(Customer::getId, c -> c));
    }
}
