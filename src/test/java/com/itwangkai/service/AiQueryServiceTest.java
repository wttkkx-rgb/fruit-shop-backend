package com.itwangkai.service;

import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.pojo.Product;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiQueryServiceTest {

    @Test
    void 查询库存返回JSON且包含商品与数字() {
        Product product = new Product();
        product.setId("P1");
        product.setName("云南蓝莓");
        product.setCategory("蓝莓");
        product.setPrice(new BigDecimal("15.00"));
        product.setStock(3);
        product.setStatus("onSale");

        ProductMapper productMapper = mock(ProductMapper.class);
        when(productMapper.list("MERCHANT0001")).thenReturn(List.of(product));
        AiQueryService service = new AiQueryService(productMapper, null, null, null, null, null, null);

        String json = service.query("query_inventory", Map.of());

        assertTrue(json.contains("云南蓝莓"));
        assertTrue(json.contains("\"stock\":3"));
    }
}
