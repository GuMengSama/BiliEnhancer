package kntr.base.localization;

public final class g {
    public static int calls;
    public static long lastValue;

    public static String a(h rule, long value, int mode, boolean flag) {
        calls++;
        lastValue = value;
        if (value >= 1000L || value <= -1000L) {
            return (value / 1000.0) + "K";
        }
        return Long.toString(value);
    }

    public static void reset() {
        calls = 0;
        lastValue = 0L;
    }
}
