package com.itwangkai.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 关键字预处理回归：LIKE 通配符必须被转义成字面量。
 *
 * <p>原实现只做 trim，用户搜一个 {@code %} 就等于 {@code like '%%%'} —— 匹配任意内容，
 * 一搜返回全表；{@code _} 同理会变成「任意单个字符」。这类输入还常被当成注入探测，
 * 返回全量数据会让人误判成存在漏洞。
 */
class PageQueryKeywordTest {

    @Test
    void 空值一律返回null() {
        assertNull(PageQuery.normalizeKeyword(null));
        assertNull(PageQuery.normalizeKeyword(""));
        assertNull(PageQuery.normalizeKeyword("   "));
    }

    @Test
    void 普通关键字只做去空格() {
        assertEquals("红富士", PageQuery.normalizeKeyword("  红富士  "));
        assertEquals("ORD2026", PageQuery.normalizeKeyword("ORD2026"));
    }

    @Test
    void 百分号被转义为字面量() {
        assertEquals("\\%", PageQuery.normalizeKeyword("%"));
        assertEquals("100\\%", PageQuery.normalizeKeyword("100%"));
    }

    @Test
    void 下划线被转义为字面量() {
        assertEquals("\\_", PageQuery.normalizeKeyword("_"));
        assertEquals("a\\_b", PageQuery.normalizeKeyword("a_b"));
    }

    @Test
    void 反斜杠本身先转义() {
        // 用户输入的 "\%" 必须先变成 "\\%"（反斜杠转义 + 百分号仍是通配），
        // 再整体交给 LIKE；否则会被拆成「转义符 + 通配符」而放行任意匹配
        assertEquals("a\\\\b", PageQuery.normalizeKeyword("a\\b"));
        assertEquals("\\\\\\%", PageQuery.normalizeKeyword("\\%"));
    }

    @Test
    void 中文与通配符混排() {
        assertEquals("苹果\\%汁", PageQuery.normalizeKeyword("苹果%汁"));
    }
}
