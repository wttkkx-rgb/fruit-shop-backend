package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.LogisticsTimelineMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.OrderProductMapper;
import com.itwangkai.mapper.ShippingMapper;
import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.OrderProduct;
import com.itwangkai.pojo.Shipping;
import com.itwangkai.utils.PageUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class OrderService {

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private OrderProductMapper orderProductMapper;

    @Autowired
    private ShippingMapper shippingMapper;

    @Autowired
    private LogisticsTimelineMapper logisticsTimelineMapper;

    public Map<String, Object> page(String keyword, String orderStatus,
                                    String paymentStatus, int page, int pageSize) {
        List<Order> all = orderMapper.list(MerchantContext.MERCHANT_ID);

        List<Order> filtered = all.stream()
                .filter(order -> matchesKeyword(order, keyword))
                .filter(order -> orderStatus == null || orderStatus.isBlank()
                        || orderStatus.equals(order.getOrderStatus()))
                .filter(order -> paymentStatus == null || paymentStatus.isBlank()
                        || paymentStatus.equals(order.getPaymentStatus()))
                .toList();

        List<Order> rows = PageUtils.page(filtered, page, pageSize).getRows();
        fillProducts(rows);

        Map<String, Object> statistics = new HashMap<>();
        statistics.put("totalCount", filtered.size());
        statistics.put("pendingShipmentCount", countByStatus(filtered, "pendingShipment"));
        statistics.put("shippedCount", countByStatus(filtered, "shipped"));
        statistics.put("completedCount", countByStatus(filtered, "completed"));

        return Map.of(
                "statistics", statistics,
                "total", (long) filtered.size(),
                "rows", rows);
    }

    public Order detail(String id) {
        Order order = orderMapper.getById(MerchantContext.MERCHANT_ID, id);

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
                .listByOrderIds(MerchantContext.MERCHANT_ID, orderIds)
                .stream()
                .collect(Collectors.groupingBy(OrderProduct::getOrderId));

        orders.forEach(order ->
                order.setProducts(productByOrder.getOrDefault(order.getId(), List.of())));
    }

    private void fillShipping(Order order) {
        Shipping shipping = shippingMapper.getByOrderId(
                MerchantContext.MERCHANT_ID, order.getId());

        if (shipping == null) {
            order.setLogisticsTimeline(List.of());
            return;
        }

        order.setShippingCompany(shipping.getShippingCompany());
        order.setTrackingNo(shipping.getTrackingNo());
        order.setShippingRemark(shipping.getShippingRemark());
        order.setShippedAt(shipping.getShippedAt());
        order.setLogisticsTimeline(logisticsTimelineMapper.listByShippingId(
                MerchantContext.MERCHANT_ID, shipping.getId()));
    }

    private boolean matchesKeyword(Order order, String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return true;
        }

        String normalized = keyword.trim().toLowerCase(Locale.ROOT);

        String orderNo = order.getOrderNo() == null ? "" : order.getOrderNo().toLowerCase(Locale.ROOT);
        String customerName = order.getCustomerName() == null ? "" : order.getCustomerName().toLowerCase(Locale.ROOT);
        String customerPhone = order.getCustomerPhone() == null ? "" : order.getCustomerPhone().toLowerCase(Locale.ROOT);

        return orderNo.contains(normalized)
                || customerName.contains(normalized)
                || customerPhone.contains(normalized);
    }

    private long countByStatus(List<Order> orders, String status) {
        return orders.stream()
                .filter(order -> status.equals(order.getOrderStatus()))
                .count();
    }
}
