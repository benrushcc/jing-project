package io.jingproject.net;

import io.jingproject.common.MpscQueue;
import io.jingproject.common.Utils;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

public abstract class Conf<T extends Conf<T>> {
    protected static final AtomicInteger COUNTER = new AtomicInteger(0);
    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(30);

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

    // validates and stores resources exactly as supplied; the array is not copied.
    public T resources(Object... resources) {
        checkResources(resources);
        this.resources = resources;
        return self();
    }

    static void checkResources(Object[] resources) {
        if (resources == null) {
            return;
        }
        for (int i = 0; i < resources.length; i++) {
            Objects.requireIdentity(resources[i]);
            for (int j = 0; j < i; j++) {
                if (resources[j] == resources[i]) {
                    throw new NetException("duplicate resource : " + resources[i].getClass().getCanonicalName());
                }
            }
        }
    }

    static void checkHandlers(List<? extends Class<?>> handlers) {
        if (handlers == null) {
            return;
        }
        for (int i = 0; i < handlers.size(); i++) {
            Class<?> handler = handlers.get(i);
            for (int j = 0; j < i; j++) {
                if (handlers.get(j) == handler) {
                    throw new NetException("duplicate handler : " + handler.getCanonicalName());
                }
            }
        }
    }

    protected final int selectSeq(Coor coor) {
        if (coor == null) {
            throw new NetException("coor can not be null");
        }
        int total = coor.size();
        if (seq == -1) {
            seq = Math.floorMod(COUNTER.getAndIncrement(), total);
        } else if (seq < 0 || seq >= total) {
            throw new NetException("seq out of range : " + seq);
        }
        return seq;
    }

    private static <R extends ChRef> Conf.Result<R> await(AtomicReference<Conf.Result<R>> holder) {
        Conf.Result<R> result;
        while ((result = holder.getAcquire()) == null) {
            LockSupport.park();
        }
        return result;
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

        public Conf.Result<ChRef.TsRef> configure(Coor coor) {
            int worker = selectSeq(coor);
            if (local == null) {
                throw new NetException("local can not be null");
            }
            AtomicReference<Conf.Result<ChRef.TsRef>> holder = new AtomicReference<>();
            MpscQueue<WTask> queue = coor.queue(worker);
            queue.produce(new WTask.TsConf(Thread.currentThread(), holder, local, options, resources, backlog,
                    inboundHandler, outboundHandler));
            return await(holder);
        }
    }

    public static final class TcConf extends Conf<TcConf> {
        private Loc remote = null;
        private Duration connectTimeout = DEFAULT_CONNECT_TIMEOUT;
        private List<Class<? extends NetHandler.TiHandler>> inboundHandlers = null;
        private List<Class<? extends NetHandler.ToHandler>> outboundHandlers = null;

        public TcConf remote(Loc remote) {
            this.remote = remote;
            return self();
        }

        public TcConf connectTimeout(Duration connectTimeout) {
            this.connectTimeout = connectTimeout;
            return self();
        }

        public TcConf inboundHandlers(List<Class<? extends NetHandler.TiHandler>> inboundHandlers) {
            checkHandlers(inboundHandlers);
            this.inboundHandlers = inboundHandlers;
            return self();
        }

        public TcConf outboundHandlers(List<Class<? extends NetHandler.ToHandler>> outboundHandlers) {
            checkHandlers(outboundHandlers);
            this.outboundHandlers = outboundHandlers;
            return self();
        }

        public Conf.Result<ChRef.TcRef> configure(Coor coor) {
            int worker = selectSeq(coor);
            if (remote == null) {
                throw new NetException("remote can not be null");
            }
            AtomicReference<Conf.Result<ChRef.TcRef>> holder = new AtomicReference<>();
            MpscQueue<WTask> queue = coor.queue(worker);
            queue.produce(new WTask.TcConf(Thread.currentThread(), holder, local, options, resources, remote,
                    connectTimeout, inboundHandlers, outboundHandlers));
            return await(holder);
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
            checkHandlers(inboundHandlers);
            this.inboundHandlers = inboundHandlers;
            return self();
        }

        public UConf outboundHandlers(List<Class<? extends NetHandler.UoHandler>> outboundHandlers) {
            checkHandlers(outboundHandlers);
            this.outboundHandlers = outboundHandlers;
            return self();
        }

        public Conf.Result<ChRef.URef> configure(Coor coor) {
            int worker = selectSeq(coor);
            AtomicReference<Conf.Result<ChRef.URef>> holder = new AtomicReference<>();
            MpscQueue<WTask> queue = coor.queue(worker);
            queue.produce(new WTask.UConf(Thread.currentThread(), holder, local, options, resources, remote,
                    inboundHandlers, outboundHandlers));
            return await(holder);
        }
    }

    public static final class Result<T extends ChRef> {
        private final T result;
        private final Failure[] failures;

        private Result(final T result, final Failure[] failures) {
            this.result = result;
            this.failures = failures;
        }

        public static <T extends ChRef> Result<T> success(T result) {
            return new Result<>(result, null);
        }

        public static <T extends ChRef> Result<T> failure(Failure[] failures) {
            return new Result<>(null, failures);
        }

        public T result() {
            return result;
        }

        public Failure[] failures() {
            return failures;
        }

        public boolean isSuccess() {
            return result != null;
        }

        public boolean isFailure() {
            return failures != null;
        }
    }
}
