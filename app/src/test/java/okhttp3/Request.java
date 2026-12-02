package okhttp3;

public final class Request {
    private final HttpUrl url;

    public Request(HttpUrl url) {
        this.url = url;
    }

    public HttpUrl url() {
        return url;
    }
}
