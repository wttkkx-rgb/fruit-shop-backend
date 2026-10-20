package com.itwangkai.controller;

import com.itwangkai.service.InventoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 库存调整接口的入参解析回归。
 *
 * <p>核心是 {@code String.valueOf(body.get(key))} 的坑：键缺失时它返回的是
 * 字符串 {@code "null"}（四个字母），而不是 Java 的 {@code null}。
 * {@code stock_record.reason} 是 {@code NOT NULL}，于是「没传原因」会被当成
 * 「原因是 null」原样入库。本类钉死：<b>缺字段 = 传给业务层 null</b>。
 *
 * <p>其次是 {@code quantity}：原来直接 {@code Integer.valueOf(...)}，
 * 传 {@code "abc"} 会抛 {@code NumberFormatException}，兜底后前端只看到英文原文
 * {@code For input string: "abc"}。
 */
class InventoryControllerTest {

    private static final String PRODUCT_ID = "P0001";

    private InventoryService inventoryService;

    private InventoryController controller;

    @BeforeEach
    void setUp() {
        inventoryService = mock(InventoryService.class);

        controller = new InventoryController();
        ReflectionTestUtils.setField(controller, "inventoryService", inventoryService);
    }

    /** 造一个允许值为 null 的请求体（Map.of 不允许 null 值）。 */
    private static Map<String, Object> body(String adjustmentType, Object quantity, String reason) {
        Map<String, Object> body = new HashMap<>();
        body.put("adjustmentType", adjustmentType);
        body.put("quantity", quantity);
        body.put("reason", reason);

        return body;
    }

    /** 调一次接口，返回业务层实际收到的四个入参。 */
    private Object[] received(Map<String, Object> body) {
        controller.adjustStock(PRODUCT_ID, body, null);

        ArgumentCaptor<String> type = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Integer> quantity = ArgumentCaptor.forClass(Integer.class);
        ArgumentCaptor<String> reason = ArgumentCaptor.forClass(String.class);

        verify(inventoryService).adjustStock(
                eq(PRODUCT_ID), type.capture(), quantity.capture(), reason.capture(), anyString());

        return new Object[]{type.getValue(), quantity.getValue(), reason.getValue()};
    }

    @Test
    void missingReasonIsPassedAsNull() {
        Map<String, Object> body = new HashMap<>();
        body.put("adjustmentType", "increase");
        body.put("quantity", 5);

        Object[] received = received(body);

        assertNull(received[2], "缺 reason 必须传 null，不能是字符串 \"null\"");
    }

    @Test
    void blankReasonIsPassedAsNull() {
        Object[] received = received(body("increase", 5, "   "));

        assertNull(received[2]);
    }

    @Test
    void reasonIsTrimmed() {
        Object[] received = received(body("increase", 5, "  补货 "));

        assertEquals("补货", received[2]);
    }

    @Test
    void numericQuantityIsPassedThrough() {
        Object[] received = received(body("increase", 5, "补货"));

        assertEquals(Integer.valueOf(5), received[1]);
    }

    @Test
    void numericStringQuantityIsParsed() {
        Object[] received = received(body("increase", "7", "补货"));

        assertEquals(Integer.valueOf(7), received[1]);
    }

    @Test
    void missingQuantityIsPassedAsNull() {
        Map<String, Object> body = new HashMap<>();
        body.put("adjustmentType", "increase");
        body.put("reason", "补货");

        assertNull(received(body)[1]);
    }

    @Test
    void blankQuantityStringIsPassedAsNull() {
        assertNull(received(body("increase", "  ", "补货"))[1]);
    }

    @Test
    void missingAdjustmentTypeIsPassedAsNull() {
        Map<String, Object> body = new HashMap<>();
        body.put("quantity", 5);
        body.put("reason", "补货");

        assertNull(received(body)[0]);
    }

    /** 空请求体（{@code @RequestBody(required=false)}）不能抛 NPE。 */
    @Test
    void nullBodyIsTreatedAsAllMissing() {
        Object[] received = received(null);

        assertNull(received[0]);
        assertNull(received[1]);
        assertNull(received[2]);
    }

    @Test
    void nonNumericQuantityGivesReadableMessage() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> controller.adjustStock(PRODUCT_ID, body("increase", "abc", "补货"), null));

        assertTrue(exception.getMessage().contains("quantity"), exception.getMessage());
        assertTrue(exception.getMessage().contains("整数"), exception.getMessage());
        verifyNoInteractions(inventoryService);
    }
}
