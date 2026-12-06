package com.bilibili.lib.blrouter;

public class RouteResponse {
    public enum Code {
        OK,
        NOT_FOUND,
    }

    public final Code code;
    public final RouteRequest request;

    public RouteResponse(Code code, RouteRequest request) {
        this.code = code;
        this.request = request;
    }
}
