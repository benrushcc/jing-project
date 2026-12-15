package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

@NetHandlerable
public final class TraceCloseInboundHandler extends NetHandler.TiHandler {
    public TraceCloseInboundHandler(Ch.TcCh ch) {
        super(ch);
    }

    @Override
    public void onMsg(Object msg) {
        NetTrace.add("close-msg");
        ch().close();
    }

    @Override
    public void onRemove() {
        NetTrace.add("close-remove");
    }
}
