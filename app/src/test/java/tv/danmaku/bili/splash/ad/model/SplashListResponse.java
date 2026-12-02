package tv.danmaku.bili.splash.ad.model;

import java.util.List;

public final class SplashListResponse {
    private final List<Object> splashList;
    private final List<Object> strategyList;

    public SplashListResponse(List<Object> splashList, List<Object> strategyList) {
        this.splashList = splashList;
        this.strategyList = strategyList;
    }

    public List<Object> getSplashList() {
        return splashList;
    }

    public List<Object> getStrategyList() {
        return strategyList;
    }
}
