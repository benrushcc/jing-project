package io.jingproject.net;

import io.jingproject.common.MpscQueue;
import io.jingproject.common.Utils;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public abstract class Conf<T extends Conf<T>> {
    protected static final AtomicInteger COUNTER = new AtomicInteger(0);

    protected int seq = -1;
    protected Loc local = null;
    protected Map<String, NetOption> options = Map.of();
    protected Object[] resources = Utils.emptyObjectArray();

    @SuppressWarnings("unchecked")
    protected final T self() {
        return (T) this;
    }

    public T seq(int seq) {
        this.seq = seq;
        return self();
    }

    public T local(Loc local) {
        this.local = local;
        return self();
    }

    public T options(Map<String, NetOption> options) {
        this.options = options;
        return self();
    }

    public T resources(Object... resources) {
        this.resources = resources;
        return self();
    }

    public static final class TsConf extends Conf<TsConf> {
        private int backlog = 0;
        private Class<? extends NetHandler.TsiHandler> inboundHandler = null;
        private Class<? extends NetHandler.TsoHandler> outboundHandler = null;

        public TsConf backlog(int backlog) {
            this.backlog = backlog;
            return self();
        }

        public TsConf inboundHandler(Class<? extends NetHandler.TsiHandler> inboundHandler) {
            this.inboundHandler = inboundHandler;
            return self();
        }

        public TsConf outboundHandler(Class<? extends NetHandler.TsoHandler> outboundHandler) {
            this.outboundHandler = outboundHandler;
            return self();
        }

        public ChRef.TsRef configure(Coor coor) {
            if (coor == null) {
                throw new IllegalArgumentException("coor can not be null");
            }
            int total = coor.size();
            if (seq == -1) {
                seq = Math.floorMod(COUNTER.getAndIncrement(), total);
            } else if (seq < 0 || seq >= total) {
                throw new IllegalArgumentException("seq out of range : " + seq);
            }
            int slot = coor.newSlot(seq);
            MpscQueue<WTask> queue = coor.queue(seq);
            ChRef.TsRef ref = new ChRef.TsRef(slot, queue);
            queue.produce(new WTask.TsConf(ref, local, options, resources, backlog, inboundHandler, outboundHandler));
            return ref;
        }
    }

    public static final class TcConf extends Conf<TcConf> {
        private Loc remote = null;
        private List<Class<? extends NetHandler.TiHandler>> inboundHandlers = null;
        private List<Class<? extends NetHandler.ToHandler>> outboundHandlers = null;

        public TcConf remote(Loc remote) {
            this.remote = remote;
            return self();
        }

        public TcConf inboundHandlers(List<Class<? extends NetHandler.TiHandler>> inboundHandlers) {
            this.inboundHandlers = inboundHandlers;
            return self();
        }

        public TcConf outboundHandlers(List<Class<? extends NetHandler.ToHandler>> outboundHandlers) {
            this.outboundHandlers = outboundHandlers;
            return self();
        }

        public ChRef.TcRef configure(Coor coor) {
            if (coor == null) {
                throw new IllegalArgumentException("coor can not be null");
            }
            int total = coor.size();
            if (seq == -1) {
                seq = Math.floorMod(COUNTER.getAndIncrement(), total);
            } else if (seq < 0 || seq >= total) {
                throw new IllegalArgumentException("seq out of range : " + seq);
            }
            int slot = coor.newSlot(seq);
            MpscQueue<WTask> queue = coor.queue(seq);
            ChRef.TcRef ref = new ChRef.TcRef(slot, queue);
            queue.produce(new WTask.TcConf(ref, local, options, resources, remote, inboundHandlers, outboundHandlers));
            return ref;
        }
    }

    public static final class UConf extends Conf<UConf> {
        private Loc remote = null;
        private List<Class<? extends NetHandler.UiHandler>> inboundHandlers = null;
        private List<Class<? extends NetHandler.UoHandler>> outboundHandlers = null;

        public UConf remote(Loc remote) {
            this.remote = remote;
            return self();
        }

        public UConf inboundHandlers(List<Class<? extends NetHandler.UiHandler>> inboundHandlers) {
            this.inboundHandlers = inboundHandlers;
            return self();
        }

        public UConf outboundHandlers(List<Class<? extends NetHandler.UoHandler>> outboundHandlers) {
            this.outboundHandlers = outboundHandlers;
            return self();
        }

        public ChRef.URef configure(Coor coor) {
            if (coor == null) {
                throw new IllegalArgumentException("coor can not be null");
            }
            int total = coor.size();
            if (seq == -1) {
                seq = Math.floorMod(COUNTER.getAndIncrement(), total);
            } else if (seq < 0 || seq >= total) {
                throw new IllegalArgumentException("seq out of range : " + seq);
            }
            int slot = coor.newSlot(seq);
            MpscQueue<WTask> queue = coor.queue(seq);
            ChRef.URef ref = new ChRef.URef(slot, queue);
            queue.produce(new WTask.UConf(ref, local, options, resources, remote, inboundHandlers, outboundHandlers));
            return ref;
        }
    }
}
