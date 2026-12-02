package io.jingproject.netcodec;

import io.jingproject.common.log.Logger;
import io.jingproject.common.log.LoggerFactory;
import io.jingproject.net.TcpChannel;
import io.jingproject.net.TcpInboundHandler;

public final class TcpInboundLoggingHandler implements TcpInboundHandler {
    private static final Logger log = LoggerFactory.getLogger(TcpInboundLoggingHandler.class);

}
