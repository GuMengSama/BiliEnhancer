package com.bilibili.adcommon.data;

import com.google.gson.annotations.SerializedName;

/** Field names are R8's; only the Gson names and the public getters are the host's own. */
public final class AdInfo implements IAdInfo {
    @SerializedName("is_ad_loc")
    private boolean a;

    @SerializedName("is_ad")
    private boolean j;

    public AdInfo(boolean isAd, boolean isAdLoc) {
        this.j = isAd;
        this.a = isAdLoc;
    }

    public boolean isAd() {
        return j;
    }

    public boolean isAdLoc() {
        return a;
    }

    @Override
    public IAdReportInfo getReportInfo() {
        return null;
    }
}
