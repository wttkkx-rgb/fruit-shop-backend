package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.pojo.PageResult;
import com.itwangkai.pojo.Product;
import com.itwangkai.utils.IdUtils;
import com.itwangkai.utils.PageUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

@Service
public class ProductService {

    @Autowired
    private ProductMapper productMapper;

    public PageResult<Product> page(String keyword, String status,
                                   String stockStatus, int page, int pageSize) {
        List<Product> products = productMapper.list(MerchantContext.MERCHANT_ID);

        List<Product> filtered = products.stream()
                .filter(product -> matchesKeyword(product, keyword))
                .filter(product -> status == null || status.isBlank()
                        || status.equals(product.getStatus()))
                .filter(product -> matchesStockStatus(product, stockStatus))
                .toList();

        return PageUtils.page(filtered, page, pageSize);
    }

    public Product getById(String id) {
        return productMapper.getById(MerchantContext.MERCHANT_ID, id);
    }

    public Product create(Product product) {
        LocalDateTime now = LocalDateTime.now();
        String id = IdUtils.next("PRD");

        product.setId(id);
        product.setMerchantId(MerchantContext.MERCHANT_ID);
        product.setSku("SKU" + System.currentTimeMillis());
        product.setSales(0);
        product.setDeleted(false);
        product.setCreatedAt(now);
        product.setUpdateTime(now);

        productMapper.insert(product);

        return productMapper.getById(MerchantContext.MERCHANT_ID, id);
    }

    public Product update(String id, Product product) {
        Product existing = getById(id);

        if (existing == null) {
            throw new RuntimeException("商品不存在");
        }

        product.setId(id);
        product.setMerchantId(MerchantContext.MERCHANT_ID);
        product.setSku(existing.getSku());
        product.setSales(existing.getSales());
        product.setDeleted(false);
        product.setCreatedAt(existing.getCreatedAt());
        product.setUpdateTime(LocalDateTime.now());

        productMapper.update(product);

        return getById(id);
    }

    public Product updateStatus(String id, String status) {
        Product existing = getById(id);

        if (existing == null) {
            throw new RuntimeException("商品不存在");
        }

        if (!"onSale".equals(status) && !"offSale".equals(status)) {
            throw new RuntimeException("商品状态不合法");
        }

        productMapper.updateStatus(
                MerchantContext.MERCHANT_ID, id, status, LocalDateTime.now());

        return getById(id);
    }

    public void delete(String id) {
        Product existing = getById(id);

        if (existing == null) {
            throw new RuntimeException("商品不存在");
        }

        long unfinishedOrderCount = productMapper.countUnfinishedOrdersByProduct(
                MerchantContext.MERCHANT_ID, id);

        if (unfinishedOrderCount > 0) {
            throw new RuntimeException("有该商品订单未完成，暂时无法删除该商品");
        }

        // 无未完成订单时物理删除，数据库不再保留该商品
        productMapper.deleteById(MerchantContext.MERCHANT_ID, id);
    }

    private boolean matchesKeyword(Product product, String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return true;
        }

        String normalized = keyword.trim().toLowerCase(Locale.ROOT);

        return product.getName() != null
                && product.getName().toLowerCase(Locale.ROOT).contains(normalized);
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
}
