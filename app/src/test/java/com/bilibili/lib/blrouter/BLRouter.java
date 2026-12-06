package com.bilibili.lib.blrouter;

import android.content.Context;

public class BLRouter {
    public static int passthroughCalls = 0;

    public static RouteResponse routeTo(RouteRequest request, Context context) {
        passthroughCalls++;
        return new RouteResponse(RouteResponse.Code.NOT_FOUND, request);
    }
}
