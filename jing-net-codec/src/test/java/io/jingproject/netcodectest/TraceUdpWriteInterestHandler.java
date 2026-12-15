package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

@NetHandlerable
public final class TraceUdpWriteInterestHandler extends NetHandler.UiHandler {
    public TraceUdpWriteInterestHandler(Ch.UCh ch) {
        super(ch);
    }

    @Override
    public void onInit() {
        ch().subscribeWrite();
    }

    @Override
    public void onWritabilityChanged(boolean writable) {
        NetTrace.add("udp-write-" + writable);
        if (writable) {
            ch().unsubscribeWrite();
        }
        ch().broadcast();
    }
}
