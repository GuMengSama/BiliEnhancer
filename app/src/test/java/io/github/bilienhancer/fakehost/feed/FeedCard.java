package io.github.bilienhancer.fakehost.feed;

import com.bilibili.adcommon.data.AdInfo;
import com.bilibili.pegasus.data.base.BasePegasusData;
import com.google.gson.annotations.SerializedName;

public class FeedCard implements BasePegasusData {
    @SerializedName("card_type")
    private final String a;

    @SerializedName("card_goto")
    private final String b;

    @SerializedName("goto")
    private final String c;

    @SerializedName("ad_info")
    private final AdInfo d;

    @SerializedName("title")
    private final String title;
    private final String uri;

    public FeedCard(String cardType, String cardGoto, String goTo, AdInfo adInfo) {
        this(cardType, cardGoto, goTo, adInfo, null, null);
    }

    public FeedCard(String cardType, String cardGoto, String goTo, AdInfo adInfo, String title, String uri) {
        this.a = cardType;
        this.b = cardGoto;
        this.c = goTo;
        this.d = adInfo;
        this.title = title;
        this.uri = uri;
    }

    @Override
    public String getCardType() {
        return a;
    }

    @Override
    public String getCardGoto() {
        return b;
    }

    @Override
    public String getGoTo() {
        return c;
    }

    @Override
    public AdInfo getAdInfo() {
        return d;
    }

    @Override
    public String getTitle() {
        return title;
    }

    @Override
    public String getUri() {
        return uri;
    }
}
