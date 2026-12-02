package io.jingproject.net;

import io.jingproject.common.anno.ProcessorApi;

import java.util.List;
import java.util.Map;

@ProcessorApi
public interface TcpServerInboundHandler extends NetHandler {

    default void onInit(TcpServerChannel tcpServerChannel) {
        throw new UnsupportedOperationException();
    }

    default Map<String, Object> configureChildOptions(TcpServerChannel tcpServerChannel) {
        throw new UnsupportedOperationException();
    }

    default Map<Class<?>, Object> configureChildResources(TcpServerChannel tcpServerChannel) {
        throw new UnsupportedOperationException();
    }

    List<Class<? extends TcpInboundHandler>> configureChildInboundHandlers(TcpServerChannel tcpServerChannel);

    List<Class<? extends TcpOutboundHandler>> configureChildOutboundHandlers(TcpServerChannel tcpServerChannel);

    default void onRemoved(TcpServerChannel tcpServerChannel) {
        throw new UnsupportedOperationException();
    }

}
