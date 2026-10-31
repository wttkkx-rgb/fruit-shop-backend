package com.itwangkai.service;

import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.pojo.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiAssistantServiceTest {

    @Mock
    private OrderMapper orderMapper;

    @Mock
    private ProductMapper productMapper;

    @InjectMocks
    private AiAssistantService aiAssistantService;

    private static Order order(String id, LocalDateTime createdAt, String totalAmount) {
        Order order = new Order();
        order.setId(id);
        order.setCreatedAt(createdAt);
        order.setTotalAmount(new BigDecimal(totalAmount));
        return order;
    }

    @Test
    void overview今日无订单时今日销售额为0() {
        when(orderMapper.overviewStatistics(anyString(), any())).thenReturn(Map.of(
                "todaySales", 0, "todayOrderCount", 0L, "pendingShipmentCount", 0L));
        when(productMapper.inventoryStatistics(anyString())).thenReturn(Map.of(
                "lowStockCount", 0L));

        Map<String, Object> result = aiAssistantService.overview();

        assertEquals(0, new BigDecimal(result.get("todaySales").toString()).intValue());
        assertEquals(0L, ((Number) result.get("todayOrderCount")).longValue());
        assertEquals(0L, ((Number) result.get("pendingShipmentCount")).longValue());
        assertEquals(0L, ((Number) result.get("lowStockCount")).longValue());
    }

    @Test
    void overview从聚合结果取数不再读整表() {
        // overview 已改为 SQL 聚合：本用例钉住「数字来自聚合行、不回退到全表遍历」
        when(orderMapper.overviewStatistics(anyString(), any())).thenReturn(Map.of(
                "todaySales", new BigDecimal("100.00"),
                "todayOrderCount", 1L,
                "pendingShipmentCount", 3L));
        when(productMapper.inventoryStatistics(anyString())).thenReturn(Map.of(
                "lowStockCount", 4L));

        Map<String, Object> result = aiAssistantService.overview();

        assertEquals(0, new BigDecimal("100.00").compareTo(
                new BigDecimal(result.get("todaySales").toString())));
        assertEquals(1L, ((Number) result.get("todayOrderCount")).longValue());
        assertEquals(3L, ((Number) result.get("pendingShipmentCount")).longValue());
        assertEquals(4L, ((Number) result.get("lowStockCount")).longValue());
        verify(orderMapper, never()).list(anyString());
        verify(productMapper, never()).list(anyString());
    }

    @Test
    void formatReply生成Markdown表格与建议() {
        Map<String, Object> result = Map.of(
                "title", "库存预警",
                "summary", "当前低库存或售罄商品 1 件。",
                "columns", List.of(
                        Map.of("key", "name", "label", "商品"),
                        Map.of("key", "stock", "label", "当前库存(件)")),
                "rows", List.of(Map.of("name", "云南蓝莓", "stock", 3)),
                "advice", List.of("建议优先补货云南蓝莓。"));

        String text = AiAssistantService.formatReply(result);

        assertTrue(text.contains("**库存预警**"));
        assertTrue(text.contains("| 商品 | 当前库存(件) |"));
        assertTrue(text.contains("| 云南蓝莓 | 3 |"));
        assertTrue(text.contains("- 建议优先补货云南蓝莓。"));
    }

    @Test
    void formatReply空数据不报错() {
        Map<String, Object> result = Map.of(
                "title", "热销商品",
                "summary", "近 7 天暂无销售数据。",
                "columns", List.of(),
                "rows", List.of(),
                "advice", List.of());

        String text = AiAssistantService.formatReply(result);

        assertTrue(text.contains("近 7 天暂无销售数据。"));
    }
}
