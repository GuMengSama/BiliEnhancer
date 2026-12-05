package io.github.bilienhancer.fakehost.feed;

import com.google.gson.annotations.SerializedName;

public final class BannerItem {
    @SerializedName("type")
    private final String a;

    @SerializedName("id")
    private final long b;

    public BannerItem(String type, long id) {
        this.a = type;
        this.b = id;
    }

    public String type() {
        return a;
    }

    public long id() {
        return b;
    }
}
