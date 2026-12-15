package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;

import java.util.Arrays;

@NetHandlerable
public final class TcpTransformOutboundHandler extends NetHandler.ToHandler {
    public TcpTransformOutboundHandler(Ch.TcCh ch) {
        super(ch);
    }

    @Override
    public void onMsg(Object msg) {
        byte[] data = (byte[]) msg;
        byte[] transformed = Arrays.copyOf(data, data.length + 1);
        System.arraycopy(data, 0, transformed, 1, data.length);
        transformed[0] = 1;
        ch().broadcast(transformed);
    }
}
