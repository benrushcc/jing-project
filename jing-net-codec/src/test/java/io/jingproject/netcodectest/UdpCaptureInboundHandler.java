package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.Loc;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@NetHandlerable
public final class UdpCaptureInboundHandler extends NetHandler.UiHandler {
    private static final AtomicReference<CompletableFuture<byte[]>> CAPTURED =
            new AtomicReference<>(new CompletableFuture<>());

    public UdpCaptureInboundHandler(Ch.UCh ch) {
        super(ch);
    }

    @Override
    public void onMsg(Object msg, Loc remote) {
        CAPTURED.get().complete((byte[]) msg);
        ch().broadcast();
    }

    public static void reset() {
        CAPTURED.set(new CompletableFuture<>());
    }

    public static byte[] await(long timeout, TimeUnit unit) throws Exception {
        return CAPTURED.get().get(timeout, unit);
    }
}
