package com.bilibili.ad.reward;

import android.os.Bundle;
import java.util.ArrayList;
import java.util.List;

/** The host's reward ad display as the skip rule sees it: attach, the R8-named grant method, close, and its host profile. */
public final class RewardAdDisplay {
    public enum RendererRewardTransition { NONE, NATURAL_COMPLETION, STATE_ONLY }

    public final List<String> events = new ArrayList<>();
    private final RewardAdDisplayHostProfile g;
    private final boolean grantFails;

    public RewardAdDisplay(RewardAdDisplayHostProfile profile, boolean grantFails) {
        this.g = profile;
        this.grantFails = grantFails;
    }

    public void attach(Bundle bundle) {
        events.add("attach");
    }

    public final void B(String reason, RendererRewardTransition transition) {
        if (grantFails) throw new IllegalStateException("grant failed");
        events.add("grant " + reason + " " + transition);
    }

    public void close() {
        events.add("close");
    }
}
