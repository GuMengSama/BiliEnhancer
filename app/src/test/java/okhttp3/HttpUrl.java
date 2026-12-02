package okhttp3;

public final class HttpUrl {
    private final String path;

    public HttpUrl(String path) {
        this.path = path;
    }

    public String encodedPath() {
        return path;
    }
}
