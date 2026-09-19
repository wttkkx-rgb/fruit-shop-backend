package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AfterSalesMapper;
import com.itwangkai.mapper.CustomerMapper;
import com.itwangkai.mapper.LogisticsTimelineMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.mapper.ShippingMapper;
import com.itwangkai.pojo.Product;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** AI 只读工具执行器：查询真实数据并返回 JSON 字符串。 */
@Service
public class AiQueryService {

    private final ProductMapper productMapper;
    private final OrderMapper orderMapper;
    private final AfterSalesMapper afterSalesMapper;
    private final CustomerMapper customerMapper;
    private final ShippingMapper shippingMapper;
    private final LogisticsTimelineMapper logisticsTimelineMapper;
    private final AiAnalyticsService analyticsService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AiQueryService(ProductMapper productMapper, OrderMapper orderMapper,
                          AfterSalesMapper afterSalesMapper, CustomerMapper customerMapper,
                          ShippingMapper shippingMapper, LogisticsTimelineMapper logisticsTimelineMapper,
                          AiAnalyticsService analyticsService) {
        this.productMapper = productMapper;
        this.orderMapper = orderMapper;
        this.afterSalesMapper = afterSalesMapper;
        this.customerMapper = customerMapper;
        this.shippingMapper = shippingMapper;
        this.logisticsTimelineMapper = logisticsTimelineMapper;
        this.analyticsService = analyticsService;
    }

    /**
     * 执行只读工具并返回 JSON 字符串。
     *
     * <p>保留此方法兼容既有调用点。迁移到 LangChain4j 后新的调用链走
     * {@link #queryData(String, Map)}——由 {@code AiLlmTools} 拿到结构化对象后统一
     * 序列化，避免「先序列化再被外层反序列化」的二次转换。
     */
    public String query(String toolName, Map<String, Object> args) {
        try {
            return objectMapper.writeValueAsString(queryData(toolName, args));
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("只读工具执行失败: " + e.getMessage(), e);
        }
    }

    /**
     * 执行只读工具，返回<b>结构化对象</b>（未序列化）。
     *
     * <p>返回类型是 {@code Object}，因为各工具的数据形状本就不同：概览是
     * {@code Map}，列表类工具返回 {@code List<Map>}，统一交给调用方决定如何序列化。
     */
    public Object queryData(String toolName, Map<String, Object> args) {
        try {
            return switch (toolName) {
                case "query_overview" -> analyticsService.todayOverview();
                case "query_inventory" -> inventory(args);
                case "query_hot_products" -> analyticsService.hotProducts();
                case "query_orders" -> orders(args);
                case "query_after_sales" -> afterSales(args);
                case "query_products" -> products(args);
                case "query_customers" -> customers(args);
                case "query_logistics" -> analyticsService.logisticsRisk();
                default -> throw new IllegalArgumentException("未知只读工具: " + toolName);
            };
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("只读工具执行失败: " + e.getMessage(), e);
        }
    }

    private List<Map<String, Object>> inventory(Map<String, Object> args) {
        String keyword = str(args.get("keyword"));
        return productMapper.list(MerchantContext.merchantId()).stream()
                .filter(p -> keyword == null || p.getName().toLowerCase().contains(keyword.toLowerCase()))
                .sorted((a, b) -> Integer.compare(stock(a), stock(b)))
                .limit(20)
                .map(p -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", p.getId());
                    row.put("name", p.getName());
                    row.put("category", p.getCategory());
                    row.put("price", money(p.getPrice()));
                    row.put("stock", stock(p));
                    row.put("status", p.getStatus());
                    return row;
                })
                .toList();
    }

    private List<Map<String, Object>> orders(Map<String, Object> args) {
        String status = str(args.get("status"));
        return orderMapper.list(MerchantContext.merchantId()).stream()
                .filter(o -> status == null || status.equals(o.getOrderStatus()))
                .limit(20)
                .map(o -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", o.getId());
                    row.put("orderNo", o.getOrderNo());
                    row.put("customerName", o.getCustomerName());
                    row.put("totalAmount", money(o.getTotalAmount()));
                    row.put("status", o.getOrderStatus());
                    row.put("createdAt", o.getCreatedAt() == null ? null : o.getCreatedAt().toString());
                    return row;
                })
                .toList();
    }

    private List<Map<String, Object>> afterSales(Map<String, Object> args) {
        String status = str(args.get("status"));
        return afterSalesMapper.list(MerchantContext.merchantId()).stream()
                .filter(a -> status == null || status.equals(a.getStatus()))
                .limit(20)
                .map(a -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", a.getId());
                    row.put("afterSalesNo", a.getAfterSalesNo());
                    row.put("orderNo", a.getOrderNo());
                    row.put("type", a.getAfterSalesType());
                    row.put("reason", a.getReason());
                    row.put("status", a.getStatus());
                    row.put("refundAmount", money(a.getRefundAmount()));
                    return row;
                })
                .toList();
    }

    private List<Map<String, Object>> products(Map<String, Object> args) {
        String keyword = str(args.get("keyword"));
        return productMapper.list(MerchantContext.merchantId()).stream()
                .filter(p -> keyword == null || p.getName().toLowerCase().contains(keyword.toLowerCase()))
                .limit(20)
                .map(p -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", p.getId());
                    row.put("name", p.getName());
                    row.put("category", p.getCategory());
                    row.put("price", money(p.getPrice()));
                    row.put("stock", stock(p));
                    row.put("status", p.getStatus());
                    return row;
                })
                .toList();
    }

    private List<Map<String, Object>> customers(Map<String, Object> args) {
        String keyword = str(args.get("keyword"));
        return customerMapper.list(MerchantContext.merchantId()).stream()
                .filter(c -> keyword == null
                        || (c.getName() != null && c.getName().toLowerCase().contains(keyword.toLowerCase()))
                        || (c.getPhone() != null && c.getPhone().contains(keyword)))
                .limit(20)
                .map(c -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", c.getId());
                    row.put("name", c.getName());
                    row.put("phone", c.getPhone());
                    row.put("city", c.getCity());
                    row.put("memberLevel", c.getMemberLevel());
                    return row;
                })
                .toList();
    }

    private static String str(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        return String.valueOf(value);
    }

    private static int stock(Product product) {
        return product.getStock() == null ? 0 : product.getStock();
    }

    private static String money(BigDecimal value) {
        return value == null ? "0.00" : value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
