package kntr.base.moss.ignet.impl.grpc;

import io.github.bilipure.fakehost.Ctx;
import io.github.bilipure.fakehost.Descriptor;
import io.github.bilipure.fakehost.MossCallback;
import io.github.bilipure.fakehost.RestSpec;

public final class GrpcEngine {
    public MossCallback seenCallback;
    public byte[] seenRequest;
    public RestSpec seenRest;

    public void a(Ctx ctx, Descriptor descriptor, byte[] request, MossCallback callback, RestSpec rest) {
        seenCallback = callback;
        seenRequest = request;
        seenRest = rest;
    }

    // Decoys the adapter must not pick.
    private void a(Ctx ctx, Descriptor descriptor, byte[] request, MossCallback callback, Object other) {
    }

    public static void b(Ctx ctx, Descriptor descriptor, byte[] request, MossCallback callback, RestSpec rest) {
    }

    public void c(Ctx ctx, Descriptor descriptor, String request, MossCallback callback, RestSpec rest) {
    }
}
