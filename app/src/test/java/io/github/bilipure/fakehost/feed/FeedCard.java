package io.github.bilipure.fakehost.feed;

import com.bilibili.adcommon.data.AdInfo;
import com.bilibili.pegasus.data.base.BasePegasusData;
import com.google.gson.annotations.SerializedName;

/** An organic card. The fields carry R8 names, the Gson names are the server's. */
public class FeedCard implements BasePegasusData {
    @SerializedName("card_type")
    private final String a;

    @SerializedName("card_goto")
    private final String b;

    @SerializedName("goto")
    private final String c;

    @SerializedName("ad_info")
    private final AdInfo d;

    public FeedCard(String cardType, String cardGoto, String goTo, AdInfo adInfo) {
        this.a = cardType;
        this.b = cardGoto;
        this.c = goTo;
        this.d = adInfo;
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
}
