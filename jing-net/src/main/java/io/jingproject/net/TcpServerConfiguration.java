package io.jingproject.net;

import io.jingproject.common.MpscQueue;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.List;
import java.util.Map;

public final class TcpServerConfiguration extends Configuration<TcpServerConfiguration> {
    private int backlog = 0;
    private Class<?> inboundHandler = null;
    private Class<?> outboundHandler = null;

    public TcpServerConfiguration backlog(int backlog) {
        if(this.backlog > 0) {
            throw new NetException("backlog already assigned in tcp configuration");
        }
        this.backlog = backlog;
        return this;
    }

    public TcpServerConfiguration inboundHandler(Class<?> handler) {
        if(this.inboundHandler != null) {
            throw new NetException("inbound handler already assigned in tcp server configuration");
        }
        this.inboundHandler = handler;
        return this;
    }

    public TcpServerConfiguration outboundHandler(Class<?> handler) {
        if(this.outboundHandler != null) {
            throw new NetException("outbound handler already assigned in tcp server configuration");
        }
        this.outboundHandler = handler;
        return this;
    }

    public TcpServerChRef configure(Coor coor) {
        if(coor == null) {
            throw new NetException("coor can not be null");
        }
        int total = coor.config().threadPairs();
        if(seq == -1) {
            seq = nextSeq() % total;
        } else if(seq < 0 || seq >= total) {
            throw new NetException("seq out of range : " + seq);
        }
        int slot = coor.newSlot(seq);
        MpscQueue<WorkerMsg> queue = coor.queue(seq);
        TcpServerChRef ref = new TcpServerChRef(slot, queue);
        queue.produce(new WorkerMsg.ConfigureMsg(ref, local, backlog, null, options, resources, List.of(inboundHandler), List.of(outboundHandler)));
        return ref;
    }
}
