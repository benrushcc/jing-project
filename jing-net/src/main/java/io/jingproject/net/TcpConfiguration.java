package io.jingproject.net;

import io.jingproject.common.MpscQueue;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.List;
import java.util.Map;

public final class TcpConfiguration extends Configuration<TcpConfiguration> {
    private Loc remote = null;
    private List<Class<?>> inboundHandlers = null;
    private List<Class<?>> outboundHandlers = null;

    public TcpConfiguration remote(Loc remote) {
        if(this.remote != null) {
            throw new NetException("remote already assigned in tcp configuration");
        }
        this.remote = remote;
        return self();
    }

    public TcpConfiguration inboundHandlers(List<Class<?>> inboundHandlers) {
        if(this.inboundHandlers != null) {
            throw new NetException("inbound handlers already assigned in tcp configuration");
        }
        this.inboundHandlers = inboundHandlers;
        return self();
    }

    public TcpConfiguration outboundHandlers(List<Class<?>> outboundHandlers) {
        if(this.outboundHandlers != null) {
            throw new NetException("outbound handlers already assigned in tcp configuration");
        }
        this.outboundHandlers = outboundHandlers;
        return self();
    }

    public TcpChRef configure(Coor coor) {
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
        TcpChRef ref = new TcpChRef(slot, queue);
        queue.produce(new WorkerMsg.ConfigureMsg(ref, local, 0, remote, options, resources, inboundHandlers, outboundHandlers));
        return ref;
    }
}
