package com.bilibili.nativelibrary;

/** No library is loaded, so a call that reaches {@link #d} throws {@link UnsatisfiedLinkError}. */
public final class LibBili {
    private LibBili() {}

    public static native void d(long intervalSeconds, Rt rt);
}
