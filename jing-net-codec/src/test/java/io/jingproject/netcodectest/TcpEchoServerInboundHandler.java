package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;
import io.jingproject.netcodec.TcpInboundLoggingHandler;
import io.jingproject.netcodec.TcpOutboundLoggingHandler;

import java.util.List;

@NetHandlerable
public final class TcpEchoServerInboundHandler extends NetHandler.TsiHandler {
    public TcpEchoServerInboundHandler(Ch.TsCh ch) {
        super(ch);
    }

    @Override
    public List<Class<? extends NetHandler.TiHandler>> onChildInboundHandlers() {
        return List.of(TcpEchoInboundHandler.class, TcpInboundLoggingHandler.class);
    }

    @Override
    public List<Class<? extends NetHandler.ToHandler>> onChildOutboundHandlers() {
        return List.of(TcpOutboundLoggingHandler.class, TcpSendOutboundHandler.class);
    }
}
