package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

@NetHandlerable
public final class TraceUdpOutboundHandler extends NetHandler.UoHandler {
    public TraceUdpOutboundHandler(Ch.UCh ch) {
        super(ch);
    }

    @Override
    public void onClosure() {
        NetTrace.add("udp-closure");
    }
}
