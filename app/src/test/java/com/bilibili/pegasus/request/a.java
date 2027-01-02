package com.bilibili.pegasus.request;

import com.bilibili.okretro.ServiceGenerator;
import java.util.Set;
import kotlin.Lazy;
import kotlin.LazyKt;

/** The host's ApiManagerKt under the name R8 gives it. */
public final class a {
    public static volatile boolean a = true;
    public static volatile String c;
    public static final Lazy f = LazyKt.lazy(() -> ServiceGenerator.createService(FeedApi.class));

    /** Since 9.25. */
    public static final Set<String> g = Set.of("ts", "sign");
}
