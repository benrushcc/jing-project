package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

@NetHandlerable
public final class TraceInterestInboundHandler extends NetHandler.TiHandler {
    public TraceInterestInboundHandler(Ch.TcCh ch) {
        super(ch);
    }

    @Override
    public void onInit() {
        ch().subscribeWrite();
    }

    @Override
    public void onWritabilityChanged(boolean writable) {
        NetTrace.add("writable-" + writable);
        if (writable) {
            ch().unsubscribeWrite();
        }
        ch().broadcast();
    }
}
