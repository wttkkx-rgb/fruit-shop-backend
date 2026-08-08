package com.itwangkai.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AiAssistantServiceTest {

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
