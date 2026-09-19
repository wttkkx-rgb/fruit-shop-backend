package com.itwangkai.service;

import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.mapper.StockRecordMapper;
import com.itwangkai.pojo.Product;
import com.itwangkai.pojo.StockRecord;
import com.itwangkai.utils.IdUtils;
import com.itwangkai.utils.PageQuery;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class InventoryService {

    @Autowired
    private ProductMapper productMapper;

    @Autowired
    private StockRecordMapper stockRecordMapper;

    /**
     * 库存列表。
     *
     * <p>顶部四个统计数字改由一次聚合查询得出，筛选与分页也全部下推 SQL，
     * 不再为了几个计数把整张商品表读进 JVM。
     */
    public Map<String, Object> inventoryList(String keyword, String stockStatus,
                                             int page, int pageSize) {
        String merchantId = MerchantContext.merchantId();
        String normalizedKeyword = PageQuery.normalizeKeyword(keyword);

        PageQuery query = PageQuery.of(page, pageSize);
        PageHelper.startPage(query.page(), query.pageSize());

        List<Product> rows = productMapper.listByFilter(
                merchantId, normalizedKeyword, null, stockStatus);

        Page<Product> paged = (Page<Product>) rows;

        Map<String, Object> aggregate = productMapper.inventoryStatistics(merchantId);

        Map<String, Object> statistics = new HashMap<>();
        statistics.put("totalProducts", longValue(aggregate, "totalProducts"));
        statistics.put("totalStock", longValue(aggregate, "totalStock"));
        statistics.put("lowStockCount", longValue(aggregate, "lowStockCount"));
        statistics.put("outOfStockCount", longValue(aggregate, "outOfStockCount"));

        return Map.of(
                "statistics", statistics,
                "total", paged.getTotal(),
                "rows", paged.getResult());
    }

    /**
     * 库存预警列表：库存小于阈值的商品，可按「低库存 / 已售罄」再筛选。
     *
     * <p>统计口径以「预警集合」为分母（低库存数 + 售罄数 = 预警总数），
     * 因此这里用两次 COUNT 得出，而不是先取全量再在内存里数。
     */
    public Map<String, Object> lowStockList(String keyword, String warningStatus,
                                            int page, int pageSize) {
        String merchantId = MerchantContext.merchantId();
        String normalizedKeyword = PageQuery.normalizeKeyword(keyword);

        // warningStatus 的 low 表示「有库存但低于阈值」，与商品页的 stockStatus
        // 语义不同，这里映射成 stockStatus=low 交给同一个 SQL 处理
        String stockStatus = switch (warningStatus == null ? "" : warningStatus) {
            case "low" -> "low";
            case "out" -> "out";
            default -> "warning";
        };

        PageQuery query = PageQuery.of(page, pageSize);
        PageHelper.startPage(query.page(), query.pageSize());

        List<Product> rows = productMapper.listByFilter(
                merchantId, normalizedKeyword, null, stockStatus);

        Page<Product> paged = (Page<Product>) rows;

        long lowStockCount = warningStatus == null || warningStatus.isBlank()
                || "low".equals(warningStatus)
                ? productMapper.countByFilter(merchantId, normalizedKeyword, null, "low")
                : 0;
        long outOfStockCount = warningStatus == null || warningStatus.isBlank()
                || "out".equals(warningStatus)
                ? productMapper.countByFilter(merchantId, normalizedKeyword, null, "out")
                : 0;

        Map<String, Object> statistics = new HashMap<>();
        statistics.put("totalWarningCount", lowStockCount + outOfStockCount);
        statistics.put("lowStockCount", lowStockCount);
        statistics.put("outOfStockCount", outOfStockCount);

        return Map.of(
                "statistics", statistics,
                "total", paged.getTotal(),
                "rows", paged.getResult());
    }

    @Transactional
    public Map<String, Object> adjustStock(String productId, String adjustmentType,
                                           Integer quantity, String reason, String operator) {
        Product product = productMapper.getById(MerchantContext.merchantId(), productId);

        if (product == null) {
            throw new RuntimeException("商品不存在");
        }

        int before = product.getStock() == null ? 0 : product.getStock();
        int numberQuantity = quantity == null ? 0 : quantity;
        int after;

        switch (adjustmentType) {
            case "increase" -> after = before + numberQuantity;
            case "decrease" -> after = before - numberQuantity;
            case "set" -> after = numberQuantity;
            default -> throw new RuntimeException("调整方式不合法");
        }

        if (after < 0) {
            throw new RuntimeException("调整后的库存不能小于 0");
        }

        LocalDateTime now = LocalDateTime.now();

        productMapper.updateStock(MerchantContext.merchantId(), productId, after, now);

        String label = switch (adjustmentType) {
            case "increase" -> "增加库存";
            case "decrease" -> "减少库存";
            default -> "直接设置";
        };

        StockRecord record = new StockRecord();
        record.setId(IdUtils.next("SR"));
        record.setMerchantId(MerchantContext.merchantId());
        record.setProductId(productId);
        record.setProductName(product.getName());
        record.setAdjustmentType(adjustmentType);
        record.setAdjustmentLabel(label);
        record.setQuantity(numberQuantity);
        record.setBeforeStock(before);
        record.setAfterStock(after);
        record.setReason(reason);
        record.setOperator(operator);
        record.setCreatedAt(now);

        stockRecordMapper.insert(record);

        Product updated = productMapper.getById(MerchantContext.merchantId(), productId);

        return Map.of("product", updated, "record", record);
    }

    /**
     * 某商品的库存变动记录。
     *
     * <p>原实现把该商品的全部记录读进内存后再 subList，改为 PageHelper + count。
     */
    public Map<String, Object> records(String productId, int page, int pageSize) {
        Product product = productMapper.getById(MerchantContext.merchantId(), productId);

        if (product == null) {
            throw new RuntimeException("商品不存在");
        }

        PageQuery query = PageQuery.of(page, pageSize);
        PageHelper.startPage(query.page(), query.pageSize());

        List<StockRecord> records = stockRecordMapper.listByProduct(
                MerchantContext.merchantId(), productId);

        Page<StockRecord> paged = (Page<StockRecord>) records;

        return Map.of(
                "product", product,
                "total", paged.getTotal(),
                "rows", paged.getResult());
    }

    private static long longValue(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);

        return value instanceof Number number ? number.longValue() : 0L;
    }
}
