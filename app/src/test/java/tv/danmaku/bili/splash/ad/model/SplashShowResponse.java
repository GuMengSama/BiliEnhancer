package tv.danmaku.bili.splash.ad.model;

import java.util.List;

public final class SplashShowResponse {
    private final List<Object> strategyList;

    public SplashShowResponse(List<Object> strategyList) {
        this.strategyList = strategyList;
    }

    public List<Object> getStrategyList() {
        return strategyList;
    }
}
