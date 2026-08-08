package com.itwangkai.utils;

public final class IdUtils {

    private IdUtils() {
    }

    public static String next(String prefix) {
        return prefix + System.currentTimeMillis()
                + String.format("%03d", (int) (Math.random() * 1000));
    }
}
