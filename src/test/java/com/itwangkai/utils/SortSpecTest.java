package com.itwangkai.utils;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 列表排序白名单回归。
 *
 * <p>这里最要紧的一条不是「能排序」，而是「排错东西排不进去」：
 * 排序字段直接来自请求参数，最终会被拼进 {@code order by}，
 * 一旦允许透传就是标准 SQL 注入。
 */
class SortSpecTest {

    private static final SortSpec SPEC = SortSpec.of(Map.of(
            "stock", "coalesce(stock, 0)",
            "totalAmount", "total_amount"));

    @Test
    void 白名单字段加降序拼出正确片段() {
        assertEquals("coalesce(stock, 0) desc, id",
                SPEC.resolve("stock", "desc", "id"));
    }

    @Test
    void 白名单字段加升序拼出正确片段() {
        assertEquals("total_amount asc, id",
                SPEC.resolve("totalAmount", "asc", "id"));
    }

    @Test
    void 方向大小写不敏感() {
        assertEquals("total_amount desc, id",
                SPEC.resolve("totalAmount", "DESC", "id"));
    }

    @Test
    void 没传方向时默认升序() {
        assertEquals("total_amount asc, id",
                SPEC.resolve("totalAmount", null, "id"));
    }

    @Test
    void 没有稳定次序时不追加逗号() {
        assertEquals("total_amount desc",
                SPEC.resolve("totalAmount", "desc", null));
        assertEquals("total_amount desc",
                SPEC.resolve("totalAmount", "desc", "   "));
    }

    @Test
    void 未传字段时返回null交给调用方回落默认排序() {
        assertNull(SPEC.resolve(null, "desc", "id"));
        assertNull(SPEC.resolve("", "desc", "id"));
        assertNull(SPEC.resolve("   ", "desc", "id"));
    }

    @Test
    void 不在白名单里的字段一律拒绝() {
        assertNull(SPEC.resolve("password_hash", "desc", "id"));
        assertNull(SPEC.resolve("c.total_spent", "desc", "id"));
        assertNull(SPEC.resolve("stock; drop table user", "desc", "id"));
    }

    @Test
    void 字段名里夹带注入串也进不了SQL() {
        String orderBy = SPEC.resolve("stock desc, (select 1)", "desc", "id");

        assertNull(orderBy, "带逗号与子查询的字段名必须被拒绝");
    }

    @Test
    void 方向里夹带注入串时只落成升序() {
        String orderBy = SPEC.resolve("stock", "desc; drop table user", "id");

        assertEquals("coalesce(stock, 0) asc, id", orderBy);
        assertFalse(orderBy.toLowerCase().contains("drop"), orderBy);
        assertFalse(orderBy.contains(";"), orderBy);
    }

    @Test
    void 空白名单直接拒绝构造() {
        assertThrows(IllegalArgumentException.class, () -> SortSpec.of(Map.of()));
        assertThrows(IllegalArgumentException.class, () -> SortSpec.of(null));
    }

    @Test
    void 字段名前后空格会被忽略() {
        assertEquals("total_amount desc, id",
                SPEC.resolve("  totalAmount  ", "desc", "id"));
    }
}
