package com.itwangkai.utils;

import com.itwangkai.pojo.PageResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 内存分页工具。
 *
 * <p><b>已废弃，不要在新代码中使用。</b>本项目所有列表接口的分页都已下推到
 * 数据库（PageHelper 或显式 {@code LIMIT/OFFSET}），内存分页意味着先要把
 * 全量数据读进 JVM，既慢又放大内存占用。保留此文件仅为兼容可能的存量调用。
 *
 * @deprecated 请改用 {@code PageHelper.startPage(page, pageSize)} 配合 SQL 查询，
 *             或参考 {@link PageQuery} 统一分页参数。
 */
@Deprecated(since = "P1-2", forRemoval = true)
public final class PageUtils {

    private PageUtils() {
    }

    @Deprecated(since = "P1-2", forRemoval = true)
    public static <T> PageResult<T> page(List<T> list, int page, int pageSize) {
        int total = list.size();
        int safePage = Math.max(page, 1);
        int safePageSize = Math.max(pageSize, 1);
        int from = Math.min((safePage - 1) * safePageSize, total);
        int to = Math.min(from + safePageSize, total);

        List<T> rows = total == 0
                ? Collections.emptyList()
                : new ArrayList<>(list.subList(from, to));

        return new PageResult<>(total, rows);
    }
}
