package com.itwangkai.service;

import com.itwangkai.mapper.AfterSalesMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.mapper.ShippingMapper;
import com.itwangkai.mapper.StockRecordMapper;
import com.itwangkai.pojo.AfterSales;
import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.Product;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiActionExecutorTest {

    private AiActionExecutor executor(ProductMapper productMapper, OrderMapper orderMapper,
                                      AfterSalesMapper afterSalesMapper) {
        return new AiActionExecutor(productMapper, orderMapper, afterSalesMapper,
                mock(ShippingMapper.class), mock(StockRecordMapper.class));
    }

    @Test
    void 调整库存成功并返回前后库存() {
        ProductMapper productMapper = mock(ProductMapper.class);
        Product product = new Product();
        product.setId("P1");
        product.setName("云南蓝莓");
        product.setStock(3);
        when(productMapper.lockById("MERCHANT0001", "P1")).thenReturn(product);
        AiActionExecutor executor = executor(productMapper, mock(OrderMapper.class), mock(AfterSalesMapper.class));

        String result = executor.execute("update_stock",
                Map.of("productId", "P1", "newStock", 50, "reason", "AI 调整"), "AI 助手");

        assertTrue(result.contains("\"beforeStock\":3"));
        assertTrue(result.contains("\"afterStock\":50"));
        verify(productMapper).updateStock(org.mockito.ArgumentMatchers.eq("MERCHANT0001"),
                org.mockito.ArgumentMatchers.eq("P1"), org.mockito.ArgumentMatchers.eq(50),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void 调整库存商品不存在时报错() {
        ProductMapper productMapper = mock(ProductMapper.class);
        when(productMapper.lockById("MERCHANT0001", "P9")).thenReturn(null);
        AiActionExecutor executor = executor(productMapper, mock(OrderMapper.class), mock(AfterSalesMapper.class));

        assertThrows(IllegalArgumentException.class,
                () -> executor.execute("update_stock", Map.of("productId", "P9", "newStock", 5), "AI"));
    }

    @Test
    void 订单状态白名单校验() {
        ProductMapper productMapper = mock(ProductMapper.class);
        OrderMapper orderMapper = mock(OrderMapper.class);
        Order order = new Order();
        order.setId("O1");
        order.setOrderStatus("pendingShipment");
        when(orderMapper.getById("MERCHANT0001", "O1")).thenReturn(order);
        AiActionExecutor executor = executor(productMapper, orderMapper, mock(AfterSalesMapper.class));

        assertThrows(IllegalArgumentException.class,
                () -> executor.execute("update_order_status", Map.of("orderId", "O1", "status", "paid"), "AI"));

        String result = executor.execute("update_order_status",
                Map.of("orderId", "O1", "status", "shipped"), "AI");
        assertTrue(result.contains("\"status\":\"shipped\""));
        verify(orderMapper).updateStatus(org.mockito.ArgumentMatchers.eq("MERCHANT0001"),
                org.mockito.ArgumentMatchers.eq("O1"), org.mockito.ArgumentMatchers.eq("shipped"),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void 订单状态不允许倒流() {
        ProductMapper productMapper = mock(ProductMapper.class);
        OrderMapper orderMapper = mock(OrderMapper.class);
        Order order = new Order();
        order.setId("O1");
        order.setOrderStatus("completed");
        when(orderMapper.getById("MERCHANT0001", "O1")).thenReturn(order);
        AiActionExecutor executor = executor(productMapper, orderMapper, mock(AfterSalesMapper.class));

        // 已完成是终态：不能改回已发货，也不能取消
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> executor.execute("update_order_status", Map.of("orderId", "O1", "status", "shipped"), "AI"));
        assertTrue(error.getMessage().contains("不允许变更为"));

        assertThrows(IllegalArgumentException.class,
                () -> executor.execute("update_order_status", Map.of("orderId", "O1", "status", "cancelled"), "AI"));

        verify(orderMapper, org.mockito.Mockito.never()).updateStatus(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void 发货要求订单为待发货状态() {
        ProductMapper productMapper = mock(ProductMapper.class);
        OrderMapper orderMapper = mock(OrderMapper.class);
        Order order = new Order();
        order.setId("O1");
        order.setOrderStatus("completed");
        when(orderMapper.getById("MERCHANT0001", "O1")).thenReturn(order);
        AiActionExecutor executor = executor(productMapper, orderMapper, mock(AfterSalesMapper.class));

        assertThrows(IllegalArgumentException.class,
                () -> executor.execute("ship_order",
                        Map.of("orderId", "O1", "shippingCompany", "顺丰速运"), "AI"));
    }

    @Test
    void 处理售后成功() {
        ProductMapper productMapper = mock(ProductMapper.class);
        AfterSalesMapper afterSalesMapper = mock(AfterSalesMapper.class);
        AfterSales afterSales = new AfterSales();
        afterSales.setId("A1");
        afterSales.setStatus("pending");
        when(afterSalesMapper.getById("MERCHANT0001", "A1")).thenReturn(afterSales);
        AiActionExecutor executor = executor(productMapper, mock(OrderMapper.class), afterSalesMapper);

        String result = executor.execute("process_after_sales",
                Map.of("afterSalesId", "A1", "status", "approved", "remark", "同意退款"), "AI 助手");

        assertTrue(result.contains("\"status\":\"approved\""));
    }

    @Test
    void 修改价格成功且校验价格为正数() {
        ProductMapper productMapper = mock(ProductMapper.class);
        Product product = new Product();
        product.setId("P1");
        product.setName("云南蓝莓");
        product.setPrice(new BigDecimal("15.00"));
        when(productMapper.getById("MERCHANT0001", "P1")).thenReturn(product);
        when(productMapper.updatePrice(org.mockito.ArgumentMatchers.eq("MERCHANT0001"),
                org.mockito.ArgumentMatchers.eq("P1"),
                org.mockito.ArgumentMatchers.eq(new BigDecimal("18.50")),
                org.mockito.ArgumentMatchers.any())).thenReturn(1);
        AiActionExecutor executor = executor(productMapper, mock(OrderMapper.class), mock(AfterSalesMapper.class));

        String result = executor.execute("update_product_price",
                Map.of("productId", "P1", "price", 18.5), "AI 助手");

        assertTrue(result.contains("\"price\":18.50"));
        verify(productMapper).updatePrice(org.mockito.ArgumentMatchers.eq("MERCHANT0001"),
                org.mockito.ArgumentMatchers.eq("P1"),
                org.mockito.ArgumentMatchers.eq(new BigDecimal("18.50")),
                org.mockito.ArgumentMatchers.any());
        assertThrows(IllegalArgumentException.class,
                () -> executor.execute("update_product_price", Map.of("productId", "P1", "price", -1), "AI"));
    }
}
