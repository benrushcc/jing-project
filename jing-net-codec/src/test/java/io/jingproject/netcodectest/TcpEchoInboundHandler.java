package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

@NetHandlerable
public final class TcpEchoInboundHandler extends NetHandler.TiHandler {
    public TcpEchoInboundHandler(Ch.TcCh ch) {
        super(ch);
    }

    @Override
    public void onMsg(Object msg) {
        ch().ref().write(msg).sync();
        ch().broadcast();
    }
}
