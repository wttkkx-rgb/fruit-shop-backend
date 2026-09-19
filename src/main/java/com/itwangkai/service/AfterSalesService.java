package com.itwangkai.service;

import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AfterSalesMapper;
import com.itwangkai.mapper.AfterSalesTimelineMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.OrderProductMapper;
import com.itwangkai.pojo.AfterSales;
import com.itwangkai.pojo.AfterSalesTimeline;
import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.OrderProduct;
import com.itwangkai.utils.IdUtils;
import com.itwangkai.utils.PageQuery;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AfterSalesService {

    @Autowired
    private AfterSalesMapper afterSalesMapper;

    @Autowired
    private AfterSalesTimelineMapper afterSalesTimelineMapper;

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private OrderProductMapper orderProductMapper;

    /**
     * 售后分页。
     *
     * <p>筛选（含订单号/客户名/商品名模糊匹配）与统计下推 SQL；当前页的订单信息、
     * 商品行、处理时间线改为批量查询，替代原来逐条售后单三次回查的 N+1。
     */
    public Map<String, Object> page(String keyword, String afterSalesType,
                                    String status, int page, int pageSize) {
        String merchantId = MerchantContext.merchantId();
        String normalizedKeyword = PageQuery.normalizeKeyword(keyword);

        PageQuery query = PageQuery.of(page, pageSize);
        PageHelper.startPage(query.page(), query.pageSize());

        List<AfterSales> rows = afterSalesMapper.listByFilter(
                merchantId, normalizedKeyword, afterSalesType, status);

        Page<AfterSales> paged = (Page<AfterSales>) rows;

        assembleBatch(paged.getResult());

        Map<String, Object> aggregate = afterSalesMapper.statisticsByFilter(
                merchantId, normalizedKeyword, afterSalesType, status);

        Map<String, Object> statistics = new HashMap<>();
        statistics.put("total", longValue(aggregate, "total"));
        statistics.put("pendingCount", longValue(aggregate, "pendingCount"));
        statistics.put("processingCount", longValue(aggregate, "processingCount"));
        statistics.put("completedCount", longValue(aggregate, "completedCount"));

        return Map.of(
                "statistics", statistics,
                "total", paged.getTotal(),
                "rows", paged.getResult());
    }

    public AfterSales detail(String id) {
        AfterSales afterSales = afterSalesMapper.getById(MerchantContext.merchantId(), id);

        if (afterSales == null) {
            return null;
        }

        assembleBatch(List.of(afterSales));

        return afterSales;
    }

    @Transactional
    public AfterSales updateStatus(String id, String status, String remark, String operator) {
        AfterSales afterSales = afterSalesMapper.getById(MerchantContext.merchantId(), id);

        if (afterSales == null) {
            throw new RuntimeException("售后申请不存在");
        }

        String current = afterSales.getStatus();
        boolean valid = switch (current) {
            case "pending" -> "processing".equals(status)
                    || "approved".equals(status) || "rejected".equals(status);
            case "processing" -> "approved".equals(status) || "rejected".equals(status);
            case "approved" -> "completed".equals(status);
            default -> false;
        };

        if (!valid) {
            throw new RuntimeException("当前状态不允许变更为 " + status);
        }

        if ("rejected".equals(status) && (remark == null || remark.isBlank())) {
            throw new RuntimeException("拒绝售后申请时必须填写备注");
        }

        LocalDateTime now = LocalDateTime.now();

        afterSalesMapper.updateStatus(
                MerchantContext.merchantId(), id, status,
                remark == null ? "" : remark, now);

        String title = switch (status) {
            case "processing" -> "商家开始处理";
            case "approved" -> "售后申请已通过";
            case "rejected" -> "售后申请已驳回";
            case "completed" -> "售后处理完成";
            default -> "售后状态更新";
        };

        AfterSalesTimeline timeline = new AfterSalesTimeline();
        timeline.setId(IdUtils.next("AST"));
        timeline.setMerchantId(MerchantContext.merchantId());
        timeline.setAfterSalesId(id);
        timeline.setStatus(status);
        timeline.setTitle(title);
        timeline.setRemark(remark == null ? "" : remark);
        timeline.setOperator(operator);
        timeline.setEventTime(now);
        timeline.setCreatedAt(now);

        afterSalesTimelineMapper.insert(timeline);

        return detail(id);
    }

    /**
     * 批量补齐订单信息、商品行与处理时间线。
     */
    private void assembleBatch(List<AfterSales> items) {
        if (items.isEmpty()) {
            return;
        }

        String merchantId = MerchantContext.merchantId();

        List<String> orderIds = items.stream()
                .map(AfterSales::getOrderId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();

        Map<String, Order> orderById = orderIds.isEmpty()
                ? Map.of()
                : orderMapper.listByIds(merchantId, orderIds).stream()
                        .collect(Collectors.toMap(Order::getId, Function.identity(),
                                (first, second) -> first));

        List<String> orderProductIds = items.stream()
                .map(AfterSales::getOrderProductId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();

        Map<String, OrderProduct> productById = orderProductIds.isEmpty()
                ? Map.of()
                : orderProductMapper.listByIds(merchantId, orderProductIds).stream()
                        .collect(Collectors.toMap(OrderProduct::getId, Function.identity(),
                                (first, second) -> first));

        List<String> afterSalesIds = items.stream()
                .map(AfterSales::getId)
                .toList();

        Map<String, List<AfterSalesTimeline>> timelineByAfterSales =
                afterSalesTimelineMapper.listByAfterSalesIds(merchantId, afterSalesIds)
                        .stream()
                        .collect(Collectors.groupingBy(AfterSalesTimeline::getAfterSalesId));

        items.forEach(item -> {
            Order order = orderById.get(item.getOrderId());

            if (order != null) {
                item.setOrderNo(order.getOrderNo());
                item.setCustomerName(order.getCustomerName());
                item.setCustomerPhone(order.getCustomerPhone());
            }

            item.setProduct(productById.get(item.getOrderProductId()));
            item.setProcessingTimeline(
                    timelineByAfterSales.getOrDefault(item.getId(), List.of()));
        });
    }

    private static long longValue(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);

        return value instanceof Number number ? number.longValue() : 0L;
    }
}
