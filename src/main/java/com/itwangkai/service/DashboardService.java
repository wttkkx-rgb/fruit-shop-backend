package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AfterSalesMapper;
import com.itwangkai.mapper.CustomerMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.OrderProductMapper;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.pojo.AfterSales;
import com.itwangkai.pojo.Customer;
import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.OrderProduct;
import com.itwangkai.pojo.Product;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class DashboardService {

    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private static final Map<String, String> STATUS_NAMES = Map.of(
            "pendingPayment", "待付款",
            "pendingShipment", "待发货",
            "shipped", "已发货",
            "completed", "已完成",
            "afterSale", "售后中",
            "cancelled", "已取消");

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private OrderProductMapper orderProductMapper;

    @Autowired
    private ProductMapper productMapper;

    @Autowired
    private AfterSalesMapper afterSalesMapper;

    @Autowired
    private CustomerMapper customerMapper;

    public Map<String, Object> dashboard(LocalDate begin, LocalDate end) {
        List<Order> orders = orderMapper.list(MerchantContext.MERCHANT_ID);
        List<Product> products = productMapper.list(MerchantContext.MERCHANT_ID);
        List<AfterSales> afterSales = afterSalesMapper.list(MerchantContext.MERCHANT_ID);
        List<Customer> customers = customerMapper.list(MerchantContext.MERCHANT_ID);

        // 演示环境以订单中最新的日期作为“今日”，避免种子数据过旧导致统计为 0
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

        long pendingShipmentCount = countByStatus(orders, "pendingShipment");
        long lowStockCount = products.stream()
                .filter(product -> (product.getStock() == null ? 0 : product.getStock()) < 10)
                .count();

        LocalDate sevenDaysAgo = statsDate.minusDays(7);
        long newCustomerCount = customers.stream()
                .filter(customer -> customer.getRegisteredAt() != null
                        && !customer.getRegisteredAt().toLocalDate().isBefore(sevenDaysAgo))
                .count();

        Map<String, Object> statistics = new HashMap<>();
        statistics.put("todaySales", todaySales);
        statistics.put("todayOrderCount", todayOrderCount);
        statistics.put("pendingShipmentCount", pendingShipmentCount);
        statistics.put("afterSalesCount", afterSales.size());
        statistics.put("lowStockCount", lowStockCount);
        statistics.put("newCustomerCount", newCustomerCount);

        LocalDate rangeEnd = end == null ? statsDate : end;
        LocalDate rangeBegin = begin == null ? rangeEnd.minusDays(6) : begin;

        List<Map<String, Object>> salesTrend = buildSalesTrend(
                orders, rangeBegin, rangeEnd);

        List<Map<String, Object>> orderStatusDistribution =
                buildOrderStatusDistribution(orders);

        List<Map<String, Object>> hotProducts = buildHotProducts(products);

        List<Map<String, Object>> stockWarnings = buildStockWarnings(products);

        List<Map<String, Object>> recentOrders = buildRecentOrders(orders);

        List<String> aiInsights = buildAiInsights(
                todaySales, todayOrderCount, lowStockCount,
                pendingShipmentCount, hotProducts, orders);

        Map<String, Object> result = new HashMap<>();
        result.put("statistics", statistics);
        result.put("salesTrend", salesTrend);
        result.put("orderStatusDistribution", orderStatusDistribution);
        result.put("hotProducts", hotProducts);
        result.put("stockWarnings", stockWarnings);
        result.put("recentOrders", recentOrders);
        result.put("aiInsights", aiInsights);

        return result;
    }

    private List<Map<String, Object>> buildSalesTrend(
            List<Order> orders, LocalDate begin, LocalDate end) {
        Map<LocalDate, List<Order>> ordersByDate = orders.stream()
                .collect(Collectors.groupingBy(
                        order -> order.getCreatedAt().toLocalDate()));

        List<Map<String, Object>> trend = new ArrayList<>();

        for (LocalDate date = begin; !date.isAfter(end); date = date.plusDays(1)) {
            BigDecimal salesAmount = BigDecimal.ZERO;
            long orderCount = 0;

            List<Order> dayOrders = ordersByDate.getOrDefault(date, List.of());

            for (Order order : dayOrders) {
                salesAmount = salesAmount.add(order.getTotalAmount() == null
                        ? BigDecimal.ZERO : order.getTotalAmount());
            }

            orderCount = dayOrders.size();

            Map<String, Object> point = new LinkedHashMap<>();
            point.put("date", date.format(DATE_FORMATTER));
            point.put("label", weekdayName(date.getDayOfWeek()));
            point.put("salesAmount", salesAmount);
            point.put("orderCount", orderCount);
            trend.add(point);
        }

        return trend;
    }

    private List<Map<String, Object>> buildOrderStatusDistribution(
            List<Order> orders) {
        Map<String, Long> countByStatus = orders.stream()
                .collect(Collectors.groupingBy(
                        Order::getOrderStatus, Collectors.counting()));

        List<Map<String, Object>> distribution = new ArrayList<>();

        countByStatus.forEach((status, count) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("status", status);
            item.put("name", STATUS_NAMES.getOrDefault(status, status));
            item.put("count", count);
            distribution.add(item);
        });

        return distribution;
    }

    private List<Map<String, Object>> buildHotProducts(List<Product> products) {
        Map<String, BigDecimal> revenueByProduct = orderProductMapper
                .sumRevenueByProduct(MerchantContext.MERCHANT_ID)
                .stream()
                .collect(Collectors.toMap(
                        row -> String.valueOf(row.get("productId")),
                        row -> new BigDecimal(row.get("revenue").toString()),
                        (first, second) -> first));

        List<Product> ranked = products.stream()
                .sorted(Comparator.comparing(
                        (Product product) -> revenueByProduct.getOrDefault(
                                product.getId(), BigDecimal.ZERO),
                        Comparator.reverseOrder()))
                .limit(5)
                .toList();

        List<Map<String, Object>> hotProducts = new ArrayList<>();
        int rank = 1;

        for (Product product : ranked) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("rank", rank++);
            item.put("productId", product.getId());
            item.put("name", product.getName());
            item.put("sales", product.getSales());
            item.put("revenue", revenueByProduct.getOrDefault(
                    product.getId(), BigDecimal.ZERO));
            hotProducts.add(item);
        }

        return hotProducts;
    }

    private List<Map<String, Object>> buildStockWarnings(List<Product> products) {
        return products.stream()
                .filter(product -> (product.getStock() == null ? 0 : product.getStock()) < 10)
                .sorted(Comparator.comparing(
                        product -> product.getStock() == null ? 0 : product.getStock()))
                .limit(5)
                .map(product -> {
                    int stock = product.getStock() == null ? 0 : product.getStock();

                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("productId", product.getId());
                    item.put("name", product.getName());
                    item.put("currentStock", stock);
                    item.put("warningStock", 10);
                    item.put("stockStatus", stock == 0 ? "out" : "low");
                    return item;
                })
                .toList();
    }

    private List<Map<String, Object>> buildRecentOrders(List<Order> orders) {
        List<Order> recent = orders.stream()
                .sorted(Comparator.comparing(Order::getCreatedAt).reversed())
                .limit(5)
                .toList();

        if (recent.isEmpty()) {
            return List.of();
        }

        List<String> orderIds = recent.stream()
                .map(Order::getId)
                .toList();

        Map<String, List<OrderProduct>> productByOrder = orderProductMapper
                .listByOrderIds(MerchantContext.MERCHANT_ID, orderIds)
                .stream()
                .collect(Collectors.groupingBy(OrderProduct::getOrderId));

        List<Map<String, Object>> result = new ArrayList<>();

        for (Order order : recent) {
            List<OrderProduct> orderProducts = productByOrder.getOrDefault(
                    order.getId(), List.of());

            String productSummary = orderProducts.isEmpty()
                    ? "—"
                    : orderProducts.stream()
                            .map(OrderProduct::getName)
                            .distinct()
                            .limit(2)
                            .collect(Collectors.joining("、"));

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", order.getId());
            item.put("orderNo", order.getOrderNo());
            item.put("customerName", order.getCustomerName());
            item.put("productSummary", productSummary);
            item.put("totalAmount", order.getTotalAmount());
            item.put("orderStatus", order.getOrderStatus());
            item.put("createdAt", formatTime(order.getCreatedAt()));
            result.add(item);
        }

        return result;
    }

    private List<String> buildAiInsights(BigDecimal todaySales, long todayOrderCount,
                                         long lowStockCount, long pendingShipmentCount,
                                         List<Map<String, Object>> hotProducts,
                                         List<Order> orders) {
        List<String> insights = new ArrayList<>();

        insights.add("今日销售额 ¥" + todaySales.toPlainString()
                + "，订单 " + todayOrderCount + " 单，整体经营情况良好。");

        if (lowStockCount > 0) {
            insights.add("当前有 " + lowStockCount
                    + " 件低库存商品，建议结合销量及时补货。");
        } else {
            insights.add("当前库存情况正常，暂无低库存预警。");
        }

        if (pendingShipmentCount > 0) {
            insights.add("目前有 " + pendingShipmentCount
                    + " 个待发货订单，建议优先安排打包和发货。");
        }

        if (!hotProducts.isEmpty()) {
            Map<String, Object> top = hotProducts.get(0);
            insights.add("热销商品为「" + top.get("name")
                    + "」，销售额 ¥" + top.get("revenue") + "，可适当增加进货。");
        }

        long afterSaleCount = orders.stream()
                .filter(order -> "afterSale".equals(order.getOrderStatus()))
                .count();

        if (afterSaleCount > 0) {
            insights.add("有 " + afterSaleCount
                    + " 笔订单处于售后处理中，建议跟进处理进度。");
        }

        return insights;
    }

    private long countByStatus(List<Order> orders, String status) {
        return orders.stream()
                .filter(order -> status.equals(order.getOrderStatus()))
                .count();
    }

    private String weekdayName(DayOfWeek dayOfWeek) {
        return switch (dayOfWeek) {
            case MONDAY -> "周一";
            case TUESDAY -> "周二";
            case WEDNESDAY -> "周三";
            case THURSDAY -> "周四";
            case FRIDAY -> "周五";
            case SATURDAY -> "周六";
            case SUNDAY -> "周日";
        };
    }

    private String formatTime(LocalDateTime time) {
        return time == null ? "" : time.format(
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }
}
