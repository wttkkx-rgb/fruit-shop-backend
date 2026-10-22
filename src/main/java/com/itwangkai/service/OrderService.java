package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.LogisticsTimelineMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.OrderProductMapper;
import com.itwangkai.mapper.ShippingMapper;
import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.OrderProduct;
import com.itwangkai.pojo.Shipping;
import com.itwangkai.utils.PageQuery;
import com.itwangkai.utils.SortSpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class OrderService {

    /** 列表可排序字段：前端字段名 -> SQL 列表达式。 */
    private static final SortSpec SORT_SPEC = SortSpec.of(Map.of(
            "totalAmount", "total_amount"));

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private OrderProductMapper orderProductMapper;

    @Autowired
    private ShippingMapper shippingMapper;

    @Autowired
    private LogisticsTimelineMapper logisticsTimelineMapper;

    /**
     * 订单分页。
     *
     * <p>筛选与统计全部下推到 SQL：原来先 {@code orderMapper.list()} 取全量再在
     * 内存里 filter + subList，订单量上来后既是慢查询也是内存放大。
     */
    public Map<String, Object> page(String keyword, String orderStatus,
                                    String paymentStatus, int page, int pageSize,
                                    String sortField, String sortOrder) {
        String merchantId = MerchantContext.merchantId();
        String normalizedKeyword = PageQuery.normalizeKeyword(keyword);

        PageQuery query = PageQuery.of(page, pageSize);

        // 排序下推 SQL：列头排序对全量数据生效，而不是只排当前页
        String orderBy = SORT_SPEC.resolve(sortField, sortOrder, "id");

        List<Order> rows = orderMapper.listByFilter(
                merchantId, normalizedKeyword, orderStatus, paymentStatus,
                query.offset(), query.pageSize(), orderBy);

        fillProducts(rows);

        Map<String, Object> statistics = new HashMap<>();
        long total = orderMapper.countByFilter(
                merchantId, normalizedKeyword, orderStatus, paymentStatus);
        statistics.put("totalCount", total);
        statistics.put("pendingShipmentCount", orderMapper.countByFilterAndStatus(
                merchantId, normalizedKeyword, "pendingShipment", paymentStatus, orderStatus));
        statistics.put("shippedCount", orderMapper.countByFilterAndStatus(
                merchantId, normalizedKeyword, "shipped", paymentStatus, orderStatus));
        statistics.put("completedCount", orderMapper.countByFilterAndStatus(
                merchantId, normalizedKeyword, "completed", paymentStatus, orderStatus));

        return Map.of(
                "statistics", statistics,
                "total", total,
                "rows", rows);
    }

    public Order detail(String id) {
        Order order = orderMapper.getById(MerchantContext.merchantId(), id);

        if (order == null) {
            return null;
        }

        fillProducts(List.of(order));
        fillShipping(order);

        return order;
    }

    private void fillProducts(List<Order> orders) {
        if (orders.isEmpty()) {
            return;
        }

        List<String> orderIds = orders.stream()
                .map(Order::getId)
                .toList();

        Map<String, List<OrderProduct>> productByOrder = orderProductMapper
                .listByOrderIds(MerchantContext.merchantId(), orderIds)
                .stream()
                .collect(Collectors.groupingBy(OrderProduct::getOrderId));

        orders.forEach(order ->
                order.setProducts(productByOrder.getOrDefault(order.getId(), List.of())));
    }

    private void fillShipping(Order order) {
        Shipping shipping = shippingMapper.getByOrderId(
                MerchantContext.merchantId(), order.getId());

        if (shipping == null) {
            order.setLogisticsTimeline(List.of());
            return;
        }

        order.setShippingCompany(shipping.getShippingCompany());
        order.setTrackingNo(shipping.getTrackingNo());
        order.setShippingRemark(shipping.getShippingRemark());
        order.setShippedAt(shipping.getShippedAt());
        order.setLogisticsTimeline(logisticsTimelineMapper.listByShippingId(
                MerchantContext.merchantId(), shipping.getId()));
    }
}
