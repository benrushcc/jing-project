package io.jingproject.net;

import io.jingproject.common.anno.ProcessorApi;

@ProcessorApi
public interface UdpOutboundHandler extends Handler<UdpCh, UdpFailure> {

    default void onMsg(UdpCh channel, Object msg) {
        throw new UnsupportedOperationException();
    }

    default void onTimeout(UdpCh channel, Object msg) {
        throw new UnsupportedOperationException();
    }

    default void onClosure(UdpCh channel) {
        throw new UnsupportedOperationException();
    }

}
