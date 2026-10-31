package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AfterSalesMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.mapper.ShippingMapper;
import com.itwangkai.mapper.StockRecordMapper;
import com.itwangkai.pojo.AfterSales;
import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.Product;
import com.itwangkai.pojo.Shipping;
import com.itwangkai.pojo.StockRecord;
import com.itwangkai.utils.IdUtils;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** AI 写工具执行器：校验参数并更新业务表，返回 JSON 结果。 */
@Service
public class AiActionExecutor {

    private static final Set<String> ORDER_STATUSES = Set.of("shipped", "completed", "cancelled");
    private static final Set<String> AFTER_SALES_STATUSES = Set.of("approved", "rejected", "completed");
    private static final Set<String> PRODUCT_STATUSES = Set.of("onSale", "offSale");

    /**
     * 订单状态机：当前状态 → 允许流转到的目标状态集合。
     *
     * <p>AI 提案是订单状态变更的<b>唯一入口</b>（后端没有手动改状态的接口），
     * 因此这道校验就是订单状态机的全部。规则与线下水果店一致：
     * 待付款只能取消；待发货可发货或取消；已发货只能完成；
     * 已完成、已取消、售后中都是终态，不允许再流转——
     * 没有「把已完成订单改回已发货」这种时光倒流。
     */
    private static final Map<String, Set<String>> ORDER_TRANSITIONS = Map.of(
            "pendingPayment", Set.of("cancelled"),
            "pendingShipment", Set.of("shipped", "cancelled"),
            "shipped", Set.of("completed"));

    private final ProductMapper productMapper;
    private final OrderMapper orderMapper;
    private final AfterSalesMapper afterSalesMapper;
    private final ShippingMapper shippingMapper;
    private final StockRecordMapper stockRecordMapper;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AiActionExecutor(ProductMapper productMapper, OrderMapper orderMapper,
                            AfterSalesMapper afterSalesMapper, ShippingMapper shippingMapper,
                            StockRecordMapper stockRecordMapper) {
        this.productMapper = productMapper;
        this.orderMapper = orderMapper;
        this.afterSalesMapper = afterSalesMapper;
        this.shippingMapper = shippingMapper;
        this.stockRecordMapper = stockRecordMapper;
    }

    /**
     * 执行 AI 写工具。
     *
     * <p>事务边界说明：各个 {@code case} 分支内部有数据库写操作，直接写
     * {@code @Transactional} 在这里是<b>无效</b>的——switch 表达式调用的是同类私有方法，
     * 不经过 Spring 代理，AOP 不会织入。事务统一由调用方
     * {@code AiActionController.confirm} 声明，保证「执行工具 + 回写提案状态 +
     * 插入结果消息」三步同生共死。
     *
     * <p>因此本方法要求调用方已开启事务；若被直接调用（如单元测试），
     * 则退化为逐语句自动提交，与加注解前的实际行为一致。
     */
    public String execute(String toolName, Map<String, Object> args, String operator) {
        return switch (toolName) {
            case "update_stock" -> updateStock(args, operator);
            case "ship_order" -> shipOrder(args);
            case "update_order_status" -> updateOrderStatus(args);
            case "process_after_sales" -> processAfterSales(args);
            case "update_product_status" -> updateProductStatus(args);
            case "update_product_price" -> updateProductPrice(args);
            default -> throw new IllegalArgumentException("未知写工具: " + toolName);
        };
    }

    private String updateStock(Map<String, Object> args, String operator) {
        String productId = required(args, "productId");
        int newStock = requiredInt(args, "newStock");
        if (newStock < 0) {
            throw new IllegalArgumentException("库存不能为负数");
        }

        // 事务由 AiActionController.confirm 开启，这里可以安全地加行锁：
        // 避免「读库存 → 记录前后值 → 写回」与手动库存调整并发时互相覆盖。
        Product product = productMapper.lockById(MerchantContext.merchantId(), productId);
        if (product == null) {
            throw new IllegalArgumentException("商品不存在: " + productId);
        }

        LocalDateTime now = LocalDateTime.now();
        int beforeStock = product.getStock() == null ? 0 : product.getStock();

        productMapper.updateStock(MerchantContext.merchantId(), productId, newStock, now);

        StockRecord record = new StockRecord();
        record.setId(IdUtils.next("STK"));
        record.setMerchantId(MerchantContext.merchantId());
        record.setProductId(productId);
        record.setProductName(product.getName());
        record.setAdjustmentType("set");
        record.setAdjustmentLabel("直接设置");
        record.setQuantity(newStock - beforeStock);
        record.setBeforeStock(beforeStock);
        record.setAfterStock(newStock);
        record.setReason(str(args.get("reason")) == null ? "AI 助手调整" : str(args.get("reason")));
        record.setOperator(operator == null ? "AI 助手" : operator);
        record.setCreatedAt(now);
        stockRecordMapper.insert(record);

        return json(Map.of(
                "productId", productId,
                "productName", product.getName(),
                "beforeStock", beforeStock,
                "afterStock", newStock));
    }

