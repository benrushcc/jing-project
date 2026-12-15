package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

@NetHandlerable
public final class TraceTcpServerOutboundHandler extends NetHandler.TsoHandler {
    public TraceTcpServerOutboundHandler(Ch.TsCh ch) {
        super(ch);
    }

    @Override
    public void onClosure() {
        NetTrace.add("server-closure");
    }
}
