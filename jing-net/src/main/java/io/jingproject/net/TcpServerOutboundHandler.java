package io.jingproject.net;

public interface TcpServerOutboundHandler extends Handler<TcpServerCh, TcpServerFailure> {

    default void onInit(TcpServerCh channel) {
        throw new UnsupportedOperationException();
    }

    default void onUpdate(TcpServerCh channel, Object oldData, Object newData) {
        throw new UnsupportedOperationException();
    }

    default void onTimeout(TcpServerCh channel, Object msg) {
        throw new UnsupportedOperationException();
    }

    default void onClosure(TcpServerCh channel) {
        throw new UnsupportedOperationException();
    }

    default void onRemoved(TcpServerCh channel) {
        throw new UnsupportedOperationException();
    }

}
