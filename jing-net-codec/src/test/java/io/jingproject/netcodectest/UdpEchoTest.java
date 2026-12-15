package io.jingproject.netcodectest;

import io.jingproject.net.ChRef;
import io.jingproject.net.Conf;
import io.jingproject.net.Coor;
import io.jingproject.net.Loc;
import io.jingproject.net.NetOps;
import io.jingproject.netcodec.UdpInboundLoggingHandler;
import io.jingproject.netcodec.UdpOutboundLoggingHandler;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

public final class UdpEchoTest {
    @Test
    public void echo() throws Exception {
        UdpCaptureInboundHandler.reset();
        int port = freePort();
        Coor coor = new Coor(1);
        coor.start();
        try {
            Conf.Result<ChRef.URef> server = new Conf.UConf()
                    .seq(0)
                    .local(new Loc(NetOps.afInetCode(), "127.0.0.1", port))
                    .inboundHandlers(List.of(UdpEchoInboundHandler.class, UdpInboundLoggingHandler.class))
                    .outboundHandlers(List.of(UdpOutboundLoggingHandler.class, UdpSendOutboundHandler.class))
                    .configure(coor);
            Assertions.assertTrue(server.isSuccess(), failure(server));
            Conf.Result<ChRef.URef> client = new Conf.UConf()
                    .seq(0)
                    .remote(new Loc(NetOps.afInetCode(), "127.0.0.1", port))
                    .inboundHandlers(List.of(UdpCaptureInboundHandler.class, UdpInboundLoggingHandler.class))
                    .outboundHandlers(List.of(UdpOutboundLoggingHandler.class, UdpSendOutboundHandler.class))
                    .configure(coor);
            Assertions.assertTrue(client.isSuccess(), failure(client));
            byte[] payload = "udp-echo".getBytes(StandardCharsets.UTF_8);
            client.result().writeAndSync(payload);
            byte[] received = UdpCaptureInboundHandler.await(5, TimeUnit.SECONDS);
            Assertions.assertArrayEquals(payload, received);
        } finally {
            coor.stop();
        }
    }

    private static String failure(Conf.Result<?> result) {
        if (result.failures() == null) {
            return "configure failed";
        }
        return "configure failed with " + result.failures().length + " failures";
    }

    private static int freePort() throws Exception {
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
