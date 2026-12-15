package io.jingproject.netcodec;

import io.jingproject.common.log.Logger;
import io.jingproject.common.log.LoggerFactory;
import io.jingproject.net.Ch;
import io.jingproject.net.Loc;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

import java.nio.charset.StandardCharsets;

@NetHandlerable
public final class UdpOutboundLoggingHandler extends NetHandler.UoHandler {
    private static final Logger log = LoggerFactory.getLogger(UdpOutboundLoggingHandler.class);

    public UdpOutboundLoggingHandler(Ch.UCh ch) {
        super(ch);
    }

    @Override
    public void onMsg(Object msg, Loc remote) {
        log.info("udp outbound to " + remote + " : " + text(msg));
        ch().broadcast();
    }

    private static String text(Object msg) {
        if (msg instanceof byte[] bytes) {
            return new String(bytes, StandardCharsets.UTF_8);
        }
        return String.valueOf(msg);
    }
}
