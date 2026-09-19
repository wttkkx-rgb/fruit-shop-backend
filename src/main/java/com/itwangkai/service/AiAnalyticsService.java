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
        ctx.orders = orderMapper.list(MerchantContext.merchantId());
        List<String> orderIds = ctx.orders.stream().map(Order::getId).toList();
        ctx.orderProducts = orderIds.isEmpty()
                ? List.of()
                : orderProductMapper.listByOrderIds(MerchantContext.merchantId(), orderIds);
        ctx.products = productMapper.list(MerchantContext.merchantId());
        ctx.customers = customerMapper.list(MerchantContext.merchantId());
        ctx.customerAggregates = new HashMap<>();
        for (Map<String, Object> row : orderMapper.aggregateByCustomer(MerchantContext.merchantId())) {
            Object customerId = row.get("customerId");
            if (customerId != null) {
                ctx.customerAggregates.put(String.valueOf(customerId), row);
            }
        }
        List<String> customerIds = ctx.customers.stream().map(Customer::getId).toList();
        ctx.preferences = customerIds.isEmpty()
                ? List.of()
                : customerPreferenceMapper.listByCustomerIds(MerchantContext.merchantId(), customerIds);
        ctx.afterSales = afterSalesMapper.list(MerchantContext.merchantId());
        ctx.shippings = shippingMapper.list(MerchantContext.merchantId());
        List<LogisticsTimeline> logistics = new ArrayList<>();
        for (Shipping shipping : ctx.shippings) {
            logistics.addAll(logisticsTimelineMapper.listByShippingId(
                    MerchantContext.merchantId(), shipping.getId()));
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

    public Map<String, Object> hotProducts() {
        return computeHotProducts(loadContext());
    }

    Map<String, Object> computeHotProducts(Context ctx) {
        List<Order> weekOrders = salesOrders(ctx, 7);
        Map<String, Integer> quantity = quantityByProduct(ctx, weekOrders);
        Map<String, BigDecimal> revenue = revenueByProduct(ctx, weekOrders);
        Map<String, Product> productById = productById(ctx);
        int totalQuantity = quantity.values().stream().mapToInt(Integer::intValue).sum();
        List<Map<String, Object>> rows = new ArrayList<>();
        List<String> advice = new ArrayList<>();
        quantity.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(5)
                .forEach(entry -> {
                    Product product = productById.get(entry.getKey());
                    String name = product == null ? entry.getKey() : product.getName();
                    BigDecimal rev = revenue.getOrDefault(entry.getKey(), BigDecimal.ZERO);
                    String share = totalQuantity == 0
                            ? "0%"
                            : Math.round(entry.getValue() * 100.0 / totalQuantity) + "%";
                    rows.add(row("name", name, "quantity", entry.getValue(),
                            "revenue", rev.setScale(2, RoundingMode.HALF_UP), "share", share));
                    advice.add(name + " 销量领先，建议保持库存充足并作为主推商品。");
                });
        String summary = totalQuantity == 0
                ? "近 7 天暂无销售数据。"
                : "近 7 天共售出 " + totalQuantity + " 件商品，前五名如下：";
        return result("热销商品", summary,
                List.of(col("name", "商品"), col("quantity", "销量(件)"),
                        col("revenue", "销售额(元)"), col("share", "占比")),
                rows, advice);
    }

    public Map<String, Object> categoryTrend() {
        return computeCategoryTrend(loadContext());
    }

    Map<String, Object> computeCategoryTrend(Context ctx) {
        List<Order> weekOrders = salesOrders(ctx, 7);
        Map<String, Product> productById = productById(ctx);
        Set<String> orderIds = weekOrders.stream().map(Order::getId).collect(Collectors.toSet());
        Map<String, Integer> categoryQuantity = new HashMap<>();
        for (OrderProduct op : ctx.orderProducts) {
            if (!orderIds.contains(op.getOrderId())) {
                continue;
            }
            Product product = productById.get(op.getProductId());
            String category = product == null || product.getCategory() == null
                    ? "未分类" : product.getCategory();
            categoryQuantity.merge(category,
                    op.getQuantity() == null ? 0 : op.getQuantity(), Integer::sum);
        }
        List<Map<String, Object>> rows = categoryQuantity.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(6)
                .map(e -> row("category", e.getKey(), "quantity", e.getValue()))
                .toList();
        String summary = rows.isEmpty()
                ? "近 7 天暂无品类销量数据。"
                : "近 7 天各品类销量：" + rows.stream()
                        .map(r -> r.get("category") + " " + r.get("quantity") + " 件")
                        .collect(Collectors.joining("，")) + "。";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("销量最高的品类建议备足库存，并优先安排在推荐位。");
        return result("品类趋势", summary,
                List.of(col("category", "品类"), col("quantity", "近7天销量(件)")),
                rows, advice);
    }

    public Map<String, Object> marginOpportunity() {
        return computeMarginOpportunity(loadContext());
    }

    Map<String, Object> computeMarginOpportunity(Context ctx) {
        Map<String, Integer> weekQuantity = quantityByProduct(ctx, salesOrders(ctx, 7));
        List<Map<String, Object>> candidates = new ArrayList<>();
        for (Product p : ctx.products) {
            if (p.getPrice() == null || p.getOriginalPrice() == null
                    || p.getOriginalPrice().compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            BigDecimal discount = p.getPrice().divide(p.getOriginalPrice(), 2, RoundingMode.HALF_UP);
            int quantity = weekQuantity.getOrDefault(p.getId(), 0);
            if (discount.compareTo(new BigDecimal("0.90")) >= 0 || quantity < 3) {
                continue;
            }
            BigDecimal potential = p.getOriginalPrice().subtract(p.getPrice())
                    .multiply(BigDecimal.valueOf(quantity));
            candidates.add(row("name", p.getName(),
                    "price", p.getPrice().setScale(2, RoundingMode.HALF_UP),
                    "original", p.getOriginalPrice().setScale(2, RoundingMode.HALF_UP),
                    "discount", discount.multiply(BigDecimal.TEN)
                            .setScale(1, RoundingMode.HALF_UP).toPlainString() + " 折",
                    "quantity", quantity,
                    "potential", potential.setScale(2, RoundingMode.HALF_UP)));
        }
        candidates.sort(Comparator.comparing(
                (Map<String, Object> m) -> (BigDecimal) m.get("potential")).reversed());
        List<Map<String, Object>> rows = candidates.stream().limit(5).toList();
        String summary = rows.isEmpty()
                ? "当前未发现明显的毛利提升机会。"
                : "发现 " + rows.size() + " 款折扣较大且有一定销量的商品，可尝试小幅提价。";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("对折扣大、销量高的商品，可先小幅提价 5% 观察销量变化。");
        return result("毛利机会", summary,
                List.of(col("name", "商品"), col("price", "现价(元)"), col("original", "原价(元)"),
                        col("discount", "折扣"), col("quantity", "近7天销量(件)"),
                        col("potential", "潜在毛利空间(元)")),
                rows, advice);
    }

    public Map<String, Object> slowMoving() {
        return computeSlowMoving(loadContext());
    }

    Map<String, Object> computeSlowMoving(Context ctx) {
        Map<String, Integer> weekQuantity = quantityByProduct(ctx, salesOrders(ctx, 7));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Product p : ctx.products) {
            int quantity = weekQuantity.getOrDefault(p.getId(), 0);
            int stock = p.getStock() == null ? 0 : p.getStock();
            if (quantity == 0 && stock >= LOW_STOCK_THRESHOLD) {
                rows.add(row("name", p.getName(), "stock", stock,
                        "quantity", 0, "advice", "建议促销或降价清仓"));
            }
        }
        rows.sort(Comparator.comparing(
                (Map<String, Object> m) -> (Integer) m.get("stock")).reversed());
        rows = rows.stream().limit(6).toList();
        String summary = rows.isEmpty()
                ? "未发现滞销商品，库存结构良好。"
                : "发现 " + rows.size() + " 款近 7 天无销量且库存偏高的商品：";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("对滞销商品可采用组合促销、降价清仓等方式，减少损耗与占用。");
        return result("滞销诊断", summary,
                List.of(col("name", "商品"), col("stock", "当前库存(件)"),
                        col("quantity", "近7天销量(件)"), col("advice", "建议")),
                rows, advice);
    }

    public Map<String, Object> pricingAdvice() {
        return computePricingAdvice(loadContext());
    }

    Map<String, Object> computePricingAdvice(Context ctx) {
        Map<String, Integer> weekQuantity = quantityByProduct(ctx, salesOrders(ctx, 7));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Product p : ctx.products) {
            if (p.getPrice() == null) {
                continue;
            }
            int quantity = weekQuantity.getOrDefault(p.getId(), 0);
            int stock = p.getStock() == null ? 0 : p.getStock();
            String advice;
            if (quantity >= 10 && stock < LOW_STOCK_THRESHOLD) {
                advice = "热销且库存低，维持现价并优先补货";
            } else if (quantity >= 5) {
                advice = "销量稳定，可尝试小幅提价或捆绑销售";
            } else if (stock >= 30) {
                advice = "库存偏高，建议降价或组合促销";
            } else {
                advice = "维持现价，观察销量";
            }
            rows.add(row("name", p.getName(),
                    "price", p.getPrice().setScale(2, RoundingMode.HALF_UP),
                    "quantity", quantity, "stock", stock, "advice", advice));
        }
        rows.sort(Comparator.comparing(
                (Map<String, Object> m) -> (Integer) m.get("quantity")).reversed());
        rows = rows.stream().limit(8).toList();
        String summary = "结合近 7 天销量与当前库存，给出 " + rows.size() + " 款重点商品定价建议。";
        return result("定价建议", summary,
                List.of(col("name", "商品"), col("price", "现价(元)"), col("quantity", "近7天销量(件)"),
                        col("stock", "库存(件)"), col("advice", "建议")),
                rows, List.of("定价调整后建议观察 3–5 天销量再决定是否进一步调整。"));
    }

    public Map<String, Object> inventoryRisk() {
        return computeInventoryRisk(loadContext());
    }

    Map<String, Object> computeInventoryRisk(Context ctx) {
        Map<String, Integer> weekQuantity = quantityByProduct(ctx, salesOrders(ctx, 7));
        List<Product> lowStock = ctx.products.stream()
                .filter(p -> (p.getStock() == null ? 0 : p.getStock()) < LOW_STOCK_THRESHOLD)
                .sorted(Comparator.comparingInt(p -> p.getStock() == null ? 0 : p.getStock()))
                .toList();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Product p : lowStock) {
            int stock = p.getStock() == null ? 0 : p.getStock();
            int weekQty = weekQuantity.getOrDefault(p.getId(), 0);
            int daily = (int) Math.ceil(weekQty / 7.0);
            int suggest = Math.max(0, daily * 7 - stock);
            String status = stock == 0 ? "已售罄" : "库存偏低";
            rows.add(row("name", p.getName(), "stock", stock, "status", status, "suggest", suggest));
        }
        String summary = rows.isEmpty()
                ? "当前库存整体正常，暂无需要紧急补货的商品。"
                : "当前低库存或售罄商品 " + rows.size() + " 件：";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("建议结合近 7 天销量优先补足上表中的商品。");
        return result("库存预警", summary,
                List.of(col("name", "商品"), col("stock", "当前库存(件)"),
                        col("status", "状态"), col("suggest", "建议补货(件)")),
                rows, advice);
    }

    public Map<String, Object> replenishmentPlan() {
        return computeReplenishmentPlan(loadContext());
    }

    Map<String, Object> computeReplenishmentPlan(Context ctx) {
        Map<String, Integer> weekQuantity = quantityByProduct(ctx, salesOrders(ctx, 7));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Product p : ctx.products) {
            int quantity = weekQuantity.getOrDefault(p.getId(), 0);
            int stock = p.getStock() == null ? 0 : p.getStock();
            int daily = (int) Math.ceil(quantity / 7.0);
            int suggest = Math.max(0, daily * 7 - stock);
            if (suggest > 0) {
                rows.add(row("name", p.getName(), "daily", daily, "stock", stock, "suggest", suggest));
            }
        }
        rows.sort(Comparator.comparing(
                (Map<String, Object> m) -> (Integer) m.get("suggest")).reversed());
        rows = rows.stream().limit(8).toList();
        String summary = rows.isEmpty()
                ? "按当前销量，未来 7 天暂无需要补货的商品。"
                : "未来 7 天建议补货 " + rows.size() + " 款商品，估算口径为“日均销量 × 7 − 当前库存”。";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("请优先采购建议量较大的商品，并预留 5% 的损耗余量。");
        return result("补货计划", summary,
                List.of(col("name", "商品"), col("daily", "日均销量(件)"),
                        col("stock", "当前库存(件)"), col("suggest", "建议补货(件)")),
                rows, advice);
    }

    public Map<String, Object> purchaseAdvice() {
        return computePurchaseAdvice(loadContext());
    }

    Map<String, Object> computePurchaseAdvice(Context ctx) {
        Map<String, Integer> weekQuantity = quantityByProduct(ctx, salesOrders(ctx, 7));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Product p : ctx.products) {
            int quantity = weekQuantity.getOrDefault(p.getId(), 0);
            if (quantity < 1) {
                continue;
            }
            int stock = p.getStock() == null ? 0 : p.getStock();
            int daily = (int) Math.ceil(quantity / 7.0);
            int suggest = Math.max(0, daily * 7 - stock);
            rows.add(row("name", p.getName(),
                    "category", p.getCategory() == null ? "-" : p.getCategory(),
                    "daily", daily, "stock", stock, "suggest", suggest));
        }
        rows.sort(Comparator.comparing(
                (Map<String, Object> m) -> (Integer) m.get("suggest")).reversed());
        rows = rows.stream().limit(8).toList();
        String summary = rows.isEmpty()
                ? "当前没有需要采购的商品。"
                : "结合近 7 天销量与库存，建议按以下顺序安排下一批采购：";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("优先采购销量高且库存低的品类；水果类商品注意控制单次采购量以减少损耗。");
        return result("采购建议", summary,
                List.of(col("name", "商品"), col("category", "品类"), col("daily", "日均销量(件)"),
                        col("stock", "当前库存(件)"), col("suggest", "建议采购(件)")),
                rows, advice);
    }

    public Map<String, Object> customerRepurchase() {
        return computeCustomerRepurchase(loadContext());
    }

    Map<String, Object> computeCustomerRepurchase(Context ctx) {
        Map<String, Customer> customerById = customerById(ctx);
        Map<String, List<String>> preferredCategories = new HashMap<>();
        for (CustomerPreference preference : ctx.preferences) {
            preferredCategories.computeIfAbsent(preference.getCustomerId(), k -> new ArrayList<>())
                    .add(preference.getCategory());
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, Map<String, Object>> entry : ctx.customerAggregates.entrySet()) {
            Object countValue = entry.getValue().get("orderCount");
            int orderCount = countValue instanceof Number ? ((Number) countValue).intValue() : 0;
            if (orderCount < 2) {
                continue;
            }
            Object spentValue = entry.getValue().get("totalSpent");
            BigDecimal totalSpent = spentValue instanceof Number
                    ? new BigDecimal(spentValue.toString()) : BigDecimal.ZERO;
            Object lastValue = entry.getValue().get("lastOrderAt");
            String lastOrder = lastValue == null ? "-" : String.valueOf(lastValue);
            Customer customer = customerById.get(entry.getKey());
            String name = customer == null || customer.getName() == null
                    ? entry.getKey() : customer.getName();
            String city = customer == null || customer.getCity() == null ? "-" : customer.getCity();
            String categories = String.join("、",
                    preferredCategories.getOrDefault(entry.getKey(), List.of()));
            rows.add(row("name", name, "city", city, "orders", orderCount,
                    "spent", totalSpent.setScale(2, RoundingMode.HALF_UP),
                    "lastOrder", lastOrder, "categories", categories.isEmpty() ? "-" : categories));
        }
        rows.sort(Comparator.comparing(
                (Map<String, Object> m) -> (BigDecimal) m.get("spent")).reversed());
        rows = rows.stream().limit(5).toList();
        String summary = rows.isEmpty()
                ? "暂无复购 2 次以上的高价值客户。"
                : "找到 " + rows.size() + " 位高价值复购客户，建议重点维护：";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("对复购客户按其偏好品类推送新品与组合礼盒，并发放专属优惠券。");
        return result("客户复购", summary,
                List.of(col("name", "客户"), col("city", "城市"), col("orders", "下单次数"),
                        col("spent", "累计消费(元)"), col("lastOrder", "最近下单"),
                        col("categories", "偏好品类")),
                rows, advice);
    }

    public Map<String, Object> memberOperation() {
        return computeMemberOperation(loadContext());
    }

    Map<String, Object> computeMemberOperation(Context ctx) {
        Map<String, List<Customer>> byLevel = ctx.customers.stream().collect(Collectors.groupingBy(
                customer -> customer.getMemberLevel() == null ? "normal" : customer.getMemberLevel()));
        List<String> levelOrder = List.of("vip", "gold", "silver", "normal");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String level : levelOrder) {
            List<Customer> customers = byLevel.getOrDefault(level, List.of());
            BigDecimal totalSpent = BigDecimal.ZERO;
            int orderCount = 0;
            for (Customer customer : customers) {
                Map<String, Object> aggregate = ctx.customerAggregates.get(customer.getId());
                if (aggregate == null) {
                    continue;
                }
                Object spent = aggregate.get("totalSpent");
                Object count = aggregate.get("orderCount");
                if (spent instanceof Number) {
                    totalSpent = totalSpent.add(new BigDecimal(spent.toString()));
                }
                if (count instanceof Number) {
                    orderCount += ((Number) count).intValue();
                }
            }
            BigDecimal avg = customers.isEmpty() ? BigDecimal.ZERO
                    : totalSpent.divide(BigDecimal.valueOf(customers.size()), 2, RoundingMode.HALF_UP);
            rows.add(row("level", levelLabel(level), "customers", customers.size(),
                    "orders", orderCount, "spent", totalSpent.setScale(2, RoundingMode.HALF_UP),
                    "avg", avg.setScale(2, RoundingMode.HALF_UP)));
        }
        String summary = "当前会员分布：VIP " + byLevel.getOrDefault("vip", List.of()).size()
                + " 人、黄金 " + byLevel.getOrDefault("gold", List.of()).size()
                + " 人、白银 " + byLevel.getOrDefault("silver", List.of()).size()
                + " 人、普通 " + byLevel.getOrDefault("normal", List.of()).size() + " 人。";
        return result("会员运营", summary,
                List.of(col("level", "等级"), col("customers", "人数"), col("orders", "订单数"),
                        col("spent", "累计消费(元)"), col("avg", "人均消费(元)")),
                rows, List.of(
                        "VIP 客户：提供专属客服与新品优先试吃。",
                        "黄金/白银会员：推送满减券与组合礼盒促进升级。",
                        "普通客户：通过热销单品体验价引导注册与复购。"));
    }

    public Map<String, Object> regionAnalysis() {
        return computeRegionAnalysis(loadContext());
    }

    Map<String, Object> computeRegionAnalysis(Context ctx) {
        Map<String, List<Customer>> byCity = ctx.customers.stream().collect(Collectors.groupingBy(
                customer -> customer.getCity() == null || customer.getCity().isBlank()
                        ? "未知" : customer.getCity()));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, List<Customer>> entry : byCity.entrySet()) {
            int orderCount = 0;
            BigDecimal totalSpent = BigDecimal.ZERO;
            for (Customer customer : entry.getValue()) {
                Map<String, Object> aggregate = ctx.customerAggregates.get(customer.getId());
                if (aggregate == null) {
                    continue;
                }
                Object count = aggregate.get("orderCount");
                Object spent = aggregate.get("totalSpent");
                if (count instanceof Number) {
                    orderCount += ((Number) count).intValue();
                }
                if (spent instanceof Number) {
                    totalSpent = totalSpent.add(new BigDecimal(spent.toString()));
                }
            }
            rows.add(row("city", entry.getKey(), "customers", entry.getValue().size(),
                    "orders", orderCount, "spent", totalSpent.setScale(2, RoundingMode.HALF_UP)));
        }
        rows.sort(Comparator.comparing(
                (Map<String, Object> m) -> (BigDecimal) m.get("spent")).reversed());
        rows = rows.stream().limit(6).toList();
        String summary = rows.isEmpty() ? "暂无客户区域数据。" : "客户主要集中在以下城市：";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("消费最高的城市可加大推广投放；不同城市偏好差异可通过品类趋势进一步确认。");
        return result("区域分析", summary,
                List.of(col("city", "城市"), col("customers", "客户数"),
                        col("orders", "订单数"), col("spent", "消费金额(元)")),
                rows, advice);
    }

    public Map<String, Object> customerChurn() {
        return computeCustomerChurn(loadContext());
    }

    Map<String, Object> computeCustomerChurn(Context ctx) {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(30);
        Map<String, Customer> customerById = customerById(ctx);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, Map<String, Object>> entry : ctx.customerAggregates.entrySet()) {
            Object lastValue = entry.getValue().get("lastOrderAt");
            if (!(lastValue instanceof LocalDateTime lastOrderAt) || !lastOrderAt.isBefore(cutoff)) {
                continue;
            }
            Customer customer = customerById.get(entry.getKey());
            String name = customer == null || customer.getName() == null
                    ? entry.getKey() : customer.getName();
            String city = customer == null || customer.getCity() == null ? "-" : customer.getCity();
            String level = customer == null ? "normal" : customer.getMemberLevel();
            rows.add(row("name", name, "city", city, "level", levelLabel(level),
                    "lastOrder", lastOrderAt.toLocalDate().toString()));
        }
        rows.sort(Comparator.comparing(
                (Map<String, Object> m) -> String.valueOf(m.get("lastOrder"))));
        rows = rows.stream().limit(6).toList();
        String summary = rows.isEmpty()
                ? "近 30 天未发现流失客户。"
                : "发现 " + rows.size() + " 位超过 30 天未下单的客户：";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("向流失客户推送专属优惠券与当季热销水果，并电话回访了解原因。");
        return result("客户流失", summary,
                List.of(col("name", "客户"), col("city", "城市"), col("level", "等级"),
                        col("lastOrder", "最近下单")),
                rows, advice);
    }

    private static String levelLabel(String level) {
        return switch (level) {
            case "vip" -> "VIP 客户";
            case "gold" -> "黄金会员";
            case "silver" -> "白银会员";
            default -> "普通客户";
        };
    }

    public Map<String, Object> orderPriority() {
        return computeOrderPriority(loadContext());
    }

    Map<String, Object> computeOrderPriority(Context ctx) {
        List<String> statuses = List.of("pendingShipment", "afterSale", "pendingPayment",
                "shipped", "completed", "cancelled");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String status : statuses) {
            long count = ctx.orders.stream()
                    .filter(o -> status.equals(o.getOrderStatus()))
                    .count();
            rows.add(row("status", orderStatusLabel(status), "count", count));
        }
        long pendingShipment = (long) rows.get(0).get("count");
        long afterSale = (long) rows.get(1).get("count");
        long pendingPayment = (long) rows.get(2).get("count");
        String summary = "当前待发货 " + pendingShipment + " 单、售后处理中 " + afterSale
                + " 单、待付款 " + pendingPayment + " 单。";
        return result("订单分析", summary,
                List.of(col("status", "状态"), col("count", "数量(单)")),
                rows, List.of(
                        "第一优先级：待发货订单，避免超时发货。",
                        "第二优先级：售后处理中订单，避免投诉升级。",
                        "第三优先级：待付款订单，可发送催付提醒。"));
    }

    public Map<String, Object> afterSalesReview() {
        return computeAfterSalesReview(loadContext());
    }

    Map<String, Object> computeAfterSalesReview(Context ctx) {
        long pending = ctx.afterSales.stream()
                .filter(a -> "pending".equals(a.getStatus()))
                .count();
        long total = ctx.afterSales.size();
        Map<String, Long> byType = ctx.afterSales.stream()
                .collect(Collectors.groupingBy(AfterSales::getAfterSalesType, Collectors.counting()));
        List<String> types = List.of("refundOnly", "returnRefund", "replacement");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String type : types) {
            long count = byType.getOrDefault(type, 0L);
            if (count == 0) {
                continue;
            }
            String share = total == 0 ? "0%" : Math.round(count * 100.0 / total) + "%";
            rows.add(row("type", afterSalesTypeLabel(type), "count", count, "share", share));
        }
        Map<String, Long> byReason = ctx.afterSales.stream()
                .filter(a -> a.getReason() != null && !a.getReason().isBlank())
                .collect(Collectors.groupingBy(AfterSales::getReason, Collectors.counting()));
        List<String> topReasons = byReason.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(3)
                .map(Map.Entry::getKey)
                .toList();
        String summary = "当前共有售后申请 " + total + " 单，其中待处理 " + pending + " 单。";
        List<String> advice = new ArrayList<>();
        if (pending > 0) {
            advice.add("请优先处理待处理售后，避免客户投诉升级。");
        }
        if (!topReasons.isEmpty()) {
            advice.add("常见售后原因：" + String.join("、", topReasons)
                    + "。建议加强包装与品控，降低售后率。");
        }
        if (advice.isEmpty()) {
            advice.add("售后情况正常，继续保持品控。");
        }
        return result("售后复盘", summary,
                List.of(col("type", "售后类型"), col("count", "单数"), col("share", "占比")),
                rows, advice);
    }

    public Map<String, Object> cancelledOrders() {
        return computeCancelledOrders(loadContext());
    }

    Map<String, Object> computeCancelledOrders(Context ctx) {
        List<Order> cancelled = ctx.orders.stream()
                .filter(o -> "cancelled".equals(o.getOrderStatus()))
                .toList();
        BigDecimal totalAmount = cancelled.stream()
                .map(o -> o.getTotalAmount() == null ? BigDecimal.ZERO : o.getTotalAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal avgAmount = cancelled.isEmpty() ? BigDecimal.ZERO
                : totalAmount.divide(BigDecimal.valueOf(cancelled.size()), 2, RoundingMode.HALF_UP);
        Map<String, Product> productById = productById(ctx);
        Set<String> cancelledIds = cancelled.stream().map(Order::getId).collect(Collectors.toSet());
        Map<String, Integer> categoryQuantity = new HashMap<>();
        for (OrderProduct op : ctx.orderProducts) {
            if (!cancelledIds.contains(op.getOrderId())) {
                continue;
            }
            Product product = productById.get(op.getProductId());
            String category = product == null || product.getCategory() == null
                    ? "未分类" : product.getCategory();
            categoryQuantity.merge(category,
                    op.getQuantity() == null ? 0 : op.getQuantity(), Integer::sum);
        }
        List<Map<String, Object>> rows = categoryQuantity.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(5)
                .map(e -> row("category", e.getKey(), "quantity", e.getValue()))
                .toList();
        String summary = cancelled.isEmpty()
                ? "暂无取消订单。"
                : "共取消 " + cancelled.size() + " 单，取消金额合计 " + money(totalAmount)
                        + " 元，平均每单 " + money(avgAmount) + " 元。";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("取消订单主要集中在品类："
                        + rows.stream().map(r -> String.valueOf(r.get("category"))).collect(Collectors.joining("、"))
                        + "，建议优化配送时效与库存承诺。");
        return result("取消订单", summary,
                List.of(col("category", "品类"), col("quantity", "取消件数")),
                rows, advice);
    }

    public Map<String, Object> logisticsRisk() {
        return computeLogisticsRisk(loadContext());
    }

    Map<String, Object> computeLogisticsRisk(Context ctx) {
        Map<String, Order> orderById = ctx.orders.stream()
                .collect(Collectors.toMap(Order::getId, o -> o));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Shipping shipping : ctx.shippings) {
            if (!isRiskyShipping(shipping, ctx)) {
                continue;
            }
            List<LogisticsTimeline> events = ctx.logistics.stream()
                    .filter(l -> shipping.getId().equals(l.getShippingId()))
                    .toList();
            LocalDateTime lastEvent = events.stream()
                    .map(LogisticsTimeline::getEventTime)
                    .filter(Objects::nonNull)
                    .max(LocalDateTime::compareTo)
                    .orElse(shipping.getShippedAt());
            boolean stale = lastEvent.isBefore(LocalDateTime.now().minusDays(3));
            Order order = orderById.get(shipping.getOrderId());
            rows.add(row("orderNo", order == null ? shipping.getOrderId() : order.getOrderNo(),
                    "company", shipping.getShippingCompany() == null ? "-" : shipping.getShippingCompany(),
                    "shippedAt", shipping.getShippedAt().toLocalDate().toString(),
                    "risk", stale ? "超过 3 天无物流更新" : "发货超过 5 天未签收"));
        }
        String summary = rows.isEmpty() ? "暂无物流风险订单。"
                : "发现 " + rows.size() + " 单存在物流风险：";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("请联系承运商核实上述订单运输状态，并及时同步客户预计送达时间。");
        return result("物流风险", summary,
                List.of(col("orderNo", "订单号"), col("company", "物流公司"),
                        col("shippedAt", "发货日期"), col("risk", "风险描述")),
                rows, advice);
    }

    private static boolean isRiskyShipping(Shipping shipping, Context ctx) {
        if (shipping.getShippedAt() == null) {
            return false;
        }
        List<LogisticsTimeline> events = ctx.logistics.stream()
                .filter(l -> shipping.getId().equals(l.getShippingId()))
                .toList();
        boolean delivered = events.stream().anyMatch(l -> l.getTitle() != null
                && (l.getTitle().contains("签收") || l.getTitle().contains("完成")));
        if (delivered) {
            return false;
        }
        LocalDateTime lastEvent = events.stream()
                .map(LogisticsTimeline::getEventTime)
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElse(shipping.getShippedAt());
        return lastEvent.isBefore(LocalDateTime.now().minusDays(3))
                || shipping.getShippedAt().isBefore(LocalDateTime.now().minusDays(5));
    }

    private static String orderStatusLabel(String status) {
        return switch (status) {
            case "pendingShipment" -> "待发货";
            case "afterSale" -> "售后处理中";
            case "pendingPayment" -> "待付款";
            case "shipped" -> "已发货";
            case "completed" -> "已完成";
            case "cancelled" -> "已取消";
            default -> status;
        };
    }

    private static String afterSalesTypeLabel(String type) {
        return switch (type) {
            case "refundOnly" -> "仅退款";
            case "returnRefund" -> "退货退款";
            case "replacement" -> "换货补发";
            default -> type;
        };
    }

    public Map<String, Object> dailyReport() {
        return computeDailyReport(loadContext());
    }

    Map<String, Object> computeDailyReport(Context ctx) {
        LocalDate today = LocalDate.now();
        List<Order> todayOrders = ctx.orders.stream()
                .filter(o -> o.getPaidAt() != null && o.getPaidAt().toLocalDate().equals(today))
                .toList();
        BigDecimal todaySales = todayOrders.stream()
                .map(o -> o.getTotalAmount() == null ? BigDecimal.ZERO : o.getTotalAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long lowStock = ctx.products.stream()
                .filter(p -> (p.getStock() == null ? 0 : p.getStock()) < LOW_STOCK_THRESHOLD)
                .count();
        long pendingShipment = ctx.orders.stream()
                .filter(o -> "pendingShipment".equals(o.getOrderStatus()))
                .count();
        long pendingAfterSales = ctx.afterSales.stream()
                .filter(a -> "pending".equals(a.getStatus()))
                .count();
        List<Map<String, Object>> rows = List.of(
                row("metric", "今日销售额", "value", money(todaySales) + " 元"),
                row("metric", "今日订单", "value", todayOrders.size() + " 单"),
                row("metric", "累计订单", "value", ctx.orders.size() + " 单"),
                row("metric", "在售商品", "value", ctx.products.size() + " 款"),
                row("metric", "低库存商品", "value", lowStock + " 件"),
                row("metric", "待发货订单", "value", pendingShipment + " 单"),
                row("metric", "售后待处理", "value", pendingAfterSales + " 单"));
        String summary = "今日经营日报：销售额 " + money(todaySales) + " 元，成交 "
                + todayOrders.size() + " 单；低库存商品 " + lowStock + " 件，待发货 "
                + pendingShipment + " 单，售后待处理 " + pendingAfterSales + " 单。";
        return result("经营日报", summary,
                List.of(col("metric", "指标"), col("value", "数值")),
                rows, List.of("明日优先处理发货、补货与售后事项，具体见“明日重点”。"));
    }

    public Map<String, Object> tomorrowPriorities() {
        return computeTomorrowPriorities(loadContext());
    }

    Map<String, Object> computeTomorrowPriorities(Context ctx) {
        long pendingShipment = ctx.orders.stream()
                .filter(o -> "pendingShipment".equals(o.getOrderStatus()))
                .count();
        long pendingAfterSales = ctx.afterSales.stream()
                .filter(a -> "pending".equals(a.getStatus()))
                .count();
        long logisticsRisk = countLogisticsRisk(ctx);
        Product lowestStock = ctx.products.stream()
                .filter(p -> (p.getStock() == null ? 0 : p.getStock()) < LOW_STOCK_THRESHOLD)
                .min(Comparator.comparingInt(p -> p.getStock() == null ? 0 : p.getStock()))
                .orElse(null);
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("priority", 1, "item", "处理待发货订单",
                "note", pendingShipment + " 单待发货，避免超时"));
        rows.add(row("priority", 2, "item", "补充低库存商品",
                "note", lowestStock == null ? "暂无紧急补货需求" : "优先补货：" + lowestStock.getName()));
        rows.add(row("priority", 3, "item", "处理售后申请",
                "note", pendingAfterSales + " 单待处理"));
        rows.add(row("priority", 4, "item", "跟进物流风险",
                "note", logisticsRisk + " 单需联系承运商"));
        rows.add(row("priority", 5, "item", "复盘取消订单",
                "note", "分析取消原因并优化配送与承诺"));
        return result("明日重点", "明天最需要处理的 5 件事：",
                List.of(col("priority", "优先级"), col("item", "事项"), col("note", "说明")),
                rows, List.of("按优先级逐项处理，处理完一项勾销一项。"));
    }

    public Map<String, Object> activityPlan() {
        return computeActivityPlan(loadContext());
    }

    Map<String, Object> computeActivityPlan(Context ctx) {
        List<Order> weekOrders = salesOrders(ctx, 7);
        Map<String, Integer> quantity = quantityByProduct(ctx, weekOrders);
        Map<String, Product> productById = productById(ctx);
        List<String> hotNames = quantity.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(3)
                .map(e -> productById.get(e.getKey()) == null
                        ? e.getKey() : productById.get(e.getKey()).getName())
                .toList();
        List<String> slowNames = ctx.products.stream()
                .filter(p -> quantity.getOrDefault(p.getId(), 0) == 0
                        && (p.getStock() == null ? 0 : p.getStock()) >= LOW_STOCK_THRESHOLD)
                .limit(3)
                .map(Product::getName)
                .toList();
        long vipCount = ctx.customers.stream()
                .filter(c -> "vip".equals(c.getMemberLevel()) || "gold".equals(c.getMemberLevel()))
                .count();
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("plan", "热销组合礼盒",
                "target", hotNames.isEmpty() ? "热销单品" : String.join("、", hotNames),
                "content", "组合售价满 99 减 15"));
        rows.add(row("plan", "滞销清仓",
                "target", slowNames.isEmpty() ? "暂无滞销商品" : String.join("、", slowNames),
                "content", "9 折限时 3 天清仓"));
        rows.add(row("plan", "会员专享日",
                "target", vipCount + " 位高价值会员",
                "content", "会员日满 128 减 20"));
        return result("活动策划", "基于热销、滞销与会员结构，为您推荐以下周末活动方案：",
                List.of(col("plan", "活动"), col("target", "目标商品/人群"), col("content", "方案内容")),
                rows, List.of("活动前备足热销商品库存，控制滞销商品促销力度，活动后复盘转化数据。"));
    }

    private static long countLogisticsRisk(Context ctx) {
        return ctx.shippings.stream()
                .filter(shipping -> isRiskyShipping(shipping, ctx))
                .count();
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
