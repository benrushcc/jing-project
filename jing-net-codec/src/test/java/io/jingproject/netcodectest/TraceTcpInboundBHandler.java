package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

@NetHandlerable
public final class TraceTcpInboundBHandler extends NetHandler.TiHandler {
    public TraceTcpInboundBHandler(Ch.TcCh ch) {
        super(ch);
    }

    @Override
    public void onInit() {
        NetTrace.add("in-b-init");
    }

    @Override
    public void onRemove() {
        NetTrace.add("in-b-remove");
    }
}
