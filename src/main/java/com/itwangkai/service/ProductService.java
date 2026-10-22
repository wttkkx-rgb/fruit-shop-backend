package com.itwangkai.service;

import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.pojo.PageResult;
import com.itwangkai.pojo.Product;
import com.itwangkai.utils.IdUtils;
import com.itwangkai.utils.PageQuery;
import com.itwangkai.utils.SortSpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
public class ProductService {

    @Autowired
    private ProductMapper productMapper;

    /**
     * 列表可排序字段：前端字段名 -> SQL 列表达式。
     *
     * <p>stock 允许为 null（历史数据），与筛选条件保持同一套 coalesce，
     * 否则 null 行在升序里会全部排到最前面。
     */
    private static final SortSpec SORT_SPEC = SortSpec.of(Map.of(
            "stock", "coalesce(stock, 0)"));

    /**
     * 商品分页。
     *
     * <p>关键字、上架状态、库存状态三个筛选条件全部下推到 SQL，并用 PageHelper
     * 生成 LIMIT；原实现是 {@code productMapper.list()} 取全量后在内存里过滤分页。
     */
    public PageResult<Product> page(String keyword, String status,
                                   String stockStatus, int page, int pageSize,
                                   String sortField, String sortOrder) {
        PageQuery query = PageQuery.of(page, pageSize);

        // 排序下推到 SQL，列头排序才是对全部数据生效的；
        // 传空则回落到 update_time desc。
        String orderBy = SORT_SPEC.resolve(sortField, sortOrder, "id");

        PageHelper.startPage(query.page(), query.pageSize());

        List<Product> products = productMapper.listByFilter(
                MerchantContext.merchantId(),
                PageQuery.normalizeKeyword(keyword),
                status,
                stockStatus,
                orderBy);

        Page<Product> paged = (Page<Product>) products;

        return new PageResult<>(paged.getTotal(), paged.getResult());
    }

    public Product getById(String id) {
        return productMapper.getById(MerchantContext.merchantId(), id);
    }

    public Product create(Product product) {
        LocalDateTime now = LocalDateTime.now();
        String id = IdUtils.next("PRD");

        product.setId(id);
        product.setMerchantId(MerchantContext.merchantId());
        product.setSku("SKU" + System.currentTimeMillis());
        product.setSales(0);
        product.setDeleted(false);
        product.setCreatedAt(now);
        product.setUpdateTime(now);

        productMapper.insert(product);

        return productMapper.getById(MerchantContext.merchantId(), id);
    }

    public Product update(String id, Product product) {
        Product existing = getById(id);

        if (existing == null) {
            throw new RuntimeException("商品不存在");
        }

        product.setId(id);
        product.setMerchantId(MerchantContext.merchantId());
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
                MerchantContext.merchantId(), id, status, LocalDateTime.now());

        return getById(id);
    }

    public void delete(String id) {
        Product existing = getById(id);

        if (existing == null) {
            throw new RuntimeException("商品不存在");
        }

        long unfinishedOrderCount = productMapper.countUnfinishedOrdersByProduct(
                MerchantContext.merchantId(), id);

        if (unfinishedOrderCount > 0) {
            throw new RuntimeException("有该商品订单未完成，暂时无法删除该商品");
        }

        // 无未完成订单时物理删除，数据库不再保留该商品
        productMapper.deleteById(MerchantContext.merchantId(), id);
    }
}
