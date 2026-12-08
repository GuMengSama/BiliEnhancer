package com.bilibili.adcommon.data;

import com.google.gson.annotations.SerializedName;

public final class AdInfo implements IAdInfo {
    @SerializedName("is_ad_loc")
    private boolean a;

    @SerializedName("is_ad")
    private boolean j;

    @SerializedName("is_ad")
    public static final boolean DEFAULT_IS_AD = true;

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
