package com.itwangkai.utils;

import com.itwangkai.pojo.PageResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PageUtils {

    private PageUtils() {
    }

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
