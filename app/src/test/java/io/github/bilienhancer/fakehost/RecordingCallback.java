package io.github.bilienhancer.fakehost;

import java.util.ArrayList;
import java.util.List;

public final class RecordingCallback implements MossCallback {
    public final List<byte[]> replies = new ArrayList<>();
    public final List<Exception> errors = new ArrayList<>();
    public int completed;

    @Override
    public void onError(Exception error) {
        errors.add(error);
    }

    @Override
    public void onNext(byte[] bytes) {
        replies.add(bytes);
    }

    @Override
    public void onCompleted() {
        completed++;
    }
}
