package com.itwangkai.utils;

/**
 * 分页参数归一化工具。
 *
 * <p>前端可能传来 0、负数或缺省值，直接拼进 SQL 的 LIMIT/OFFSET 会导致
 * 语法错误或全表扫描，因此统一在这里收敛取值范围。
 */
public final class PageQuery {

    /** 页码上限，避免 offset 过大导致数据库做无效的深分页扫描。 */
    private static final int MAX_PAGE = 100_000;

    /** 单页最大条数，防止前端传 pageSize=100000 变相全量拉取。 */
    private static final int MAX_PAGE_SIZE = 200;

    private static final int DEFAULT_PAGE_SIZE = 20;

    private final int page;

    private final int pageSize;

    private PageQuery(int page, int pageSize) {
        this.page = page;
        this.pageSize = pageSize;
    }

    public static PageQuery of(Integer page, Integer pageSize) {
        int safePage = page == null || page < 1 ? 1 : Math.min(page, MAX_PAGE);
        int safePageSize = pageSize == null || pageSize < 1
                ? DEFAULT_PAGE_SIZE
                : Math.min(pageSize, MAX_PAGE_SIZE);

        return new PageQuery(safePage, safePageSize);
    }

    public int offset() {
        return (page - 1) * pageSize;
    }

    public int pageSize() {
        return pageSize;
    }

    public int page() {
        return page;
    }

    /**
     * 关键字预处理，与 SQL 中的 {@code like concat('%', #{keyword}, '%')} 配合使用。
     *
     * <p><b>必须转义 LIKE 通配符</b>：{@code %} 和 {@code _} 在 LIKE 里是元字符，
     * 不处理的话用户搜一个 {@code %} 就等于「匹配任意内容」，一搜返回全表；
     * 更糟的是这类输入常被拿来做注入探测，返回全量数据会让人误判成漏洞。
     *
     * <p>MySQL 的 LIKE 默认转义符是反斜杠，所以这里把 {@code \}、{@code %}、
     * {@code _} 各自加上反斜杠即可，不必在 SQL 里再写 {@code ESCAPE} 子句。
     * 反斜杠本身必须先转义，否则用户输入的 {@code \%} 会被拆成「转义符 + 通配符」。
     */
    public static String normalizeKeyword(String keyword) {
        if (keyword == null) {
            return null;
        }

        String trimmed = keyword.trim();

        if (trimmed.isEmpty()) {
            return null;
        }

        return trimmed
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }
}
