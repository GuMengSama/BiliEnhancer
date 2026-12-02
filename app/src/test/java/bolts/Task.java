package bolts;

public class Task<R> {
    private final R result;

    private Task(R result) {
        this.result = result;
    }

    public static <R> Task<R> forResult(R result) {
        return new Task<>(result);
    }

    public R getResult() {
        return result;
    }
}
