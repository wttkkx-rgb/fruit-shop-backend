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
import static org.mockito.ArgumentMatchers.anyString;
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
        LocalDateTime past = LocalDate.now().minusDays(2).atTime(10, 0);

        when(orderMapper.list(anyString())).thenReturn(List.of(
                order("O1", past, "233.00")));
        when(productMapper.list(anyString())).thenReturn(List.of());

        Map<String, Object> result = aiAssistantService.overview();

        assertEquals(0, new BigDecimal(result.get("todaySales").toString()).intValue());
        assertEquals(0L, ((Number) result.get("todayOrderCount")).longValue());
    }

    @Test
    void overview今日销售额只统计当天订单() {
        // 固定取「今天中午」：用 now().minusHours(1) 在午夜前后跑会跨到昨天，
        // 测试结果取决于几点执行（凌晨跑必挂），属于日期边界脆弱写法
        LocalDateTime todayNoon = LocalDate.now().atTime(12, 0);

        when(orderMapper.list(anyString())).thenReturn(List.of(
                order("O1", todayNoon, "100.00"),
                order("O2", todayNoon.minusDays(4), "999.00")));
        when(productMapper.list(anyString())).thenReturn(List.of());

        Map<String, Object> result = aiAssistantService.overview();

        assertEquals(0, new BigDecimal("100.00").compareTo(
                new BigDecimal(result.get("todaySales").toString())));
        assertEquals(1L, ((Number) result.get("todayOrderCount")).longValue());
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
