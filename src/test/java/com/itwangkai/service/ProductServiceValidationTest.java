package com.itwangkai.service;

import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.pojo.Product;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 商品新增/修改的参数校验与部分更新回归。
 *
 * <p>背景：{@code create} 原先没有任何校验，缺字段时一路走到数据库，
 * 被 NOT NULL 约束拦下后由全局处理器压成一句「数据库操作失败，请稍后重试」——
 * 用户无从得知是哪一项。{@code update} 则是全列覆盖，只传一个字段会把其余列
 * 写成 null：必填列报错，可空列（产地、保质期、保存方式）被静默清空。
 *
 * <p>本类钉死两条：<b>缺必填要在进库前给出可读原因</b>；
 * <b>没传的字段必须保持 null，交给 SQL 的 {@code <set>} 跳过</b>。
 */
@ExtendWith(MockitoExtension.class)
class ProductServiceValidationTest {

    @Mock
    private ProductMapper productMapper;

    @InjectMocks
    private ProductService productService;

    private static Product validProduct() {
        Product product = new Product();
        product.setName("红富士苹果");
        product.setCategory("苹果");
        product.setImage("🍎");
        product.setDescription("脆甜多汁");
        product.setPrice(new BigDecimal("39.00"));
        product.setStock(50);
        product.setStatus("onSale");

        return product;
    }

    // ---------------- create ----------------

    @Test
    void 新增缺名称_给出可读原因且不落库() {
        Product product = validProduct();
        product.setName("  ");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> productService.create(product));

