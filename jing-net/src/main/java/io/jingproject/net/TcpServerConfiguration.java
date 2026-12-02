package io.jingproject.net;

import io.jingproject.common.BatchQueue;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.List;
import java.util.Map;

public final class TcpServerConfiguration {
    private static final VarHandle SEQ_VH;
    @SuppressWarnings("unused")
    private static volatile int SEQ;
    private int seq = -1;
    private Loc local = null;
    private Map<String, NetOption> options = null;
    private List<Object> resources = null;
    private Class<?> inboundHandler = null;
    private Class<?> outboundHandler = null;

    static {
        try {
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(TcpServerConfiguration.class, MethodHandles.lookup());
            SEQ_VH = lookup.findStaticVarHandle(TcpServerConfiguration.class, "SEQ", int.class);
        } catch (Throwable t) {
            throw new ExceptionInInitializerError(t);
        }
    }

    public TcpServerConfiguration() {

    }

    public TcpServerConfiguration seq(int seq) {
        if(this.seq >= 0) {
            throw new NetException("seq already assigned in tcp server configuration");
        }
        this.seq = seq;
        return this;
    }

    public TcpServerConfiguration local(Loc local) {
        if(this.local != null) {
            throw new NetException("local already assigned in tcp configuration");
        }
        this.local = local;
        return this;
    }

    public TcpServerConfiguration options(Map<String, NetOption> options) {
        if(this.options != null) {
            throw new NetException("options already assigned in tcp server configuration");
        }
        this.options = options;
        return this;
    }

    public TcpServerConfiguration resources(List<Object> resources) {
        if(this.resources != null) {
            throw new NetException("resources already assigned in tcp server configuration");
        }
        this.resources = resources;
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

    public TcpServerChannelRef configure(Coor coor) {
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
        TcpServerChannelRef ref = new TcpServerChannelRef(slot, queue);
        queue.produce(new WorkerMsg.ConfigureMsg(ref, local, null, options, resources, List.of(inboundHandler), List.of(outboundHandler)));
        return ref;
    }



}
