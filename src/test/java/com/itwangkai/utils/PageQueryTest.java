package com.itwangkai.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 分页参数归一化测试。
 *
 * <p>重点覆盖「非法输入不能让 LIMIT/OFFSET 变得危险」这条底线：
 * 负数、0、超大 pageSize 都必须被收敛。
 */
class PageQueryTest {

    @Test
    void 页码与页大小缺省时回退到安全值() {
        PageQuery query = PageQuery.of(null, null);

        assertEquals(1, query.page());
        assertEquals(20, query.pageSize());
        assertEquals(0, query.offset());
    }

    @Test
    void 页码为0或负数时收敛为第一页() {
        assertEquals(1, PageQuery.of(0, 10).page());
        assertEquals(1, PageQuery.of(-5, 10).page());
        assertEquals(0, PageQuery.of(-5, 10).offset());
    }

    @Test
    void 页大小超过上限时被截断() {
        // 防止前端传 pageSize=100000 变相全量拉取
        assertEquals(200, PageQuery.of(1, 100_000).pageSize());
    }

    @Test
    void 页大小为0或负数时回退到默认值() {
        assertEquals(20, PageQuery.of(1, 0).pageSize());
        assertEquals(20, PageQuery.of(1, -3).pageSize());
    }

    @Test
    void offset按页码正确换算() {
        assertEquals(0, PageQuery.of(1, 10).offset());
        assertEquals(10, PageQuery.of(2, 10).offset());
        assertEquals(90, PageQuery.of(10, 10).offset());
    }

    @Test
    void 关键字去空格后空串归一为null() {
        assertNull(PageQuery.normalizeKeyword(null));
        assertNull(PageQuery.normalizeKeyword(""));
        assertNull(PageQuery.normalizeKeyword("   "));
        assertEquals("蓝莓", PageQuery.normalizeKeyword("  蓝莓  "));
    }
}
