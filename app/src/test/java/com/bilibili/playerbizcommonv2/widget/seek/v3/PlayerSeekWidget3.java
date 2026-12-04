package com.bilibili.playerbizcommonv2.widget.seek.v3;

import tv.danmaku.biliplayerv2.PlayerContainer;

/** The host's seek bar widget: bindPlayerContainer is what the sponsor-skip hook watches. */
public final class PlayerSeekWidget3 {
    public PlayerContainer container;

    public final void bindPlayerContainer(PlayerContainer playerContainer) {
        this.container = playerContainer;
    }
}
