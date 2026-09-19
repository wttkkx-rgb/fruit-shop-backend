package com.itwangkai.service;

import com.itwangkai.mapper.AfterSalesMapper;
import com.itwangkai.mapper.CustomerMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.OrderProductMapper;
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
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardServiceTest {

    @Mock
    private OrderMapper orderMapper;

    @Mock
    private OrderProductMapper orderProductMapper;

    @Mock
    private ProductMapper productMapper;

    @Mock
    private AfterSalesMapper afterSalesMapper;

    @Mock
    private CustomerMapper customerMapper;

    @InjectMocks
    private DashboardService dashboardService;

    private static Order order(String id, LocalDateTime createdAt, String totalAmount) {
        Order order = new Order();
        order.setId(id);
        order.setCreatedAt(createdAt);
        order.setTotalAmount(new BigDecimal(totalAmount));
        order.setOrderStatus("completed");
        return order;
    }

    @Test
    void dashboard今日无订单时今日销售额为0() {
        LocalDateTime past = LocalDate.now().minusDays(5).atStartOfDay();

        when(orderMapper.list(anyString())).thenReturn(List.of(
                order("O1", past, "233.00"),
                order("O2", past.plusHours(1), "100.00")));
        when(productMapper.list(anyString())).thenReturn(List.of());
        when(afterSalesMapper.list(anyString())).thenReturn(List.of());
        when(customerMapper.list(anyString())).thenReturn(List.of());
        when(orderProductMapper.sumRevenueByProduct(anyString())).thenReturn(List.of());
        when(orderProductMapper.listByOrderIds(anyString(), anyList())).thenReturn(List.of());

        Map<String, Object> result = dashboardService.dashboard(null, null);

        Map<String, Object> statistics = (Map<String, Object>) result.get("statistics");
        assertEquals(0, new BigDecimal(statistics.get("todaySales").toString()).intValue());
        assertEquals(0L, ((Number) statistics.get("todayOrderCount")).longValue());
    }

    @Test
    void dashboard今日销售额只统计当天订单() {
        LocalDate today = LocalDate.now();

        when(orderMapper.list(anyString())).thenReturn(List.of(
                order("O1", today.atTime(10, 0), "100.00"),
                order("O2", today.atTime(14, 0), "50.00"),
                order("O3", today.minusDays(3).atStartOfDay(), "999.00")));
        when(productMapper.list(anyString())).thenReturn(List.of());
        when(afterSalesMapper.list(anyString())).thenReturn(List.of());
        when(customerMapper.list(anyString())).thenReturn(List.of());
        when(orderProductMapper.sumRevenueByProduct(anyString())).thenReturn(List.of());
        when(orderProductMapper.listByOrderIds(anyString(), anyList())).thenReturn(List.of());

        Map<String, Object> result = dashboardService.dashboard(null, null);

        Map<String, Object> statistics = (Map<String, Object>) result.get("statistics");
        assertEquals(0, new BigDecimal("150.00").compareTo(
                new BigDecimal(statistics.get("todaySales").toString())));
        assertEquals(2L, ((Number) statistics.get("todayOrderCount")).longValue());
    }
}
