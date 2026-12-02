package io.jingproject.net;

import io.jingproject.common.BatchQueue;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.List;
import java.util.Map;

public final class TcpConfiguration {
    private static final VarHandle SEQ_VH;
    @SuppressWarnings("unused")
    private static volatile int SEQ;
    private int seq = -1;
    private Loc local = null;
    private Loc remote = null;
    private Map<String, NetOption> options = null;
    private List<Object> resources = null;
    private List<Class<?>> inboundHandlers = null;
    private List<Class<?>> outboundHandlers = null;

    static {
        try {
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(TcpConfiguration.class, MethodHandles.lookup());
            SEQ_VH = lookup.findStaticVarHandle(TcpConfiguration.class, "SEQ", int.class);
        } catch (Throwable t) {
            throw new ExceptionInInitializerError(t);
        }
    }

    public TcpConfiguration() {

    }

    public TcpConfiguration seq(int seq) {
        if(this.seq >= 0) {
            throw new NetException("seq already assigned in tcp configuration");
        }
        this.seq = seq;
        return this;
    }

    public TcpConfiguration local(Loc local) {
        if(this.local != null) {
            throw new NetException("local already assigned in tcp configuration");
        }
        this.local = local;
        return this;
    }

    public TcpConfiguration remote(Loc remote) {
        if(this.remote != null) {
            throw new NetException("remote already assigned in tcp configuration");
        }
        this.remote = remote;
        return this;
    }

    public TcpConfiguration options(Map<String, NetOption> options) {
        if(this.options != null) {
            throw new NetException("options already assigned in tcp configuration");
        }
        this.options = options;
        return this;
    }

    public TcpConfiguration resources(List<Object> resources) {
        if(this.resources != null) {
            throw new NetException("resources already assigned in tcp configuration");
        }
        this.resources = resources;
        return this;
    }

    public TcpConfiguration inboundHandlers(List<Class<?>> inboundHandlers) {
        if(this.inboundHandlers != null) {
            throw new NetException("inbound handlers already assigned in tcp configuration");
        }
        this.inboundHandlers = inboundHandlers;
        return this;
    }

    public TcpConfiguration outboundHandlers(List<Class<?>> outboundHandlers) {
        if(this.outboundHandlers != null) {
            throw new NetException("outbound handlers already assigned in tcp configuration");
        }
        this.outboundHandlers = outboundHandlers;
        return this;
    }

    public TcpChannelRef configure(Coor coor) {
        if(coor == null) {
            throw new NetException("coor can not be null");
        }
        int total = coor.config().threadPairs();
        if(seq == -1) {
            seq = ((int) SEQ_VH.getAndAdd(1)) % total;
        } else if(seq < 0 || seq >= total) {
            throw new NetException("seq out of range : " + seq);
        }
        int slot = coor.newSlot(seq);
        BatchQueue<WorkerMsg> queue = coor.queue(seq);
        TcpChannelRef ref = new TcpChannelRef(slot, queue);
        queue.produce(new WorkerMsg.ConfigureMsg(ref, local, remote, options, resources, inboundHandlers, outboundHandlers));
        return ref;
    }
}
