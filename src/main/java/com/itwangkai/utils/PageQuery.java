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
     */
    public static String normalizeKeyword(String keyword) {
        if (keyword == null) {
            return null;
        }

        String trimmed = keyword.trim();

        return trimmed.isEmpty() ? null : trimmed;
    }
}
