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
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    // ------------------------------------------------------------------
    // 校验用的列宽上限，与 product 表定义一一对齐。
    // 超长在 MySQL 层会被截断或直接报错，最终被全局处理器压成一句
    // 「数据库操作失败，请稍后重试」，用户完全不知道自己哪项填错了。
    // ------------------------------------------------------------------
    private static final int NAME_MAX = 50;

    private static final int CATEGORY_MAX = 50;

    private static final int SUBTITLE_MAX = 80;

    private static final int ORIGIN_MAX = 100;

    private static final int SHIPPING_PLACE_MAX = 150;

    private static final int SHELF_LIFE_MAX = 100;

    private static final int STORAGE_METHOD_MAX = 200;

    private static final int DESCRIPTION_MAX = 500;

    /** 与 product.status 的 enum 定义一致。 */
    private static final Set<String> PRODUCT_STATUSES = Set.of("onSale", "offSale");

    /** 表上 CHECK chk_product_price 要求 price >= 0.01。 */
    private static final BigDecimal MIN_PRICE = new BigDecimal("0.01");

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
        validateForCreate(product);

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

    /**
     * 更新商品，<b>支持只提交要改的字段</b>。
     *
     * <p>原实现把整行所有列都写一遍，调用方只传一个 price 时，其余列会被写成
     * null：name/category/price 撞 NOT NULL 直接报「数据库操作失败」，
     * 而 origin/shelf_life/storage_method 这些可空列会被静默清空。
     * SQL 已改为 {@code <set>} 动态拼接，这里只负责校验与影响行数。
     */
    public Product update(String id, Product product) {
        if (product == null) {
            throw new IllegalArgumentException("商品信息不能为空");
        }

        Product existing = getById(id);

        if (existing == null) {
            throw new RuntimeException("商品不存在");
        }

        validateForUpdate(product, existing);

        product.setId(id);
        product.setMerchantId(MerchantContext.merchantId());
        product.setUpdateTime(LocalDateTime.now());

        // 读取与更新之间记录可能被删（或换了商家），0 行要显式报错，
        // 不能让接口在什么都没改的情况下返回 success
        int affected = productMapper.update(product);

        if (affected == 0) {
            throw new IllegalArgumentException("商品更新失败：记录不存在或不属于当前商家");
        }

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

    // ==================================================================
    // 参数校验
    //
    // 表上除 subtitle / original_price / origin / shipping_place / shelf_life
    // / storage_method 外都是 NOT NULL。原先一行校验都没有，缺字段时一路走到
    // 数据库，报回来的只有「数据库操作失败，请稍后重试」。
    // ==================================================================

    private void validateForCreate(Product product) {
        if (product == null) {
            throw new IllegalArgumentException("商品信息不能为空");
        }

        requireText(product.getName(), "商品名称", NAME_MAX);
        requireText(product.getCategory(), "商品分类", CATEGORY_MAX);
        requireText(product.getImage(), "商品图片", 0);
        requireText(product.getDescription(), "商品介绍", DESCRIPTION_MAX);

        if (product.getPrice() == null) {
            throw new IllegalArgumentException("商品价格不能为空");
        }

        // 表上有 CHECK chk_product_price: price >= 0.01，
        // 在应用层提前拦下，省得用户只看到「数据库操作失败」
        if (product.getPrice().compareTo(MIN_PRICE) < 0) {
            throw new IllegalArgumentException("商品价格不能低于 " + MIN_PRICE.toPlainString() + " 元");
        }

        if (product.getStock() == null) {
            throw new IllegalArgumentException("商品库存不能为空");
        }

        if (product.getStock() < 0) {
            throw new IllegalArgumentException("商品库存不能为负数");
        }

        if (product.getOriginalPrice() != null && product.getOriginalPrice().signum() < 0) {
            throw new IllegalArgumentException("商品原价不能为负数");
        }

        // 表上 CHECK chk_product_original_price: original_price >= price
        requireOriginalPriceNotLower(product.getPrice(), product.getOriginalPrice());

        requireStatus(product.getStatus());

        checkMaxLength(product.getSubtitle(), "商品副标题", SUBTITLE_MAX);
        checkMaxLength(product.getOrigin(), "商品产地", ORIGIN_MAX);
        checkMaxLength(product.getShippingPlace(), "发货地点", SHIPPING_PLACE_MAX);
        checkMaxLength(product.getShelfLife(), "保质期", SHELF_LIFE_MAX);
        checkMaxLength(product.getStorageMethod(), "保存方式", STORAGE_METHOD_MAX);
    }

    /**
     * 部分更新的校验：<b>只校验调用方真的传了的字段</b>。
     *
     * <p>没传的字段语义是「不要动」，不能按必填来要求，否则部分更新又退化回全量提交。
     */
    private void validateForUpdate(Product product, Product existing) {
        if (product.getName() != null) {
            requireText(product.getName(), "商品名称", NAME_MAX);
        }

        if (product.getCategory() != null) {
            requireText(product.getCategory(), "商品分类", CATEGORY_MAX);
        }

        if (product.getImage() != null) {
            requireText(product.getImage(), "商品图片", 0);
        }

        if (product.getDescription() != null) {
            requireText(product.getDescription(), "商品介绍", DESCRIPTION_MAX);
        }

        if (product.getPrice() != null && product.getPrice().compareTo(MIN_PRICE) < 0) {
            throw new IllegalArgumentException("商品价格不能低于 " + MIN_PRICE.toPlainString() + " 元");
        }

        if (product.getStock() != null && product.getStock() < 0) {
            throw new IllegalArgumentException("商品库存不能为负数");
        }

        if (product.getOriginalPrice() != null && product.getOriginalPrice().signum() < 0) {
            throw new IllegalArgumentException("商品原价不能为负数");
        }

        // 只改价格时原价沿用库里的值：少了这一步，price 一涨就会撞
        // CHECK chk_product_original_price（original_price >= price），
        // 而报错只会是「数据库操作失败」
        BigDecimal price = product.getPrice() != null ? product.getPrice() : existing.getPrice();
        BigDecimal originalPrice = product.getOriginalPrice() != null
                ? product.getOriginalPrice()
                : existing.getOriginalPrice();

        requireOriginalPriceNotLower(price, originalPrice);

        if (product.getStatus() != null) {
            requireStatus(product.getStatus());
        }

        checkMaxLength(product.getSubtitle(), "商品副标题", SUBTITLE_MAX);
        checkMaxLength(product.getOrigin(), "商品产地", ORIGIN_MAX);
        checkMaxLength(product.getShippingPlace(), "发货地点", SHIPPING_PLACE_MAX);
        checkMaxLength(product.getShelfLife(), "保质期", SHELF_LIFE_MAX);
        checkMaxLength(product.getStorageMethod(), "保存方式", STORAGE_METHOD_MAX);
    }

    private static void requireText(String value, String label, int maxLength) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalArgumentException(label + "不能为空");
        }

        if (maxLength > 0 && value.length() > maxLength) {
            throw new IllegalArgumentException(label + "不能超过 " + maxLength + " 个字符");
        }
    }

    private static void checkMaxLength(String value, String label, int maxLength) {
        if (value != null && value.length() > maxLength) {
            throw new IllegalArgumentException(label + "不能超过 " + maxLength + " 个字符");
        }
    }

    /** 表上 CHECK chk_product_original_price：原价为空，或原价不低于售价。 */
    private static void requireOriginalPriceNotLower(BigDecimal price, BigDecimal originalPrice) {
        if (price == null || originalPrice == null) {
            return;
        }

        if (originalPrice.compareTo(price) < 0) {
            throw new IllegalArgumentException(
                    "商品原价不能低于售价（售价 " + price.toPlainString()
                            + " 元，原价 " + originalPrice.toPlainString() + " 元）");
        }
    }

    private static void requireStatus(String status) {
        if (!PRODUCT_STATUSES.contains(status)) {
            throw new IllegalArgumentException("商品状态只能是在售 onSale 或下架 offSale");
        }
    }
}