        assertEquals("商品名称不能为空", error.getMessage());
        verify(productMapper, never()).insert(any());
    }

    @Test
    void 新增缺价格() {
        Product product = validProduct();
        product.setPrice(null);

        assertEquals("商品价格不能为空",
                assertThrows(IllegalArgumentException.class,
                        () -> productService.create(product)).getMessage());
    }

    @Test
    void 新增价格为负() {
        Product product = validProduct();
        product.setPrice(new BigDecimal("-5.00"));

        assertEquals("商品价格不能低于 0.01 元",
                assertThrows(IllegalArgumentException.class,
                        () -> productService.create(product)).getMessage());
    }

    @Test
    void 新增价格为0() {
        Product product = validProduct();
        product.setPrice(BigDecimal.ZERO);

        assertEquals("商品价格不能低于 0.01 元",
                assertThrows(IllegalArgumentException.class,
                        () -> productService.create(product)).getMessage());
    }

    @Test
    void 新增库存为负() {
        Product product = validProduct();
        product.setStock(-1);

        assertEquals("商品库存不能为负数",
                assertThrows(IllegalArgumentException.class,
                        () -> productService.create(product)).getMessage());
    }

    @Test
    void 新增状态非法() {
        Product product = validProduct();
        product.setStatus("whatever");

        assertEquals("商品状态只能是在售 onSale 或下架 offSale",
                assertThrows(IllegalArgumentException.class,
                        () -> productService.create(product)).getMessage());
    }

    @Test
    void 新增名称超长() {
        Product product = validProduct();
        product.setName("苹".repeat(51));

        assertEquals("商品名称不能超过 50 个字符",
                assertThrows(IllegalArgumentException.class,
                        () -> productService.create(product)).getMessage());
    }

    @Test
    void 新增完整字段可以通过并落库() {
        Product product = validProduct();
        when(productMapper.getById(anyString(), anyString())).thenReturn(product);

        productService.create(product);

        ArgumentCaptor<Product> captor = ArgumentCaptor.forClass(Product.class);
        verify(productMapper).insert(captor.capture());

        Product saved = captor.getValue();
        assertEquals("红富士苹果", saved.getName());
        assertEquals(0, saved.getSales(), "销量必须由服务端置 0，不能被请求覆盖");
        assertEquals(false, saved.getDeleted());
        assertEquals(true, saved.getSku() != null && saved.getSku().startsWith("SKU"));
    }

    // ---------------- update ----------------

    @Test
    void 部分更新_只传价格时其他字段保持null() {
        Product existing = existingProduct();
        when(productMapper.getById(anyString(), eq("PRD0001"))).thenReturn(existing);
        when(productMapper.update(any(Product.class))).thenReturn(1);

        Product patch = new Product();
        patch.setPrice(new BigDecimal("19.90"));

        productService.update("PRD0001", patch);

        ArgumentCaptor<Product> captor = ArgumentCaptor.forClass(Product.class);
        verify(productMapper).update(captor.capture());
        Product sent = captor.getValue();

        assertEquals(new BigDecimal("19.90"), sent.getPrice());
        assertNull(sent.getName(), "没传的字段必须留 null，否则 SQL 会把它写成空值");
        assertNull(sent.getStock());
        assertNull(sent.getOrigin(), "可空列最容易被静默清空，必须守住");
        assertNull(sent.getShelfLife());
    }

    @Test
    void 部分更新_价格为负仍被拦下() {
        when(productMapper.getById(anyString(), eq("PRD0001"))).thenReturn(existingProduct());

        Product patch = new Product();
        patch.setPrice(new BigDecimal("-1"));

        assertEquals("商品价格不能低于 0.01 元",
                assertThrows(IllegalArgumentException.class,
                        () -> productService.update("PRD0001", patch)).getMessage());
        verify(productMapper, never()).update(any());
    }

    @Test
    void 部分更新_状态非法仍被拦下() {
        when(productMapper.getById(anyString(), eq("PRD0001"))).thenReturn(existingProduct());

        Product patch = new Product();
        patch.setStatus("随便写");

        assertThrows(IllegalArgumentException.class,
                () -> productService.update("PRD0001", patch));
        verify(productMapper, never()).update(any());
    }

    @Test
    void 更新不存在的商品() {
        when(productMapper.getById(anyString(), eq("PRD404"))).thenReturn(null);

        assertEquals("商品不存在",
                assertThrows(RuntimeException.class,
                        () -> productService.update("PRD404", new Product())).getMessage());
    }

    @Test
    void 影响行数为0时报错而不是假装成功() {
        when(productMapper.getById(anyString(), eq("PRD0001"))).thenReturn(existingProduct());
        when(productMapper.update(any(Product.class))).thenReturn(0);

        Product patch = new Product();
        patch.setPrice(new BigDecimal("20.00"));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> productService.update("PRD0001", patch));

        assertEquals("商品更新失败：记录不存在或不属于当前商家", error.getMessage());
    }

    @Test
    void 新增原价低于售价被拦下() {
        Product product = validProduct();
        product.setPrice(new BigDecimal("50.00"));
        product.setOriginalPrice(new BigDecimal("30.00"));

        String msg = assertThrows(IllegalArgumentException.class,
                () -> productService.create(product)).getMessage();

        assertEquals(true, msg.startsWith("商品原价不能低于售价"), msg);
    }

    @Test
    void 只改价格时按库里的原价校验() {
        Product existing = existingProduct();
        existing.setPrice(new BigDecimal("10.00"));
        existing.setOriginalPrice(new BigDecimal("12.00"));
        when(productMapper.getById(anyString(), eq("PRD0001"))).thenReturn(existing);

        // 新价 88.8 高于库里原价 12，撞 CHECK chk_product_original_price
        Product patch = new Product();
        patch.setPrice(new BigDecimal("88.80"));

        String msg = assertThrows(IllegalArgumentException.class,
                () -> productService.update("PRD0001", patch)).getMessage();

        assertEquals(true, msg.startsWith("商品原价不能低于售价"), msg);
        verify(productMapper, never()).update(any());
    }

    @Test
    void 只改价格且不超原价时放行() {
        Product existing = existingProduct();
        existing.setPrice(new BigDecimal("10.00"));
        existing.setOriginalPrice(new BigDecimal("12.00"));
        when(productMapper.getById(anyString(), eq("PRD0001"))).thenReturn(existing);
        when(productMapper.update(any(Product.class))).thenReturn(1);

        Product patch = new Product();
        patch.setPrice(new BigDecimal("11.00"));

        productService.update("PRD0001", patch);

        verify(productMapper).update(any(Product.class));
    }

    private static Product existingProduct() {
        Product existing = new Product();
        existing.setId("PRD0001");
        existing.setSku("SKU-EXIST");
        existing.setName("红富士苹果");
        existing.setSales(12);
        existing.setCreatedAt(LocalDateTime.now());

        return existing;
    }
}
