package com.bilibili.pegasus;

public interface PegasusHolderData {
    default HolderExtra getExtra() {
        return new HolderExtra();
    }

    default HolderStyle getHolderStyle() {
        return new HolderStyle(true, true);
    }
}
