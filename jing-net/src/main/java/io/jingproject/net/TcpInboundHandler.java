package io.jingproject.net;

import io.jingproject.common.anno.ProcessorApi;

@ProcessorApi
public interface TcpInboundHandler extends Handler<TcpCh, TcpFailure> {

    default void onMsg(TcpCh ch, Object msg) {
        throw new UnsupportedOperationException();
    }

    default void onTimeout(TcpCh ch, Object msg) {
        throw new UnsupportedOperationException();
    }

    default void onClosure(TcpCh ch) {
        throw new UnsupportedOperationException();
    }

}
