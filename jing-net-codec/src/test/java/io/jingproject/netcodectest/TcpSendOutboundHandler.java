package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetException;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;
import io.jingproject.net.NetOps;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

@NetHandlerable
public final class TcpSendOutboundHandler extends NetHandler.ToHandler {
    public TcpSendOutboundHandler(Ch.TcCh ch) {
        super(ch);
    }

    @Override
    public void onMsg(Object msg) {
        byte[] data = (byte[]) msg;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment segment = arena.allocate(data.length);
            segment.asByteBuffer().put(data);
            int sent = NetOps.send(ch().socket(), segment.address(), data.length);
            if (sent != data.length) {
                throw new NetException("test tcp send did not complete");
            }
        }
    }
}
