package io.github.bilienhancer.fakehost.feed;

import com.bilibili.adcommon.data.AdInfo;
import com.bilibili.adcommon.data.IAdInfo;
import com.bilibili.adcommon.data.IAdReportInfo;

public final class AdCard extends FeedCard implements IAdInfo {
    public AdCard(String cardType, String cardGoto, String goTo, AdInfo adInfo) {
        super(cardType, cardGoto, goTo, adInfo);
    }

    @Override
    public IAdReportInfo getReportInfo() {
        return null;
    }
}
