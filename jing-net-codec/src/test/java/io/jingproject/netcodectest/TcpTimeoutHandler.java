package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@NetHandlerable
public final class TcpTimeoutHandler extends NetHandler.TiHandler {
    private static final AtomicReference<CountDownLatch> LATCH = new AtomicReference<>(new CountDownLatch(1));

    public TcpTimeoutHandler(Ch.TcCh ch) {
        super(ch);
    }

    @Override
    public void onInit() {
        timeout("tick", Duration.ofMillis(50));
    }

    @Override
    public void onTimeout(Object data) {
        LATCH.get().countDown();
    }

    public static void reset() {
        LATCH.set(new CountDownLatch(1));
    }

    public static boolean await() throws Exception {
        return LATCH.get().await(5, TimeUnit.SECONDS);
    }
}
