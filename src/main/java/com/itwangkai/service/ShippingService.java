package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.LogisticsTimelineMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.OrderProductMapper;
import com.itwangkai.mapper.ShippingMapper;
import com.itwangkai.pojo.LogisticsTimeline;
import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.OrderProduct;
import com.itwangkai.pojo.Shipping;
import com.itwangkai.utils.IdUtils;
import com.itwangkai.utils.PageUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class ShippingService {

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private OrderProductMapper orderProductMapper;

    @Autowired
    private ShippingMapper shippingMapper;

    @Autowired
    private LogisticsTimelineMapper logisticsTimelineMapper;

    public Map<String, Object> page(String keyword, String shippingStatus,
                                    int page, int pageSize) {
        List<Order> shippingOrders = orderMapper.list(MerchantContext.MERCHANT_ID).stream()
                .filter(order -> "pendingShipment".equals(order.getOrderStatus())
                        || "shipped".equals(order.getOrderStatus()))
                .filter(order -> matchesKeyword(order, keyword))
                .filter(order -> shippingStatus == null || shippingStatus.isBlank()
                        || shippingStatus.equals(order.getOrderStatus()))
                .toList();

        List<Order> rows = PageUtils.page(shippingOrders, page, pageSize).getRows();
        fillProducts(rows);
        rows.forEach(this::fillShipping);

        long pendingShipmentCount = shippingOrders.stream()
                .filter(order -> "pendingShipment".equals(order.getOrderStatus()))
                .count();

        long shippedCount = shippingOrders.stream()
                .filter(order -> "shipped".equals(order.getOrderStatus()))
                .count();

        int completionRate = shippingOrders.isEmpty()
                ? 0
                : (int) Math.round(shippedCount * 100.0 / shippingOrders.size());

        Map<String, Object> statistics = new HashMap<>();
        statistics.put("totalCount", shippingOrders.size());
        statistics.put("pendingShipmentCount", pendingShipmentCount);
        statistics.put("shippedCount", shippedCount);
        statistics.put("completionRate", completionRate);

        return Map.of(
                "statistics", statistics,
                "total", (long) shippingOrders.size(),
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

    @Transactional
    public Order ship(String id, String shippingCompany, String trackingNo,
                      String shippingRemark) {
        Order order = orderMapper.getById(MerchantContext.MERCHANT_ID, id);

        if (order == null) {
            throw new RuntimeException("订单不存在");
        }

        if (!"pendingShipment".equals(order.getOrderStatus())) {
            throw new RuntimeException("仅待发货订单可以发货");
        }

        LocalDateTime now = LocalDateTime.now();
        String shippingId = IdUtils.next("SHP");

        Shipping shipping = new Shipping();
        shipping.setId(shippingId);
        shipping.setMerchantId(MerchantContext.MERCHANT_ID);
        shipping.setOrderId(id);
        shipping.setShippingCompany(shippingCompany);
        shipping.setTrackingNo(trackingNo);
        shipping.setShippingRemark(shippingRemark == null ? "" : shippingRemark);
        shipping.setShippedAt(now);
        shipping.setCreatedAt(now);
        shipping.setUpdateTime(now);

        shippingMapper.insert(shipping);

        orderMapper.updateStatus(
                MerchantContext.MERCHANT_ID, id, "shipped", now);

        LogisticsTimeline timeline = new LogisticsTimeline();
        timeline.setId(IdUtils.next("LT"));
        timeline.setMerchantId(MerchantContext.MERCHANT_ID);
        timeline.setShippingId(shippingId);
        timeline.setTitle("商家已发货");
        timeline.setDescription(shippingCompany + "，运单号：" + trackingNo);
        timeline.setEventTime(now);
        timeline.setCreatedAt(now);

        logisticsTimelineMapper.insert(timeline);

        return detail(id);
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
}
