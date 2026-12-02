package io.jingproject.net;

import io.jingproject.common.anno.ProcessorApi;

@ProcessorApi
public interface UdpOutboundHandler extends NetHandler {

    default void onInit(UdpChannel channel) {
        throw new UnsupportedOperationException();
    }

    default void onUpdate(UdpChannel channel, Object data) {
        throw new UnsupportedOperationException();
    }

    default void onMsg(UdpChannel channel, Object msg) {
        throw new UnsupportedOperationException();
    }

    default void onTimeout(UdpChannel channel, Object msg) {
        throw new UnsupportedOperationException();
    }

    default void onClosure(UdpChannel channel) {
        throw new UnsupportedOperationException();
    }

    default void onRemoved(UdpChannel channel) {
        throw new UnsupportedOperationException();
    }

}
