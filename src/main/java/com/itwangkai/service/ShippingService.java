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
import com.itwangkai.utils.PageQuery;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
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

    /**
     * 发货列表分页。
     *
     * <p>候选集合是「待发货 + 已发货」的订单，筛选与分页全部下推到 SQL；
     * 当前页的发货单与商品行用两次批量查询补齐，替代原来对每条订单分别
     * 回查 shipping / logistics_timeline 的 N+1 查询。
     */
    public Map<String, Object> page(String keyword, String shippingStatus,
                                    int page, int pageSize) {
        String merchantId = MerchantContext.merchantId();
        String normalizedKeyword = PageQuery.normalizeKeyword(keyword);

        PageQuery query = PageQuery.of(page, pageSize);

        List<Order> rows = shippingMapper.pageShippingOrders(
                merchantId, normalizedKeyword, shippingStatus,
                query.offset(), query.pageSize());

        fillProducts(rows);
        fillShippingBatch(rows);

        Map<String, Object> aggregate = shippingMapper.shippingStatistics(
                merchantId, normalizedKeyword, shippingStatus);

        long total = longValue(aggregate, "totalCount");
        long pendingShipmentCount = longValue(aggregate, "pendingShipmentCount");
        long shippedCount = longValue(aggregate, "shippedCount");

        int completionRate = total == 0
                ? 0
                : (int) Math.round(shippedCount * 100.0 / total);

        Map<String, Object> statistics = new HashMap<>();
        statistics.put("totalCount", total);
        statistics.put("pendingShipmentCount", pendingShipmentCount);
        statistics.put("shippedCount", shippedCount);
        statistics.put("completionRate", completionRate);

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
        fillShippingBatch(List.of(order));

        return order;
    }

    @Transactional
    public Order ship(String id, String shippingCompany, String trackingNo,
                      String shippingRemark) {
        Order order = orderMapper.getById(MerchantContext.merchantId(), id);

        if (order == null) {
            throw new RuntimeException("订单不存在");
        }

        if (!"pendingShipment".equals(order.getOrderStatus())) {
            throw new RuntimeException("仅待发货订单可以发货");
        }

        // 这两列在 shipping 表里是 NOT NULL。之前不校验，传空就会插库失败，
        // 而失败信息是整段 SQL，前端只能显示一句无用的「发货失败，请稍后重试」。
        if (!StringUtils.hasText(shippingCompany)) {
            throw new IllegalArgumentException("请选择物流公司");
        }

        if (!StringUtils.hasText(trackingNo)) {
            throw new IllegalArgumentException("请填写物流单号");
        }

        trackingNo = trackingNo.trim();

        // shipping 上有唯一索引 uk_shipping_merchant_tracking(merchant_id, tracking_no)：
        // 同一个商家下同一单号只能用一次。先查一次给出可读提示；
        // 并发下两个请求可能同时通过这里，最终仍由唯一索引兜底（见下方 catch）。
        Shipping occupied = shippingMapper.getByTrackingNo(MerchantContext.merchantId(), trackingNo);

        if (occupied != null) {
            Order owner = orderMapper.getById(MerchantContext.merchantId(), occupied.getOrderId());
            String ownerNo = owner == null || owner.getOrderNo() == null
                    ? occupied.getOrderId()
                    : owner.getOrderNo();

            throw new IllegalArgumentException(
                    "物流单号 " + trackingNo + " 已被订单 " + ownerNo + " 使用，请更换单号");
        }

        LocalDateTime now = LocalDateTime.now();
        String shippingId = IdUtils.next("SHP");

        Shipping shipping = new Shipping();
        shipping.setId(shippingId);
        shipping.setMerchantId(MerchantContext.merchantId());
        shipping.setOrderId(id);
        shipping.setShippingCompany(shippingCompany);
        shipping.setTrackingNo(trackingNo);
        shipping.setShippingRemark(shippingRemark == null ? "" : shippingRemark);
        shipping.setShippedAt(now);
        shipping.setCreatedAt(now);
        shipping.setUpdateTime(now);

        try {
            shippingMapper.insert(shipping);
        } catch (DuplicateKeyException e) {
            // 兜底：并发下单号被抢占，或该订单已存在发货单（uk_shipping_order）
            throw new IllegalArgumentException(
                    "该物流单号或该订单已存在发货记录，请刷新后重试");
        }

        orderMapper.updateStatus(
                MerchantContext.merchantId(), id, "shipped", now);

        LogisticsTimeline timeline = new LogisticsTimeline();
        timeline.setId(IdUtils.next("LT"));
        timeline.setMerchantId(MerchantContext.merchantId());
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
                .listByOrderIds(MerchantContext.merchantId(), orderIds)
                .stream()
                .collect(Collectors.groupingBy(OrderProduct::getOrderId));

        orders.forEach(order ->
                order.setProducts(productByOrder.getOrDefault(order.getId(), List.of())));
    }

    /**
     * 批量补齐发货信息：一次查出发货单，再一次性查出所有物流轨迹。
     */
    private void fillShippingBatch(List<Order> orders) {
        if (orders.isEmpty()) {
            return;
        }

        String merchantId = MerchantContext.merchantId();
        List<String> orderIds = orders.stream()
                .map(Order::getId)
                .toList();

        Map<String, Shipping> shippingByOrder = shippingMapper
                .listByOrderIds(merchantId, orderIds)
                .stream()
                .collect(Collectors.toMap(
                        Shipping::getOrderId,
                        Function.identity(),
                        // 同一订单若存在多条发货单，取 id 较大者（后建的发货单）
                        (first, second) -> first.getId().compareTo(second.getId()) >= 0
                                ? first : second));

        List<String> shippingIds = shippingByOrder.values().stream()
                .map(Shipping::getId)
                .toList();

        Map<String, List<LogisticsTimeline>> timelineByShipping = shippingIds.isEmpty()
                ? Map.of()
                : logisticsTimelineMapper.listByShippingIds(merchantId, shippingIds)
                        .stream()
                        .collect(Collectors.groupingBy(LogisticsTimeline::getShippingId));

        orders.forEach(order -> {
            Shipping shipping = shippingByOrder.get(order.getId());

            if (shipping == null) {
                order.setLogisticsTimeline(List.of());
                return;
            }

            order.setShippingCompany(shipping.getShippingCompany());
            order.setTrackingNo(shipping.getTrackingNo());
            order.setShippingRemark(shipping.getShippingRemark());
            order.setShippedAt(shipping.getShippedAt());
            order.setLogisticsTimeline(
                    timelineByShipping.getOrDefault(shipping.getId(), List.of()));
        });
    }

    private static long longValue(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);

        return value instanceof Number number ? number.longValue() : 0L;
    }
}
