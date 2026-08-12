package com.itwangkai.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiToolsTest {

    @Test
    void 工具清单包含8个只读与6个写工具() {
        List<Map<String, Object>> schemas = AiTools.toolSchemas();

        assertEquals(14, schemas.size());
        assertEquals(8, AiTools.READ_TOOLS.size());
        assertEquals(6, AiTools.WRITE_TOOLS.size());
        for (Map<String, Object> schema : schemas) {
            Map<?, ?> function = (Map<?, ?>) schema.get("function");
            String name = String.valueOf(function.get("name"));
            assertTrue(AiTools.READ_TOOLS.contains(name) || AiTools.WRITE_TOOLS.contains(name), name);
        }
    }

    @Test
    void parseArgs解析合法JSON并拒绝非法JSON() {
        Map<String, Object> args = AiTools.parseArgs("{\"productId\":\"P1\",\"newStock\":50}");

        assertEquals("P1", args.get("productId"));
        assertEquals(50, args.get("newStock"));

        try {
            AiTools.parseArgs("{bad json");
            throw new AssertionError("should throw");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