    private String shipOrder(Map<String, Object> args) {
        String orderId = required(args, "orderId");
        String company = required(args, "shippingCompany");
        Order order = requireOrder(orderId);
        if (!"pendingShipment".equals(order.getOrderStatus())) {
            throw new IllegalArgumentException("订单状态不是待发货，无法发货");
        }
        LocalDateTime now = LocalDateTime.now();
        Shipping shipping = new Shipping();
        shipping.setId(IdUtils.next("SHIP"));
        shipping.setMerchantId(MerchantContext.merchantId());
        shipping.setOrderId(orderId);
        shipping.setShippingCompany(company);
        shipping.setTrackingNo(str(args.get("trackingNo")));
        shipping.setShippedAt(now);
        shipping.setCreatedAt(now);
        shipping.setUpdateTime(now);
        shippingMapper.insert(shipping);
        orderMapper.updateStatus(MerchantContext.merchantId(), orderId, "shipped", now);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("orderId", orderId);
        result.put("orderNo", order.getOrderNo() == null ? "" : order.getOrderNo());
        result.put("shippingCompany", company);
        result.put("trackingNo", shipping.getTrackingNo() == null ? "" : shipping.getTrackingNo());
        result.put("shippedAt", now.toString());
        return json(result);
    }

    private String updateOrderStatus(Map<String, Object> args) {
        String orderId = required(args, "orderId");
        String status = required(args, "status");
        if (!ORDER_STATUSES.contains(status)) {
            throw new IllegalArgumentException("非法订单状态: " + status);
        }
        Order order = requireOrder(orderId);
        String current = order.getOrderStatus();

        // 终态与未定义流转一律拒绝：提案虽然要人确认，但执行器不能
        // 把「已完成」的订单再改回「已发货」——确认的是操作，不是倒流。
        Set<String> allowed = ORDER_TRANSITIONS.get(current == null ? "" : current);

        if (allowed == null || !allowed.contains(status)) {
            throw new IllegalArgumentException(
                    "订单当前状态为 " + current + "，不允许变更为 " + status);
        }

        orderMapper.updateStatus(MerchantContext.merchantId(), orderId, status, LocalDateTime.now());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("orderId", orderId);
        result.put("orderNo", order.getOrderNo() == null ? "" : order.getOrderNo());
        result.put("status", status);
        return json(result);
    }

    private String processAfterSales(Map<String, Object> args) {
        String afterSalesId = required(args, "afterSalesId");
        String status = required(args, "status");
        if (!AFTER_SALES_STATUSES.contains(status)) {
            throw new IllegalArgumentException("非法售后状态: " + status);
        }
        AfterSales afterSales = afterSalesMapper.getById(MerchantContext.merchantId(), afterSalesId);
        if (afterSales == null) {
            throw new IllegalArgumentException("售后申请不存在");
        }
        afterSalesMapper.updateStatus(MerchantContext.merchantId(), afterSalesId, status,
                str(args.get("remark")), LocalDateTime.now());
        return json(Map.of("afterSalesId", afterSalesId, "status", status));
    }

    private String updateProductStatus(Map<String, Object> args) {
        String productId = required(args, "productId");
        String status = required(args, "status");
        if (!PRODUCT_STATUSES.contains(status)) {
            throw new IllegalArgumentException("非法商品状态: " + status);
        }
        Product product = requireProduct(productId);
        productMapper.updateStatus(MerchantContext.merchantId(), productId, status, LocalDateTime.now());
        return json(Map.of("productId", productId, "name", product.getName(), "status", status));
    }

    private String updateProductPrice(Map<String, Object> args) {
        String productId = required(args, "productId");
        double price = requiredDouble(args, "price");
        if (price <= 0) {
            throw new IllegalArgumentException("价格必须大于 0");
        }
        Product product = requireProduct(productId);
        BigDecimal newPrice = BigDecimal.valueOf(price).setScale(2, RoundingMode.HALF_UP);

        // 必须走只触碰 price / update_time 的专用语句：全列 UPDATE 会把
        // 读出来的旧行整行写回，并发的库存调整会被这次改价悄悄覆盖掉。
        int affected = productMapper.updatePrice(MerchantContext.merchantId(), productId,
                newPrice, LocalDateTime.now());

        if (affected != 1) {
            throw new IllegalArgumentException("商品不存在或价格未变更: " + productId);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("productId", productId);
        result.put("name", product.getName());
        result.put("price", newPrice);
        return json(result);
    }

    private Product requireProduct(String productId) {
        Product product = productMapper.getById(MerchantContext.merchantId(), productId);
        if (product == null) {
            throw new IllegalArgumentException("商品不存在: " + productId);
        }
        return product;
    }

    private Order requireOrder(String orderId) {
        Order order = orderMapper.getById(MerchantContext.merchantId(), orderId);
        if (order == null) {
            throw new IllegalArgumentException("订单不存在: " + orderId);
        }
        return order;
    }

    private static String required(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null || String.valueOf(value).isBlank()) {
            throw new IllegalArgumentException("缺少参数: " + key);
        }
        return String.valueOf(value);
    }

    private static int requiredInt(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException("参数必须是数字: " + key);
        }
        return number.intValue();
    }

    private static double requiredDouble(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException("参数必须是数字: " + key);
        }
        return number.doubleValue();
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("结果序列化失败", e);
        }
    }
}
