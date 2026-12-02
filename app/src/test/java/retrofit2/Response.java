package retrofit2;

public final class Response {
    public final Object body;
    public final okhttp3.Response raw;

    private Response(Object body, okhttp3.Response raw) {
        this.body = body;
        this.raw = raw;
    }

    public static Response success(Object body) {
        return success(body, new okhttp3.Response("/"));
    }

    public static Response success(Object body, okhttp3.Response raw) {
        return new Response(body, raw);
    }
}
