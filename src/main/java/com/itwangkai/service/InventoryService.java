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
import com.itwangkai.utils.SortSpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class InventoryService {

    /**
     * 列表可排序字段：前端字段名 -> SQL 列表达式。
     *
     * <p>库存管理页和库存预警页共用一个商品查询 SQL，两边的「当前库存」
     * 列头排序都走这里。stock 允许为 null，与筛选条件保持同一套 coalesce。
     */
    private static final SortSpec SORT_SPEC = SortSpec.of(Map.of(
            "stock", "coalesce(stock, 0)"));


    /** {@code stock_record.reason} 是 {@code varchar(100)}，超长会被 MySQL 截断报错。 */
    private static final int REASON_MAX_LENGTH = 100;

    private static final String TYPE_SET = "set";

    @Autowired
    private ProductMapper productMapper;

    @Autowired
    private StockRecordMapper stockRecordMapper;

    @Autowired
    private NotificationService notificationService;

    /**
     * 库存列表。
     *
     * <p>顶部四个统计数字改由一次聚合查询得出，筛选与分页也全部下推 SQL，
     * 不再为了几个计数把整张商品表读进 JVM。
     */
    public Map<String, Object> inventoryList(String keyword, String stockStatus,
                                             int page, int pageSize,
                                             String sortField, String sortOrder) {
        String merchantId = MerchantContext.merchantId();
        String normalizedKeyword = PageQuery.normalizeKeyword(keyword);

        PageQuery query = PageQuery.of(page, pageSize);
        PageHelper.startPage(query.page(), query.pageSize());

        List<Product> rows = productMapper.listByFilter(
                merchantId, normalizedKeyword, null, stockStatus,
                SORT_SPEC.resolve(sortField, sortOrder, "id"));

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
                                            int page, int pageSize,
                                            String sortField, String sortOrder) {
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
                merchantId, normalizedKeyword, null, stockStatus,
                SORT_SPEC.resolve(sortField, sortOrder, "id"));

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

    /**
     * 库存调整。
     *
     * <p>⚠️ 入参校验必须放在任何写库动作之前。{@code stock_record} 的
     * {@code reason} 是 {@code varchar(100) NOT NULL}、{@code quantity} 是
     * {@code int unsigned}：不先挡住，「没传原因」会在 insert 时撞 NOT NULL
     * 变成一句「数据库操作失败」，超长原因撞截断、负数撞 unsigned 越界，
     * 三种情况用户都看不出到底哪里填错了。
     *
     * <p>⚠️ 商品行必须用 {@code lockById} 加锁读取。库存调整是
     * 「读库存 → 计算 → 写回」三步，普通读会让两个并发调整读到同一个旧值、
     * 后写覆盖先写——一笔加库存凭空蒸发。入参校验放在加锁之前，
     * 让参数错误的请求根本不碰行锁。
     */
    @Transactional
    public Map<String, Object> adjustStock(String productId, String adjustmentType,
                                           Integer quantity, String reason, String operator) {
        validateAdjustment(adjustmentType, quantity, reason);

        Product product = productMapper.lockById(MerchantContext.merchantId(), productId);

        if (product == null) {
            throw new RuntimeException("商品不存在");
        }

        String normalizedReason = reason.trim();

        int before = product.getStock() == null ? 0 : product.getStock();
        int numberQuantity = quantity;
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
        record.setReason(normalizedReason);
        record.setOperator(operator);
        record.setCreatedAt(now);

        stockRecordMapper.insert(record);

        // 跨过预警线（或刚售罄）时给商家一条通知。放在同一事务里：
        // 库存已经改了却不提醒，比多一条通知糟得多。
        notificationService.notifyStockChanged(product, before, after);

        // product 是行锁下读出的行，行锁保证了从读到写之间没人改过它：
        // 直接在实体上落最终值返回，省掉一次回读查询。
        product.setStock(after);
        product.setUpdateTime(now);

        return Map.of("product", product, "record", record);
    }

    /**
     * 库存调整的入参校验。
     *
     * <p>{@code set} 允许 0（把库存清零），加减则必须是正数 —— 负数会让
     * {@code adjustment_label} 写着「增加库存」而实际在减，记录与事实相反。
     */
    private static void validateAdjustment(String adjustmentType, Integer quantity, String reason) {
        if (adjustmentType == null) {
            throw new IllegalArgumentException("调整方式不能为空");
        }

        if (quantity == null) {
            throw new IllegalArgumentException("调整数量不能为空");
        }

        if (TYPE_SET.equals(adjustmentType)) {
            if (quantity < 0) {
                throw new IllegalArgumentException("调整后的库存不能小于 0");
            }
        } else if (quantity <= 0) {
            throw new IllegalArgumentException("调整数量必须大于 0");
        }

        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("调整原因不能为空");
        }

        if (reason.length() > REASON_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "调整原因不能超过 " + REASON_MAX_LENGTH + " 个字符");
        }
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
