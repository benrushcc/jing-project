package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

@NetHandlerable
public final class TraceTcpOutboundAHandler extends NetHandler.ToHandler {
    public TraceTcpOutboundAHandler(Ch.TcCh ch) {
        super(ch);
    }

    @Override
    public void onInit() {
        NetTrace.add("out-a-init");
    }

    @Override
    public void onRemove() {
        NetTrace.add("out-a-remove");
    }

    @Override
    public void onClosure() {
        NetTrace.add("out-a-closure");
    }
}
