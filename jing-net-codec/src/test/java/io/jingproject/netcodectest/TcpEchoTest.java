package io.jingproject.netcodectest;

import io.jingproject.net.ChRef;
import io.jingproject.net.Conf;
import io.jingproject.net.Coor;
import io.jingproject.net.Loc;
import io.jingproject.net.NetOps;
import io.jingproject.netcodec.TcpInboundLoggingHandler;
import io.jingproject.netcodec.TcpOutboundLoggingHandler;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

public final class TcpEchoTest {
    @Test
    public void echo() throws Exception {
        TcpCaptureInboundHandler.reset();
        int port = freePort();
        Coor coor = new Coor(1);
        coor.start();
        try {
            Conf.Result<ChRef.TsRef> server = new Conf.TsConf()
                    .seq(0)
                    .local(new Loc(NetOps.afInetCode(), "127.0.0.1", port))
                    .backlog(64)
                    .inboundHandler(TcpEchoServerInboundHandler.class)
                    .outboundHandler(TcpServerOutboundHandler.class)
                    .configure(coor);
            Assertions.assertTrue(server.isSuccess(), failure(server));
            Conf.Result<ChRef.TcRef> client = new Conf.TcConf()
                    .seq(0)
                    .remote(new Loc(NetOps.afInetCode(), "127.0.0.1", port))
                    .connectTimeout(java.time.Duration.ofSeconds(5))
                    .inboundHandlers(List.of(TcpCaptureInboundHandler.class, TcpInboundLoggingHandler.class))
                    .outboundHandlers(List.of(TcpOutboundLoggingHandler.class, TcpSendOutboundHandler.class))
                    .configure(coor);
            Assertions.assertTrue(client.isSuccess(), failure(client));
            byte[] payload = "tcp-echo".getBytes(StandardCharsets.UTF_8);
            client.result().writeAndSync(payload);
            byte[] received = TcpCaptureInboundHandler.await(5, TimeUnit.SECONDS);
            Assertions.assertArrayEquals(payload, received);
        } finally {
            coor.stop();
        }
    }

    @Test
    public void handlerTimeout() throws Exception {
        TcpTimeoutHandler.reset();
        int port = freePort();
        Coor coor = new Coor(1);
        coor.start();
        try {
            Conf.Result<ChRef.TsRef> server = new Conf.TsConf()
                    .seq(0)
                    .local(new Loc(NetOps.afInetCode(), "127.0.0.1", port))
                    .inboundHandler(TcpEchoServerInboundHandler.class)
                    .outboundHandler(TcpServerOutboundHandler.class)
                    .configure(coor);
            Assertions.assertTrue(server.isSuccess(), failure(server));
            Conf.Result<ChRef.TcRef> client = new Conf.TcConf()
                    .seq(0)
                    .remote(new Loc(NetOps.afInetCode(), "127.0.0.1", port))
                    .connectTimeout(java.time.Duration.ofSeconds(5))
                    .inboundHandlers(List.of(TcpTimeoutHandler.class))
                    .outboundHandlers(List.of(TcpOutboundLoggingHandler.class, TcpSendOutboundHandler.class))
                    .configure(coor);
            Assertions.assertTrue(client.isSuccess(), failure(client));
            Assertions.assertTrue(TcpTimeoutHandler.await());
        } finally {
            coor.stop();
        }
    }

    @Test
    public void connectFailure() throws Exception {
        int port = freePort();
        Coor coor = new Coor(1);
        coor.start();
        try {
            Conf.Result<ChRef.TcRef> client = new Conf.TcConf()
                    .seq(0)
                    .remote(new Loc(NetOps.afInetCode(), "127.0.0.1", port))
                    .connectTimeout(java.time.Duration.ofSeconds(3))
                    .inboundHandlers(List.of(TcpInboundLoggingHandler.class))
                    .outboundHandlers(List.of(TcpOutboundLoggingHandler.class, TcpSendOutboundHandler.class))
                    .configure(coor);
            Assertions.assertTrue(client.isFailure());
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
