package okhttp3;

public final class Response {
    private final Request request;

    public Response(String path) {
        this.request = new Request(new HttpUrl(path));
    }

    public Request request() {
        return request;
    }
}
