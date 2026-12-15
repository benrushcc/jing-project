package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

@NetHandlerable
public final class TraceTcpInboundAHandler extends NetHandler.TiHandler {
    public TraceTcpInboundAHandler(Ch.TcCh ch) {
        super(ch);
    }

    @Override
    public void onInit() {
        NetTrace.add("in-a-init");
    }

    @Override
    public void onRemove() {
        NetTrace.add("in-a-remove");
    }
}
