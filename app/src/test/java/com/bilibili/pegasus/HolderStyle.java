package com.bilibili.pegasus;

public final class HolderStyle {
    private final boolean doubleColumnCard;
    private final boolean smallCard;

    public HolderStyle(boolean doubleColumnCard, boolean smallCard) {
        this.doubleColumnCard = doubleColumnCard;
        this.smallCard = smallCard;
    }

    public boolean isDoubleColumnCard() {
        return doubleColumnCard;
    }

    public boolean isSmallCard() {
        return smallCard;
    }
}
