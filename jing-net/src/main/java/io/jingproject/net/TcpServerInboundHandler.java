package io.jingproject.net;

import io.jingproject.common.anno.ProcessorApi;

import java.util.List;
import java.util.Map;

@ProcessorApi
public interface TcpServerInboundHandler extends Handler<TcpServerCh, TcpServerFailure> {

    default Map<String, Object> configureChildOptions(TcpServerCh tcpServerCh) {
        throw new UnsupportedOperationException();
    }

    default Map<Class<?>, Object> configureChildResources(TcpServerCh tcpServerCh) {
        throw new UnsupportedOperationException();
    }

    List<Class<? extends TcpInboundHandler>> configureChildInboundHandlers(TcpServerCh tcpServerCh);

    List<Class<? extends TcpOutboundHandler>> configureChildOutboundHandlers(TcpServerCh tcpServerCh);

}
