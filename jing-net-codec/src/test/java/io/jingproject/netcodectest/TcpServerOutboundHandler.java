package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

@NetHandlerable
public final class TcpServerOutboundHandler extends NetHandler.TsoHandler {
    public TcpServerOutboundHandler(Ch.TsCh ch) {
        super(ch);
    }
}
