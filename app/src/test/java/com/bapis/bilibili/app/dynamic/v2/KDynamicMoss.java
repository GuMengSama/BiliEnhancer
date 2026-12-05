package com.bapis.bilibili.app.dynamic.v2;

import io.github.bilienhancer.fakehost.Descriptor;

public final class KDynamicMoss {
    public static final Companion Companion = new Companion();

    public static final class Companion {
        public final Descriptor getDynAllMethod() {
            return new Descriptor("bilibili.app.dynamic.v2", "Dynamic", "DynAll");
        }
    }
}
