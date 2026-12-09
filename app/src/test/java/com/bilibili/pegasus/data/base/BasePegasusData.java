package com.bilibili.pegasus.data.base;

import com.bilibili.adcommon.data.AdInfo;

public interface BasePegasusData {
    AdInfo getAdInfo();

    String getCardGoto();

    String getCardType();

    String getGoTo();

    String getTitle();

    String getUri();
}
