package com.itwangkai.service;

import com.itwangkai.mapper.CustomerMapper;
import com.itwangkai.mapper.CustomerPreferenceMapper;
import com.itwangkai.mapper.CustomerTagMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.pojo.Customer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 客户资料「部分字段更新」语义回归。
 *
 * <p>背景：{@code CustomerController} 原先用 {@code String.valueOf(body.get(key))}
 * 取字段，键缺失时得到的是字符串 {@code "null"}；而 SQL 又是无条件 set，导致
 * ① 备注被写成四个字母 {@code null}；② 会员等级撞 enum 约束报「数据库操作失败」。
 * 同时标签/偏好是无条件全量替换，一个只改会员等级的请求会把该客户的标签删光。
 *
 * <p>本类钉死的行为：<b>null = 本次不修改</b>，只有显式传了数组才做全量替换。
 */
@ExtendWith(MockitoExtension.class)
class CustomerServiceUpdateProfileTest {

    private static final String CUSTOMER_ID = "CUS0002";

    @Mock
    private CustomerMapper customerMapper;

    @Mock
    private CustomerTagMapper customerTagMapper;

    @Mock
    private CustomerPreferenceMapper customerPreferenceMapper;

    @Mock
    private OrderMapper orderMapper;

    @InjectMocks
    private CustomerService customerService;

    private Customer existing() {
        Customer customer = new Customer();
        customer.setId(CUSTOMER_ID);
        customer.setMerchantId("MERCHANT0001");
        customer.setName("李女士");
        customer.setMemberLevel("vip");
        customer.setStatus("active");
        customer.setRemark("偏好精品水果");
        return customer;
    }

    /** detail() 内部的批量补齐查询，返回空即可。 */
    private void stubDetailQueries() {
        when(orderMapper.aggregateByCustomerIds(any(), anyList())).thenReturn(List.of());
        when(customerTagMapper.listByCustomerIds(any(), anyList())).thenReturn(List.of());
        when(customerPreferenceMapper.listByCustomerIds(any(), anyList())).thenReturn(List.of());
    }

    @Test
    void 只改会员等级时不能动标签与偏好() {
        when(customerMapper.getById(any(), any())).thenReturn(existing());
        when(customerMapper.updateProfile(any(), any(), any(), any(), any(), any())).thenReturn(1);
        stubDetailQueries();

        customerService.updateProfile(CUSTOMER_ID, "gold", null, null, null, null);

        // 这是本次缺陷的核心：没传数组就不许删
        verify(customerTagMapper, never()).deleteByCustomerId(any(), any());
        verify(customerPreferenceMapper, never()).deleteByCustomerId(any(), any());
        verify(customerTagMapper, never()).insert(any());
        verify(customerPreferenceMapper, never()).insert(any());
    }

    @Test
    void 没传备注时传给SQL的是null而不是空串() {
        when(customerMapper.getById(any(), any())).thenReturn(existing());
        when(customerMapper.updateProfile(any(), any(), any(), any(), any(), any())).thenReturn(1);
        stubDetailQueries();

        customerService.updateProfile(CUSTOMER_ID, "gold", null, null, null, null);

        ArgumentCaptor<String> remarkCaptor = ArgumentCaptor.forClass(String.class);
        verify(customerMapper).updateProfile(any(), any(), any(), any(),
                remarkCaptor.capture(), any(LocalDateTime.class));

        // 空串会覆盖原备注；null 才会让动态 SQL 跳过这个字段
        assertNull(remarkCaptor.getValue(), "没传 remark 时必须传 null，否则原备注被覆盖");
    }

    @Test
    void 显式传空数组才是清空标签() {
        when(customerMapper.getById(any(), any())).thenReturn(existing());
        when(customerMapper.updateProfile(any(), any(), any(), any(), any(), any())).thenReturn(1);
        stubDetailQueries();

        customerService.updateProfile(CUSTOMER_ID, null, null, List.of(), List.of(), null);

        verify(customerTagMapper).deleteByCustomerId(any(), any());
        verify(customerPreferenceMapper).deleteByCustomerId(any(), any());
        verify(customerTagMapper, never()).insert(any());
    }

    @Test
    void 会员等级非法时给可读文案而不是数据库报错() {
        // 表里 member_level 是 enum，'null' 或任意字符串都会抛
        // DataAccessException，对外只剩一句「数据库操作失败」，看不出是哪个字段
        when(customerMapper.getById(any(), any())).thenReturn(existing());

        RuntimeException error = assertThrows(RuntimeException.class,
                () -> customerService.updateProfile(CUSTOMER_ID, "null", null, null, null, null));

        assertTrue(error.getMessage().contains("会员等级不合法"), error.getMessage());
        assertTrue(error.getMessage().contains("null"), error.getMessage());
        verify(customerMapper, never()).updateProfile(any(), any(), any(), any(), any(), any());
    }

    @Test
    void 客户状态非法时同样给可读文案() {
        when(customerMapper.getById(any(), any())).thenReturn(existing());

        RuntimeException error = assertThrows(RuntimeException.class,
                () -> customerService.updateProfile(CUSTOMER_ID, null, "unknown", null, null, null));

        assertTrue(error.getMessage().contains("客户状态不合法"), error.getMessage());
        verify(customerMapper, never()).updateProfile(any(), any(), any(), any(), any(), any());
    }

    @Test
    void 更新影响0行时不能当成功返回() {
        when(customerMapper.getById(any(), any())).thenReturn(existing());
        when(customerMapper.updateProfile(any(), any(), any(), any(), any(), any())).thenReturn(0);

        RuntimeException error = assertThrows(RuntimeException.class,
                () -> customerService.updateProfile(CUSTOMER_ID, "gold", null, null, null, null));

        assertTrue(error.getMessage().contains("更新失败"), error.getMessage());
        verify(customerTagMapper, never()).deleteByCustomerId(any(), any());
    }

    @Test
    void 客户不存在时报客户不存在() {
        when(customerMapper.getById(any(), any())).thenReturn(null);

        RuntimeException error = assertThrows(RuntimeException.class,
                () -> customerService.updateProfile(CUSTOMER_ID, "gold", null, null, null, null));

        assertEquals("客户不存在", error.getMessage());
    }
}
