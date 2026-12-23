package io.github.bilienhancer.fakehost;

/** Same shape as the host's callback interface: two abstract methods and default methods. */
public interface MossCallback {
    default long a(byte[] bytes) {
        return 0L;
    }

    void onError(Exception error);

    void onNext(byte[] bytes);

    default void onCompleted() {
    }

    default void onValid() {
    }

    default void onUpstreamAck(Long ack) {
    }
}
