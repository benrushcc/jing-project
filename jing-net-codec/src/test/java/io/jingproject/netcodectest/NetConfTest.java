package io.jingproject.netcodectest;

import io.jingproject.net.Conf;
import io.jingproject.net.NetException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

public final class NetConfTest {
    @Test
    public void duplicateHandlersFailAtAssignment() {
        Assertions.assertThrows(NetException.class, () -> new Conf.TcConf().inboundHandlers(
                List.of(TcpCaptureInboundHandler.class, TcpCaptureInboundHandler.class)));
        Assertions.assertThrows(NetException.class, () -> new Conf.TcConf().outboundHandlers(
                List.of(TcpSendOutboundHandler.class, TcpSendOutboundHandler.class)));
        Assertions.assertThrows(NetException.class, () -> new Conf.UConf().inboundHandlers(
                List.of(UdpCaptureInboundHandler.class, UdpCaptureInboundHandler.class)));
        Assertions.assertThrows(NetException.class, () -> new Conf.UConf().outboundHandlers(
                List.of(UdpSendOutboundHandler.class, UdpSendOutboundHandler.class)));
    }

    @Test
    public void duplicateResourcesFailAtAssignment() {
        Object resource = new Object();
        Assertions.assertThrows(NetException.class, () -> new Conf.TcConf().resources(resource, resource));
        Object first = new Object();
        Object second = new Object();
        Assertions.assertDoesNotThrow(() -> new Conf.TcConf().resources(first, second));
    }
}
