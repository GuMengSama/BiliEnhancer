package io.github.bilipure.fakehost.feed;

import com.bilibili.adcommon.data.AdInfo;
import com.google.gson.annotations.SerializedName;
import java.util.List;

/** `banner_v8` and `banner_single_v8`: a card whose body is a non-final list of banner items. */
public final class BannerCard extends FeedCard {
    @SerializedName("banner_item")
    private List<BannerItem> e;

    public BannerCard(String cardType, List<BannerItem> items, AdInfo adInfo) {
        super(cardType, "banner", "banner", adInfo);
        this.e = items;
    }

    public List<BannerItem> items() {
        return e;
    }
}
