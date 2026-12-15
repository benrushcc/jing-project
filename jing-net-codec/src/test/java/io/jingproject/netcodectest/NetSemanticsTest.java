package io.jingproject.netcodectest;

import io.jingproject.net.ChRef;
import io.jingproject.net.Conf;
import io.jingproject.net.Coor;
import io.jingproject.net.Failure;
import io.jingproject.net.Loc;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetOps;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class NetSemanticsTest {
    @BeforeEach
    public void reset() {
        NetTrace.reset(0);
        TestTcpServerInboundHandler.reset();
        TcpCaptureInboundHandler.reset();
    }

    @Test
    public void handlerLifecycleAndRefClose() throws Exception {
        int port = freePort();
        NetTrace.reset(4);
        Coor coor = new Coor(1);
        coor.start();
        try {
            startServer(coor, port);
            Conf.Result<ChRef.TcRef> client = connectClient(coor, port,
                    List.of(TraceTcpInboundAHandler.class, TraceTcpInboundBHandler.class),
                    List.of(TraceTcpOutboundAHandler.class, TraceTcpOutboundBHandler.class));
            Assertions.assertTrue(NetTrace.await(5, TimeUnit.SECONDS), () -> "events : " + NetTrace.events());
            Assertions.assertEquals(List.of("in-a-init", "in-b-init", "out-a-init", "out-b-init"),
                    NetTrace.events());
            NetTrace.reset(6);
            client.result().closeAndSync();
            Assertions.assertTrue(NetTrace.await(5, TimeUnit.SECONDS), () -> "events : " + NetTrace.events());
            Assertions.assertEquals(List.of("out-a-closure", "out-b-closure", "in-b-remove", "in-a-remove",
                    "out-b-remove", "out-a-remove"), NetTrace.events());
        } finally {
            coor.stop();
        }
    }

    @Test
    public void closeHintRaisesNoClosure() throws Exception {
        TestTcpServerInboundHandler.setInbound(List.of(TraceCloseInboundHandler.class));
        TestTcpServerInboundHandler.setOutbound(List.of(TraceTcpOutboundAHandler.class));
        int port = freePort();
        NetTrace.reset(1);
        Coor coor = new Coor(1);
        coor.start();
        try {
            startServer(coor, port);
            Conf.Result<ChRef.TcRef> client = connectClient(coor, port, List.of(),
                    List.of(TcpSendOutboundHandler.class));
            Assertions.assertTrue(NetTrace.await(5, TimeUnit.SECONDS), () -> "events : " + NetTrace.events());
            NetTrace.reset(3);
            client.result().writeAndSync("close".getBytes(StandardCharsets.UTF_8));
            Assertions.assertTrue(NetTrace.await(5, TimeUnit.SECONDS), () -> "events : " + NetTrace.events());
            Assertions.assertEquals(List.of("close-msg", "close-remove", "out-a-remove"), NetTrace.events());
        } finally {
            coor.stop();
        }
    }

    @Test
    public void initCloseStopsRemainingHandlers() throws Exception {
        TestTcpServerInboundHandler.setInbound(
                List.of(TraceInitCloseInboundHandler.class, TraceTcpInboundBHandler.class));
        TestTcpServerInboundHandler.setOutbound(List.of(TraceTcpOutboundAHandler.class));
        int port = freePort();
        NetTrace.reset(2);
        Coor coor = new Coor(1);
        coor.start();
        try {
            startServer(coor, port);
            connectClient(coor, port, List.of(), List.of());
            Assertions.assertTrue(NetTrace.await(5, TimeUnit.SECONDS), () -> "events : " + NetTrace.events());
            Assertions.assertEquals(List.of("init-close", "init-close-remove"), NetTrace.events());
        } finally {
            coor.stop();
        }
    }

    @Test
    public void shutdownRaisesNoClosure() throws Exception {
        int port = freePort();
        NetTrace.reset(1);
        Coor coor = new Coor(1);
        coor.start();
        try {
            startServer(coor, port);
            Conf.Result<ChRef.TcRef> client = connectClient(coor, port, List.of(),
                    List.of(TraceTcpOutboundAHandler.class));
            Assertions.assertTrue(NetTrace.await(5, TimeUnit.SECONDS), () -> "events : " + NetTrace.events());
            NetTrace.reset(1);
            client.result().shutdownAndSync(Duration.ofSeconds(5));
            Assertions.assertTrue(NetTrace.await(5, TimeUnit.SECONDS), () -> "events : " + NetTrace.events());
            Assertions.assertEquals(List.of("out-a-remove"), NetTrace.events());
        } finally {
            coor.stop();
        }
    }

    @Test
    public void interestRegistrationRaisesCallbacks() throws Exception {
        int port = freePort();
        NetTrace.reset(2);
        Coor coor = new Coor(1);
        coor.start();
        try {
            startServer(coor, port);
            connectClient(coor, port, List.of(TraceInterestInboundHandler.class), List.of());
            Assertions.assertTrue(NetTrace.await(5, TimeUnit.SECONDS), () -> "events : " + NetTrace.events());
            Assertions.assertEquals(List.of("writable-true", "writable-false"), NetTrace.events());
        } finally {
            coor.stop();
        }
    }

    @Test
    public void udpReadInterestCanPauseAndResume() throws Exception {
        int port = freePort();
        NetTrace.reset(2);
        Coor coor = new Coor(1);
        coor.start();
        try {
            Conf.Result<ChRef.URef> udp = new Conf.UConf()
                    .seq(0)
                    .local(new Loc(NetOps.afInetCode(), "127.0.0.1", port))
                    .inboundHandlers(List.of(TraceUdpReadInterestHandler.class))
                    .configure(coor);
            Assertions.assertTrue(udp.isSuccess(), failure(udp));
            Assertions.assertTrue(NetTrace.await(5, TimeUnit.SECONDS), () -> "events : " + NetTrace.events());
            Assertions.assertEquals(List.of("udp-read-false", "udp-read-true"), NetTrace.events());
        } finally {
            coor.stop();
        }
    }

    @Test
    public void udpWriteInterestRaisesCallbacks() throws Exception {
        int port = freePort();
        NetTrace.reset(2);
        Coor coor = new Coor(1);
        coor.start();
        try {
            Conf.Result<ChRef.URef> udp = new Conf.UConf()
                    .seq(0)
                    .local(new Loc(NetOps.afInetCode(), "127.0.0.1", port))
                    .inboundHandlers(List.of(TraceUdpWriteInterestHandler.class))
                    .configure(coor);
            Assertions.assertTrue(udp.isSuccess(), failure(udp));
            Assertions.assertTrue(NetTrace.await(5, TimeUnit.SECONDS), () -> "events : " + NetTrace.events());
            Assertions.assertEquals(List.of("udp-write-true", "udp-write-false"), NetTrace.events());
        } finally {
            coor.stop();
        }
    }

    @Test
    public void serverRefCloseRaisesOutboundClosure() throws Exception {
        int port = freePort();
        NetTrace.reset(1);
        Coor coor = new Coor(1);
        coor.start();
        try {
            Conf.Result<ChRef.TsRef> server = new Conf.TsConf()
                    .seq(0)
                    .local(new Loc(NetOps.afInetCode(), "127.0.0.1", port))
                    .outboundHandler(TraceTcpServerOutboundHandler.class)
                    .configure(coor);
            Assertions.assertTrue(server.isSuccess(), failure(server));
            server.result().closeAndSync();
            Assertions.assertTrue(NetTrace.await(5, TimeUnit.SECONDS), () -> "events : " + NetTrace.events());
            Assertions.assertEquals(List.of("server-closure"), NetTrace.events());
        } finally {
            coor.stop();
        }
    }

    @Test
    public void udpRefCloseRaisesOutboundClosure() throws Exception {
        int port = freePort();
        NetTrace.reset(1);
        Coor coor = new Coor(1);
        coor.start();
        try {
            Conf.Result<ChRef.URef> udp = new Conf.UConf()
                    .seq(0)
                    .local(new Loc(NetOps.afInetCode(), "127.0.0.1", port))
                    .outboundHandlers(List.of(TraceUdpOutboundHandler.class))
                    .configure(coor);
            Assertions.assertTrue(udp.isSuccess(), failure(udp));
            udp.result().closeAndSync();
            Assertions.assertTrue(NetTrace.await(5, TimeUnit.SECONDS), () -> "events : " + NetTrace.events());
            Assertions.assertEquals(List.of("udp-closure"), NetTrace.events());
        } finally {
            coor.stop();
        }
    }

    @Test
    public void exitRaisesNoClosure() throws Exception {
        TestTcpServerInboundHandler.setOutbound(List.of(TraceTcpOutboundAHandler.class));
        int port = freePort();
        NetTrace.reset(1);
        Coor coor = new Coor(1);
        coor.start();
        boolean stopped = false;
        try {
            startServer(coor, port);
            connectClient(coor, port, List.of(), List.of());
            Assertions.assertTrue(NetTrace.await(5, TimeUnit.SECONDS), () -> "events : " + NetTrace.events());
            NetTrace.reset(1);
            coor.stop();
            stopped = true;
            Assertions.assertTrue(NetTrace.await(5, TimeUnit.SECONDS), () -> "events : " + NetTrace.events());
            Assertions.assertEquals(List.of("out-a-remove"), NetTrace.events());
        } finally {
            if (!stopped) {
                coor.stop();
            }
        }
    }

    @Test
    public void messageReplacementPropagates() throws Exception {
        TestTcpServerInboundHandler.setInbound(
                List.of(TcpTransformInboundHandler.class, TcpCaptureInboundHandler.class));
        int port = freePort();
        Coor coor = new Coor(1);
        coor.start();
        try {
            startServer(coor, port);
            Conf.Result<ChRef.TcRef> client = connectClient(coor, port, List.of(),
                    List.of(TcpTransformOutboundHandler.class, TcpSendOutboundHandler.class));
            byte[] payload = "chain".getBytes(StandardCharsets.UTF_8);
            client.result().writeAndSync(payload);
            byte[] received = TcpCaptureInboundHandler.await(5, TimeUnit.SECONDS);
            byte[] expected = new byte[payload.length + 2];
            expected[0] = 2;
            expected[1] = 1;
            System.arraycopy(payload, 0, expected, 2, payload.length);
            Assertions.assertArrayEquals(expected, received);
        } finally {
            coor.stop();
        }
    }

    @Test
    public void exitOrdersConfigurationRequests() throws Exception {
        AtomicReference<Conf.Result<ChRef.TsRef>> before = new AtomicReference<>();
        AtomicReference<Conf.Result<ChRef.TsRef>> after = new AtomicReference<>();
        ExitOrderingHandler.prepare(before, after);
        int port = freePort();
        Coor coor = new Coor(1);
        coor.start();
        try {
            Conf.Result<ChRef.TsRef> server = new Conf.TsConf()
                    .seq(0)
                    .local(new Loc(NetOps.afInetCode(), "127.0.0.1", port))
                    .inboundHandler(ExitOrderingHandler.class)
                    .configure(coor);
            Assertions.assertTrue(server.isSuccess(), failure(server));
            Conf.Result<ChRef.TsRef> beforeResult = awaitResult(before, 5, TimeUnit.SECONDS);
            Conf.Result<ChRef.TsRef> afterResult = awaitResult(after, 5, TimeUnit.SECONDS);
            Assertions.assertNotNull(beforeResult);
            Assertions.assertTrue(beforeResult.isSuccess());
            Assertions.assertNotNull(afterResult);
            Assertions.assertTrue(afterResult.isFailure());
            Assertions.assertEquals(Failure.Op.EXIT, afterResult.failures()[0].op());
        } finally {
            coor.stop();
        }
    }

    @Test
    public void exitTimeoutAbandonsPendingConfiguration() throws Exception {
        AtomicReference<Conf.Result<ChRef.TcRef>> pending = new AtomicReference<>();
        int port = freePort();
        Coor coor = new Coor(1);
        coor.start();
        boolean stopped = false;
        try {
            ExitAbandonHandler.prepare(new Loc(NetOps.afInetCode(), "127.0.0.1", port), pending);
            Conf.Result<ChRef.TsRef> server = new Conf.TsConf()
                    .seq(0)
                    .local(new Loc(NetOps.afInetCode(), "127.0.0.1", port))
                    .inboundHandler(ExitAbandonHandler.class)
                    .configure(coor);
            Assertions.assertTrue(server.isSuccess(), failure(server));
            Assertions.assertTrue(ExitAbandonHandler.awaitEnqueued(5, TimeUnit.SECONDS));
            coor.stop();
            stopped = true;
            Assertions.assertNull(pending.getAcquire());
        } finally {
            if (!stopped) {
                coor.stop();
            }
        }
    }

    private static void startServer(Coor coor, int port) {
        Conf.Result<ChRef.TsRef> server = new Conf.TsConf()
                .seq(0)
                .local(new Loc(NetOps.afInetCode(), "127.0.0.1", port))
                .backlog(64)
                .inboundHandler(TestTcpServerInboundHandler.class)
                .configure(coor);
        Assertions.assertTrue(server.isSuccess(), failure(server));
    }

    private static Conf.Result<ChRef.TcRef> connectClient(Coor coor, int port,
                                                          List<Class<? extends NetHandler.TiHandler>> inbound,
                                                          List<Class<? extends NetHandler.ToHandler>> outbound) {
        Conf.Result<ChRef.TcRef> client = new Conf.TcConf()
                .seq(0)
                .remote(new Loc(NetOps.afInetCode(), "127.0.0.1", port))
                .connectTimeout(Duration.ofSeconds(5))
                .inboundHandlers(inbound)
                .outboundHandlers(outbound)
                .configure(coor);
        Assertions.assertTrue(client.isSuccess(), failure(client));
        return client;
    }

    private static <R extends ChRef> Conf.Result<R> awaitResult(AtomicReference<Conf.Result<R>> holder,
                                                                long timeout, TimeUnit unit) throws Exception {
        long deadline = System.nanoTime() + unit.toNanos(timeout);
        while (true) {
            Conf.Result<R> result = holder.getAcquire();
            if (result != null) {
                return result;
            }
            if (System.nanoTime() >= deadline) {
                return null;
            }
            Thread.sleep(10);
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
