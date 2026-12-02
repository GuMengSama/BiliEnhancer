package bolts;

public class Task<R> {
    private final R result;
    private final Exception error;

    private Task(R result, Exception error) {
        this.result = result;
        this.error = error;
    }

    public static <R> Task<R> forResult(R result) {
        return new Task<>(result, null);
    }

    public static <R> Task<R> forError(Exception error) {
        return new Task<>(null, error);
    }

    public R getResult() {
        return result;
    }

    public Exception getError() {
        return error;
    }
}
