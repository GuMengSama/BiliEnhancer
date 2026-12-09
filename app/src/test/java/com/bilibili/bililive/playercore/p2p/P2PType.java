package com.bilibili.bililive.playercore.p2p;

import java.util.ArrayList;
import java.util.List;

public final class P2PType {
    public static final int UNUSED_FLAG = 0;
    public static final int BILI_FLAG = 1;
    public static final int ALI_FLAG = 256;
    public static final int DOLBY_FLAG = 0x1000;
    public static final int BILI_RTC_FLAG = 8192;

    public static final P2PType UNUSED = new P2PType(UNUSED_FLAG);
    public static final P2PType BILI = new P2PType(BILI_FLAG);
    public static final P2PType ALI = new P2PType(ALI_FLAG);
    public static final P2PType DOLBY = new P2PType(DOLBY_FLAG);
    public static final P2PType BILI_RTC = new P2PType(BILI_RTC_FLAG);

    public static final List<Integer> createCalls = new ArrayList<>();
    public static final List<Integer> createToCalls = new ArrayList<>();

    public final int value;

    private P2PType(int value) {
        this.value = value;
    }

    public static P2PType create(int type) {
        createCalls.add(type);
        switch (type) {
            case UNUSED_FLAG:
                return UNUSED;
            case BILI_FLAG:
                return BILI;
            case ALI_FLAG:
                return ALI;
            case DOLBY_FLAG:
                return DOLBY;
            case BILI_RTC_FLAG:
                return BILI_RTC;
            default:
                return new P2PType(type);
        }
    }

    public static P2PType createTo(int to) {
        createToCalls.add(to);
        switch (to) {
            case 1:
                return BILI;
            case 9:
                return ALI;
            case 13:
                return DOLBY;
            case 14:
                return BILI_RTC;
            default:
                return UNUSED;
        }
    }

    public static void reset() {
        createCalls.clear();
        createToCalls.clear();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof P2PType && ((P2PType) other).value == value;
    }

    @Override
    public int hashCode() {
        return value;
    }

    @Override
    public String toString() {
        return "P2PType(" + value + ")";
    }
}
