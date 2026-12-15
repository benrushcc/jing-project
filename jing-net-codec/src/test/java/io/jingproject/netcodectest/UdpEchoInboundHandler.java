package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.Loc;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

@NetHandlerable
public final class UdpEchoInboundHandler extends NetHandler.UiHandler {
    public UdpEchoInboundHandler(Ch.UCh ch) {
        super(ch);
    }

    @Override
    public void onMsg(Object msg, Loc remote) {
        ch().ref().write(msg, remote).sync();
        ch().broadcast();
    }
}
