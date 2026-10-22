package com.itwangkai.utils;

import java.util.Locale;
import java.util.Map;

/**
 * 列表排序白名单。
 *
 * <p><b>为什么需要它</b>：前端列头的排序原先只在浏览器里对「当前页」排，
 * 换页就失效。要做全量排序必须让后端拼 {@code order by}，而排序字段来自
 * 请求参数 —— 直接把参数拼进 SQL 就是注入点。所以这里做两件事：
 * <ol>
 *   <li>只认白名单里的字段名，映射到<b>代码里写死的列表达式</b>；
 *   <li>只认 {@code asc} / {@code desc} 两个方向。</li>
 * </ol>
 * 最终拼出来的字符串全部来自本类的常量表，请求参数只用来<b>查表</b>，
 * 不会被拼进 SQL。XML 里用 {@code ${orderBy}} 也因此在可接受范围内。
 *
 * <p>非法字段返回 {@code null}，调用方回落到默认排序，而不是报错 ——
 * 列头排序是辅助功能，参数写错不该让整个列表 500。
 */
public final class SortSpec {

    private static final String ASC = "asc";

    private static final String DESC = "desc";

    /** 字段名（对前端）-> 列表达式（对 SQL）。 */
    private final Map<String, String> columns;

    private SortSpec(Map<String, String> columns) {
        this.columns = Map.copyOf(columns);
    }

    public static SortSpec of(Map<String, String> columns) {
        if (columns == null || columns.isEmpty()) {
            throw new IllegalArgumentException("排序白名单不能为空");
        }

        return new SortSpec(columns);
    }

    /**
     * 解析排序参数。
     *
     * @param field       前端传来的字段名（如 {@code stock}）
     * @param direction   前端传来的方向（{@code asc} / {@code desc}）
     * @param tieBreaker  追加在后面的稳定次序，如 {@code "id"}；
     *                    没有它时同值行的相对顺序由数据库决定，翻页会出现重复或漏行
     * @return 可直接放进 SQL 的 {@code order by} 片段；字段非法或未传时返回 {@code null}
     */
    public String resolve(String field, String direction, String tieBreaker) {
        if (field == null || field.isBlank()) {
            return null;
        }

        String column = columns.get(field.trim());

        if (column == null) {
            return null;
        }

        String normalizedDirection = direction == null
                ? ASC
                : direction.trim().toLowerCase(Locale.ROOT);

        // 只认两个值。传了别的东西就当升序，不抛异常：
        // 排序参数是展示层的事，不该把列表接口打成 500。
        String suffix = DESC.equals(normalizedDirection) ? DESC : ASC;

        StringBuilder orderBy = new StringBuilder(column).append(' ').append(suffix);

        if (tieBreaker != null && !tieBreaker.isBlank()) {
            orderBy.append(", ").append(tieBreaker);
        }

        return orderBy.toString();
    }
}
