package io.jingproject.netcodec;

import io.jingproject.common.log.Logger;
import io.jingproject.common.log.LoggerFactory;
import io.jingproject.net.Ch;
import io.jingproject.net.Loc;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

import java.nio.charset.StandardCharsets;

@NetHandlerable
public final class UdpInboundLoggingHandler extends NetHandler.UiHandler {
    private static final Logger log = LoggerFactory.getLogger(UdpInboundLoggingHandler.class);

    public UdpInboundLoggingHandler(Ch.UCh ch) {
        super(ch);
    }

    @Override
    public void onMsg(Object msg, Loc remote) {
        log.info("udp inbound from " + remote + " : " + text(msg));
        ch().broadcast();
    }

    private static String text(Object msg) {
        if (msg instanceof byte[] bytes) {
            return new String(bytes, StandardCharsets.UTF_8);
        }
        return String.valueOf(msg);
    }
}
