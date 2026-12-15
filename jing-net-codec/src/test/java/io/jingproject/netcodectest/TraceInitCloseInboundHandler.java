package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

@NetHandlerable
public final class TraceInitCloseInboundHandler extends NetHandler.TiHandler {
    public TraceInitCloseInboundHandler(Ch.TcCh ch) {
        super(ch);
    }

    @Override
    public void onInit() {
        NetTrace.add("init-close");
        ch().close();
    }

    @Override
    public void onRemove() {
        NetTrace.add("init-close-remove");
    }
}
