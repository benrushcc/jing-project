package io.jingproject.net;

public interface TcpServerOutboundHandler extends NetHandler {

    default void onInit(TcpServerChannel channel) {
        throw new UnsupportedOperationException();
    }

    default void onUpdate(TcpServerChannel channel, Object oldData, Object newData) {
        throw new UnsupportedOperationException();
    }

    default void onTimeout(TcpServerChannel channel, Object msg) {
        throw new UnsupportedOperationException();
    }

    default void onClosure(TcpServerChannel channel) {
        throw new UnsupportedOperationException();
    }

    default void onRemoved(TcpServerChannel channel) {
        throw new UnsupportedOperationException();
    }

}
