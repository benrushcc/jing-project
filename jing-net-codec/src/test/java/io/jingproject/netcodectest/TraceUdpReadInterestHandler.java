package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

@NetHandlerable
public final class TraceUdpReadInterestHandler extends NetHandler.UiHandler {
    public TraceUdpReadInterestHandler(Ch.UCh ch) {
        super(ch);
    }

    @Override
    public void onInit() {
        ch().unsubscribeRead();
    }

    @Override
    public void onReadabilityChanged(boolean readable) {
        NetTrace.add("udp-read-" + readable);
        if (!readable) {
            ch().subscribeRead();
        }
        ch().broadcast();
    }
}
