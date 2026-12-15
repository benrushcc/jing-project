package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

@NetHandlerable
public final class TraceTcpOutboundBHandler extends NetHandler.ToHandler {
    public TraceTcpOutboundBHandler(Ch.TcCh ch) {
        super(ch);
    }

    @Override
    public void onInit() {
        NetTrace.add("out-b-init");
    }

    @Override
    public void onRemove() {
        NetTrace.add("out-b-remove");
    }

    @Override
    public void onClosure() {
        NetTrace.add("out-b-closure");
    }
}
