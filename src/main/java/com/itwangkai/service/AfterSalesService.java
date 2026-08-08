package com.itwangkai.service;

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
import com.itwangkai.utils.PageUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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

    public Map<String, Object> page(String keyword, String afterSalesType,
                                    String status, int page, int pageSize) {
        List<AfterSales> all = afterSalesMapper.list(MerchantContext.MERCHANT_ID);

        List<AfterSales> filtered = all.stream()
                .filter(item -> matchesKeyword(item, keyword))
                .filter(item -> afterSalesType == null || afterSalesType.isBlank()
                        || afterSalesType.equals(item.getAfterSalesType()))
                .filter(item -> status == null || status.isBlank()
                        || status.equals(item.getStatus()))
                .toList();

        List<AfterSales> rows = PageUtils.page(filtered, page, pageSize).getRows();
        rows.forEach(this::assemble);

        Map<String, Object> statistics = new HashMap<>();
        statistics.put("total", filtered.size());
        statistics.put("pendingCount", countByStatus(filtered, "pending"));
        statistics.put("processingCount",
                countByStatus(filtered, "processing") + countByStatus(filtered, "approved"));
        statistics.put("completedCount", countByStatus(filtered, "completed"));

        return Map.of(
                "statistics", statistics,
                "total", (long) filtered.size(),
                "rows", rows);
    }

    public AfterSales detail(String id) {
        AfterSales afterSales = afterSalesMapper.getById(MerchantContext.MERCHANT_ID, id);

        if (afterSales == null) {
            return null;
        }

        assemble(afterSales);

        return afterSales;
    }

    @Transactional
    public AfterSales updateStatus(String id, String status, String remark, String operator) {
        AfterSales afterSales = afterSalesMapper.getById(MerchantContext.MERCHANT_ID, id);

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
                MerchantContext.MERCHANT_ID, id, status,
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
        timeline.setMerchantId(MerchantContext.MERCHANT_ID);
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

    private void assemble(AfterSales afterSales) {
        Order order = orderMapper.getById(
                MerchantContext.MERCHANT_ID, afterSales.getOrderId());

        if (order != null) {
            afterSales.setOrderNo(order.getOrderNo());
            afterSales.setCustomerName(order.getCustomerName());
            afterSales.setCustomerPhone(order.getCustomerPhone());
        }

        OrderProduct product = orderProductMapper.getById(
                MerchantContext.MERCHANT_ID, afterSales.getOrderProductId());

        afterSales.setProduct(product);
        afterSales.setProcessingTimeline(afterSalesTimelineMapper
                .listByAfterSalesId(MerchantContext.MERCHANT_ID, afterSales.getId()));
    }

    private boolean matchesKeyword(AfterSales item, String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return true;
        }

        String normalized = keyword.trim().toLowerCase(Locale.ROOT);

        String afterSalesNo = item.getAfterSalesNo() == null ? "" : item.getAfterSalesNo().toLowerCase(Locale.ROOT);
        String orderNo = item.getOrderNo() == null ? "" : item.getOrderNo().toLowerCase(Locale.ROOT);
        String customerName = item.getCustomerName() == null ? "" : item.getCustomerName().toLowerCase(Locale.ROOT);
        String productName = item.getProduct() == null || item.getProduct().getName() == null
                ? "" : item.getProduct().getName().toLowerCase(Locale.ROOT);

        return afterSalesNo.contains(normalized)
                || orderNo.contains(normalized)
                || customerName.contains(normalized)
                || productName.contains(normalized);
    }

    private long countByStatus(List<AfterSales> list, String status) {
        return list.stream()
                .filter(item -> status.equals(item.getStatus()))
                .count();
    }
}
