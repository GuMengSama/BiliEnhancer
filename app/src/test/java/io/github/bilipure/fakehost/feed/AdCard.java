package io.github.bilipure.fakehost.feed;

import com.bilibili.adcommon.data.AdInfo;
import com.bilibili.adcommon.data.IAdInfo;
import com.bilibili.adcommon.data.IAdReportInfo;

/** The host's ad data class: a card that is also an {@link IAdInfo}, whatever its goto says. */
public final class AdCard extends FeedCard implements IAdInfo {
    public AdCard(String cardType, String cardGoto, String goTo, AdInfo adInfo) {
        super(cardType, cardGoto, goTo, adInfo);
    }

    @Override
    public IAdReportInfo getReportInfo() {
        return null;
    }
}
