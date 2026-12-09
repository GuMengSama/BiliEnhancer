package com.bilibili.base.util;

public final class NumberFormat {
    public static int calls;
    public static long lastValue;

    public static String format(long value, String fallback) {
        calls++;
        lastValue = value;
        if (value <= 0L) {
            return fallback;
        }
        if (value >= 10_000L) {
            return (value / 10_000.0) + "万";
        }
        return Long.toString(value);
    }

    public static void reset() {
        calls = 0;
        lastValue = 0L;
    }
}
