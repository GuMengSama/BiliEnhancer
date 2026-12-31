package kntr.base.moss.ignet.impl.grpc;

import io.github.bilienhancer.fakehost.Ctx;
import io.github.bilienhancer.fakehost.Descriptor;
import io.github.bilienhancer.fakehost.MossCallback;
import io.github.bilienhancer.fakehost.RestSpec;

import java.util.function.BiConsumer;

public final class GrpcEngine {
    public MossCallback seenCallback;
    public byte[] seenRequest;
    public RestSpec seenRest;
    /** Answers the calls made from now on. */
    public BiConsumer<byte[], MossCallback> onCall;

    public void a(Ctx ctx, Descriptor descriptor, byte[] request, MossCallback callback, RestSpec rest) {
        seenCallback = callback;
        seenRequest = request;
        seenRest = rest;
        if (onCall != null) onCall.accept(request, callback);
    }

    // Decoys the adapter must not pick.
    private void a(Ctx ctx, Descriptor descriptor, byte[] request, MossCallback callback, Object other) {
    }

    public static void b(Ctx ctx, Descriptor descriptor, byte[] request, MossCallback callback, RestSpec rest) {
    }

    public void c(Ctx ctx, Descriptor descriptor, String request, MossCallback callback, RestSpec rest) {
    }
}
