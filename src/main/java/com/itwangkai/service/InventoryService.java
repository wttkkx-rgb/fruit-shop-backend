package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.mapper.StockRecordMapper;
import com.itwangkai.pojo.Product;
import com.itwangkai.pojo.StockRecord;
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
public class InventoryService {

    @Autowired
    private ProductMapper productMapper;

    @Autowired
    private StockRecordMapper stockRecordMapper;

    public Map<String, Object> inventoryList(String keyword, String stockStatus,
                                             int page, int pageSize) {
        List<Product> all = productMapper.list(MerchantContext.MERCHANT_ID);

        long totalStock = all.stream()
                .mapToLong(product -> product.getStock() == null ? 0 : product.getStock())
                .sum();

        long lowStockCount = all.stream()
                .filter(product -> {
                    int stock = product.getStock() == null ? 0 : product.getStock();
                    return stock > 0 && stock < 10;
                })
                .count();

        long outOfStockCount = all.stream()
                .filter(product -> {
                    int stock = product.getStock() == null ? 0 : product.getStock();
                    return stock == 0;
                })
                .count();

        List<Product> filtered = all.stream()
                .filter(product -> matchesKeyword(product, keyword))
                .filter(product -> matchesStockStatus(product, stockStatus))
                .toList();

        Map<String, Object> statistics = new HashMap<>();
        statistics.put("totalProducts", all.size());
        statistics.put("totalStock", totalStock);
        statistics.put("lowStockCount", lowStockCount);
        statistics.put("outOfStockCount", outOfStockCount);

        return Map.of(
                "statistics", statistics,
                "total", (long) filtered.size(),
                "rows", PageUtils.page(filtered, page, pageSize).getRows());
    }

    public Map<String, Object> lowStockList(String keyword, String warningStatus,
                                            int page, int pageSize) {
        List<Product> all = productMapper.list(MerchantContext.MERCHANT_ID);

        List<Product> warningProducts = all.stream()
                .filter(product -> {
                    int stock = product.getStock() == null ? 0 : product.getStock();
                    return stock < 10;
                })
                .filter(product -> matchesKeyword(product, keyword))
                .filter(product -> matchesWarningStatus(product, warningStatus))
                .toList();

        long lowStockCount = warningProducts.stream()
                .filter(product -> {
                    int stock = product.getStock() == null ? 0 : product.getStock();
                    return stock > 0;
                })
                .count();

        long outOfStockCount = warningProducts.stream()
                .filter(product -> {
                    int stock = product.getStock() == null ? 0 : product.getStock();
                    return stock == 0;
                })
                .count();

        Map<String, Object> statistics = new HashMap<>();
        statistics.put("totalWarningCount", warningProducts.size());
        statistics.put("lowStockCount", lowStockCount);
        statistics.put("outOfStockCount", outOfStockCount);

        return Map.of(
                "statistics", statistics,
                "total", (long) warningProducts.size(),
                "rows", PageUtils.page(warningProducts, page, pageSize).getRows());
    }

    @Transactional
    public Map<String, Object> adjustStock(String productId, String adjustmentType,
                                           Integer quantity, String reason, String operator) {
        Product product = productMapper.getById(MerchantContext.MERCHANT_ID, productId);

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

        productMapper.updateStock(MerchantContext.MERCHANT_ID, productId, after, now);

        String label = switch (adjustmentType) {
            case "increase" -> "增加库存";
            case "decrease" -> "减少库存";
            default -> "直接设置";
        };

        StockRecord record = new StockRecord();
        record.setId(IdUtils.next("SR"));
        record.setMerchantId(MerchantContext.MERCHANT_ID);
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

        Product updated = productMapper.getById(MerchantContext.MERCHANT_ID, productId);

        return Map.of("product", updated, "record", record);
    }

    public Map<String, Object> records(String productId, int page, int pageSize) {
        Product product = productMapper.getById(MerchantContext.MERCHANT_ID, productId);

        if (product == null) {
            throw new RuntimeException("商品不存在");
        }

        List<StockRecord> records = stockRecordMapper.listByProduct(
                MerchantContext.MERCHANT_ID, productId);

        return Map.of(
                "product", product,
                "total", (long) records.size(),
                "rows", PageUtils.page(records, page, pageSize).getRows());
    }

    private boolean matchesKeyword(Product product, String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return true;
        }

        String normalized = keyword.trim().toLowerCase(Locale.ROOT);
        String name = product.getName() == null ? "" : product.getName().toLowerCase(Locale.ROOT);
        String id = product.getId() == null ? "" : product.getId().toLowerCase(Locale.ROOT);

        return name.contains(normalized) || id.contains(normalized);
    }

    private boolean matchesStockStatus(Product product, String stockStatus) {
        if (stockStatus == null || stockStatus.isBlank()) {
            return true;
        }

        int stock = product.getStock() == null ? 0 : product.getStock();

        return switch (stockStatus) {
            case "normal" -> stock >= 10;
            case "low" -> stock > 0 && stock < 10;
            case "out" -> stock == 0;
            default -> true;
        };
    }

    private boolean matchesWarningStatus(Product product, String warningStatus) {
        if (warningStatus == null || warningStatus.isBlank()) {
            return true;
        }

        int stock = product.getStock() == null ? 0 : product.getStock();

        return switch (warningStatus) {
            case "low" -> stock > 0;
            case "out" -> stock == 0;
            default -> true;
        };
    }
}
