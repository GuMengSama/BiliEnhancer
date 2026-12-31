package com.bilibili.pegasus.data.base;

import com.bilibili.adcommon.data.AdInfo;
import com.bilibili.pegasus.PegasusHolderData;

public interface BasePegasusData extends PegasusHolderData {
    AdInfo getAdInfo();

    String getCardGoto();

    String getCardType();

    String getGoTo();

    String getTitle();

    String getUri();
}
