package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.Loc;
import io.jingproject.net.NetException;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;
import io.jingproject.net.NetOps;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

@NetHandlerable
public final class UdpSendOutboundHandler extends NetHandler.UoHandler {
    public UdpSendOutboundHandler(Ch.UCh ch) {
        super(ch);
    }

    @Override
    public void onMsg(Object msg, Loc remote) {
        byte[] data = (byte[]) msg;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment segment = arena.allocate(data.length);
            segment.asByteBuffer().put(data);
            int sent;
            if (remote == null) {
                sent = NetOps.send(ch().socket(), segment.address(), data.length);
            } else {
                MemorySegment addr = arena.allocate(Loc.ADDR_LEN);
                remote.into(addr.address());
                sent = NetOps.sendto(ch().socket(), segment.address(), data.length, addr.address());
            }
            if (sent != data.length) {
                throw new NetException("test udp send did not complete");
            }
        }
    }
}
