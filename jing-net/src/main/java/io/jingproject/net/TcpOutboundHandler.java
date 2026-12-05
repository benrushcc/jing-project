package io.jingproject.net;

import io.jingproject.common.anno.ProcessorApi;

@ProcessorApi
@SuppressWarnings("unused")
public interface TcpOutboundHandler extends Handler<TcpCh, TcpFailure> {

    default void onBlocked(TcpCh channel) {
        throw new UnsupportedOperationException();
    }

    default void onMsg(TcpCh channel, Object msg) {
        throw new UnsupportedOperationException();
    }

    default void onTimeout(TcpCh channel, Object msg) {
        throw new UnsupportedOperationException();
    }

    default void onClosure(TcpCh channel) {
        throw new UnsupportedOperationException();
    }

}
