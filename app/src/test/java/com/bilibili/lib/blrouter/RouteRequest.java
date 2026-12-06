package com.bilibili.lib.blrouter;

public class RouteRequest {
    private final String targetUri;

    public RouteRequest(String targetUri) {
        this.targetUri = targetUri;
    }

    public String getTargetUri() {
        return targetUri;
    }
}
