package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

@NetHandlerable
public final class TestTcpServerInboundHandler extends NetHandler.TsiHandler {
    private static final AtomicReference<List<Class<? extends NetHandler.TiHandler>>> INBOUND =
            new AtomicReference<>(List.of());
    private static final AtomicReference<List<Class<? extends NetHandler.ToHandler>>> OUTBOUND =
            new AtomicReference<>(List.of());

    public TestTcpServerInboundHandler(Ch.TsCh ch) {
        super(ch);
    }

    public static void reset() {
        INBOUND.set(List.of());
        OUTBOUND.set(List.of());
    }

    public static void setInbound(List<Class<? extends NetHandler.TiHandler>> handlers) {
        INBOUND.set(handlers);
    }

    public static void setOutbound(List<Class<? extends NetHandler.ToHandler>> handlers) {
        OUTBOUND.set(handlers);
    }

    @Override
    public List<Class<? extends NetHandler.TiHandler>> onChildInboundHandlers() {
        return INBOUND.get();
    }

    @Override
    public List<Class<? extends NetHandler.ToHandler>> onChildOutboundHandlers() {
        return OUTBOUND.get();
    }
}
