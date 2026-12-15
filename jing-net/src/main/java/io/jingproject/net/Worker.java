package io.jingproject.net;

import io.jingproject.bindings.alloc.Allocator;
import io.jingproject.bindings.alloc.ArenaBase;
import io.jingproject.common.ConfigurationFactory;
import io.jingproject.common.MpscQueue;
import io.jingproject.common.Os;
import io.jingproject.common.Utils;

import java.lang.invoke.VarHandle;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

public final class Worker implements Runnable {
    private static final int TASK_BATCH_SIZE = 1024;
    private static final String WAKER_TYPE = System.getProperty("jing.net.waker", "");
    private static final String POLLER_THREAD_NAME_PREFIX =
            ConfigurationFactory.conf("jing.net.poller.prefix", "jing-poller-");
    private static final long ARENA_SIZE = ConfigurationFactory.confAsLong("jing.net.worker.arenasize", 67108864L);
    private static final int ARENA_SHRINK_THRESHOLD =
            ConfigurationFactory.confAsInt("jing.net.worker.arenashrinkthreshold", 2);
    private static final int ARENA_INITIAL_PAGES =
            ConfigurationFactory.confAsInt("jing.net.worker.arenainitialpages", 16);
    private final MpscQueue<WTask> queue;
    private final int seq;

    public Worker(MpscQueue<WTask> queue, int seq) {
        this.queue = queue;
        this.seq = seq;
    }

    private static Waker newWaker() {
        return switch (Os.current()) {
            case WINDOWS -> new Waker.UdsWaker();
            case LINUX -> {
                if (WAKER_TYPE.equals("uds")) {
                    yield new Waker.UdsWaker();
                }
                if (WAKER_TYPE.equals("spair")) {
                    yield new Waker.SpairWaker();
                }
                yield new Waker.EfdWaker();
            }
            case MACOS -> {
                if (WAKER_TYPE.equals("uds")) {
                    yield new Waker.UdsWaker();
                }
                yield new Waker.SpairWaker();
            }
        };
    }

    @Override
    public void run() {
        try (Engine engine = new Engine(queue, seq)) {
            engine.loop();
        }
    }

    static final class Engine implements AutoCloseable {
        private static final int FAILURE_CAPACITY = 16;
        private static final int NO_SOCKET = -1;
        private final MpscQueue<WTask> queue;
        private final Waker waker;
        private final Pub pub;
        private final Poller poller;
        private final Thread pollerThread;
        private final ArenaBase arenaBase;
        private final WTask[] batch;
        private final PTask[] handoff;
        private final Failure[] failures;
        private Node[] nodes = new Node[64];
        private PTask[] pending;
        private int pendingCount;
        private int nextSlotId;
        private int[] freeSlots = new int[16];
        private int freeCount;
        private int failureCount;
        private int socket = NO_SOCKET;
        private int connectResult;
        private boolean pollerReady = true;
        private boolean exiting;
        private boolean exitForced;
        private boolean closed;

        Engine(MpscQueue<WTask> queue, int seq) {
            this.queue = queue;
            this.failures = new Failure[FAILURE_CAPACITY];
            this.waker = newWaker();
            this.pub = waker.pub();
            this.arenaBase = ArenaBase.newInstance(ARENA_SIZE, ARENA_SHRINK_THRESHOLD, ARENA_INITIAL_PAGES);
            this.batch = new WTask[TASK_BATCH_SIZE];
            this.pending = new PTask[TASK_BATCH_SIZE];
            this.handoff = new PTask[TASK_BATCH_SIZE];
            this.poller = new Poller(queue, waker.sub(), handoff);
            this.pollerThread = Thread.ofPlatform()
                    .name(POLLER_THREAD_NAME_PREFIX, seq)
                    .start(poller);
        }

        void loop() {
            while (true) {
                int n = queue.consume(batch, batch.length);
                for (int i = 0; i < n; i++) {
                    handle(batch[i]);
                }
                if (exiting && !hasNodes() && pollerReady && pendingCount == 0) {
                    queuePtask(new PTask.Stop());
                    flushPoller();
                    try {
                        pollerThread.join();
                    } catch (InterruptedException e) {
                        throw new NetException("thread interrupted while shutting down");
                    }
                    return;
                }
                flushPoller();
            }
        }

        private void handle(WTask task) {
            switch (task) {
                case WTask.IoReady _ -> pollerReady = true;
                case WTask.IoInitialized initialized -> node(initialized.ch()).initialize();
                case WTask.IoAccept accept -> node(accept.ch()).accept();
                case WTask.IoRecv recv -> node(recv.ch()).recv(recv.data());
                case WTask.IoUdp udp -> node(udp.ch()).recv(udp.data(), udp.remote());
                case WTask.IoInterest interest -> node(interest.ch()).interest(interest.interest());
                case WTask.IoClosed closed -> finishNode(node(closed.ch()));
                case WTask.IoErr error -> node(error.ch()).error(error.error(), error.op());
                case WTask.WorkerTimeout _ -> handleWorkerTimeout();
                case WTask.TsConf conf -> handleTsConf(conf);
                case WTask.TcConf conf -> handleTcConf(conf);
                case WTask.UConf conf -> handleUConf(conf);
                case WTask.HandlerTimeout timeout -> node(timeout.handler().ch())
                        .handlerTimeout(timeout.handler(), timeout.data());
                case WTask.Update update -> {
                    Node node = refNode(update.ref());
                    if (node != null) {
                        node.update(update.type(), update.oldData(), update.newData());
                    }
                }
                case WTask.Timeout timeout -> {
                    Node node = refNode(timeout.ref());
                    if (node != null) {
                        node.timeout(timeout.type(), timeout.data(), timeout.timeout());
                    }
                }
                case WTask.Write write -> {
                    TcNode node = node(write.ref());
                    if (node != null) {
                        node.write(write.data());
                    }
                }
                case WTask.UdpWrite write -> {
                    UNode node = node(write.ref());
                    if (node != null) {
                        node.write(write.data(), write.remote());
                    }
                }
                case WTask.Shutdown shutdown -> {
                    TcNode node = node(shutdown.ref());
                    if (node != null) {
                        node.shutdown(shutdown.timeout());
                    }
                }
                case WTask.Close close -> {
                    Node node = refNode(close.ref());
                    if (node != null) {
                        node.closeFromRef();
                    }
                }
                case WTask.Exit exit -> handleExit(exit);
            }
        }

        private void flushPoller() {
            if (!pollerReady || pendingCount == 0) {
                return;
            }
            int count = Math.min(pendingCount, handoff.length);
            System.arraycopy(pending, 0, handoff, 0, count);
            int remain = pendingCount - count;
            System.arraycopy(pending, count, pending, 0, remain);
            pendingCount = remain;
            pollerReady = false;
            VarHandle.releaseFence();
            pub.write(count);
        }

        private void queuePtask(PTask task) {
            if (pendingCount == pending.length) {
                PTask[] newPending = new PTask[Math.addExact(pending.length, pending.length)];
                System.arraycopy(pending, 0, newPending, 0, pending.length);
                pending = newPending;
            }
            pending[pendingCount] = task;
            pendingCount = Math.incrementExact(pendingCount);
        }

        private boolean hasNodes() {
            for (Node node : nodes) {
                if (node != null) {
                    return true;
                }
            }
            return false;
        }

        private void resetSetup() {
            failureCount = 0;
            socket = NO_SOCKET;
            connectResult = 0;
        }

        private boolean recordFailure(Failure.Op op, int err, String message) {
            if (failureCount == failures.length) {
                throw new NetException("failure buffer exhausted");
            }
            failures[failureCount] = message == null ? new Failure(err, op) : new Failure(err, op, message);
            failureCount = Math.incrementExact(failureCount);
            return false;
        }

        private boolean openSocket(int domain, int type, int protocol) {
            int fd = NetOps.socket(domain, type, protocol);
            if (fd < 0) {
                return recordFailure(Failure.Op.SOCKET, -fd, null);
            }
            socket = fd;
            return true;
        }

        private boolean configureSocket(Map<String, NetOption> options, boolean tcp, int domain) {
            int r = NetOps.setNonBlocking(socket);
            if (r < 0) {
                return recordFailure(Failure.Op.NON_BLOCK, -r, null);
            }
            Map<String, NetOption> opts = options(options);
            NetOption option = opts.get(NetOption.REUSE_ADDR);
            if (option instanceof NetOption.BoolOption(boolean value)
                    && !setOption(NetOps.solSocketCode(), NetOps.soReuseAddrCode(), value ? 1 : 0,
                    "failed to set reuse_addr option")) {
                return false;
            }
            if (tcp) {
                option = opts.get(NetOption.TCP_NODELAY);
                if (option instanceof NetOption.BoolOption(boolean value)
                        && !setOption(NetOps.ipprotoTcpCode(), NetOps.tcpNoDelayCode(), value ? 1 : 0,
                        "failed to set tcp_nodelay option")) {
                    return false;
                }
            }
            if (domain == NetOps.afInet6Code()) {
                option = opts.get(NetOption.IPV6_ONLY);
                if (option instanceof NetOption.BoolOption(boolean value)
                        && !setOption(NetOps.ipprotoIpv6Code(), NetOps.ipv6OnlyCode(), value ? 1 : 0,
                        "failed to set ipv6_v6only option")) {
                    return false;
                }
            }
            option = opts.get(NetOption.SO_RCVBUF);
            if (option instanceof NetOption.IntOption(int value)
                    && !setOption(NetOps.solSocketCode(), NetOps.soRcvbufCode(), value,
                    "failed to set so_rcvbuf option")) {
                return false;
            }
            option = opts.get(NetOption.SO_SNDBUF);
            return !(option instanceof NetOption.IntOption(int value))
                    || setOption(NetOps.solSocketCode(), NetOps.soSndbufCode(), value,
                    "failed to set so_sndbuf option");
        }

        private boolean setOption(int level, int option, int value, String message) {
            int r = NetOps.setSockopt(socket, level, option, value);
            if (r < 0) {
                return recordFailure(Failure.Op.SET_SOCKET_OPT, -r, message);
            }
            return true;
        }

        private boolean bind(Loc local) {
            try (Allocator allocator = Allocator.newArenaAllocator(arenaBase)) {
                long addr = allocator.alloc(Loc.ADDR_LEN);
                local.into(addr);
                int r = NetOps.bind(socket, addr);
                if (r < 0) {
                    return recordFailure(Failure.Op.BIND, -r, "failed to bind ip : " + local);
                }
                return true;
            }
        }

        private boolean listen(int backlog) {
            int r = NetOps.listen(socket, backlog);
            if (r < 0) {
                return recordFailure(Failure.Op.LISTEN, -r, null);
            }
            return true;
        }

        private boolean connect(Loc remote, boolean allowPending) {
            try (Allocator allocator = Allocator.newArenaAllocator(arenaBase)) {
                long addr = allocator.alloc(Loc.ADDR_LEN);
                remote.into(addr);
                int r = NetOps.connect(socket, addr);
                connectResult = r;
                if (r < 0 && !(allowPending && -r == NetOps.connectBlockCode())) {
                    return recordFailure(Failure.Op.CONNECT, -r, null);
                }
                return true;
            }
        }

        private Failure[] finishSetup() {
            if (failureCount == 0) {
                return null;
            }
            if (socket != NO_SOCKET) {
                int fd = socket;
                socket = NO_SOCKET;
                int r = NetOps.closeSocket(fd);
                if (r < 0) {
                    recordFailure(Failure.Op.CLOSE_SOCKET, -r, null);
                }
            }
            Failure[] result = Arrays.copyOfRange(failures, 0, failureCount);
            failureCount = 0;
            return result;
        }

        private int takeSocket() {
            int fd = socket;
            socket = NO_SOCKET;
            return fd;
        }

        private Failure[] failWithSocket(Failure.Op op, int err, int fd) {
            resetSetup();
            socket = fd;
            recordFailure(op, err, null);
            return finishSetup();
        }

        private void handleTsConf(WTask.TsConf conf) {
            if (exiting) {
                completeExitFailure(conf.thread(), conf.result());
                return;
            }
            Loc local = conf.local();
            resetSetup();
            if (!(openSocket(local.domain(), NetOps.sockStreamCode(), NetOps.ipprotoTcpCode())
                    && configureSocket(conf.options(), true, local.domain())
                    && bind(local)
                    && listen(conf.backlog()))) {
                completeFailure(conf.thread(), conf.result(), finishSetup());
                return;
            }
            int fd = takeSocket();
            int slot = allocateSlot();
            ChRef.TsRef ref = new ChRef.TsRef(slot, queue);
            Ch.TsCh ch = new Ch.TsCh(this, fd, slot, ref, options(conf.options()), resources(conf.resources()));
            if (conf.inboundHandler() != null) {
                NetHandlerFacade facade = facade(conf.inboundHandler());
                ch.inboundHandler((NetHandler.TsiHandler) facade.newHandler(ch), facade.mask());
            }
            if (conf.outboundHandler() != null) {
                NetHandlerFacade facade = facade(conf.outboundHandler());
                ch.outboundHandler((NetHandler.TsoHandler) facade.newHandler(ch), facade.mask());
            }
            installNode(slot, new TsNode(this, slot, ch, conf.thread(), conf.result()));
            queuePtask(new PTask.TsConf(fd, slot, ch));
        }

        private void handleTcConf(WTask.TcConf conf) {
            if (exiting) {
                completeExitFailure(conf.thread(), conf.result());
                return;
            }
            Loc local = conf.local();
            Loc remote = conf.remote();
            Loc domainLoc = local != null ? local : remote;
            resetSetup();
            if (!(openSocket(domainLoc.domain(), NetOps.sockStreamCode(), NetOps.ipprotoTcpCode())
                    && configureSocket(conf.options(), true, domainLoc.domain())
                    && (local == null || bind(local))
                    && connect(remote, true))) {
                completeFailure(conf.thread(), conf.result(), finishSetup());
                return;
            }
            int fd = takeSocket();
            boolean connecting = connectResult != 0;
            int slot = allocateSlot();
            ChRef.TcRef ref = new ChRef.TcRef(slot, queue);
            int inboundCount = conf.inboundHandlers() == null ? 0 : conf.inboundHandlers().size();
            int outboundCount = conf.outboundHandlers() == null ? 0 : conf.outboundHandlers().size();
            Ch.TcCh ch = new Ch.TcCh(this, fd, slot, ref, null, options(conf.options()), resources(conf.resources()),
                    inboundCount, outboundCount);
            fillHandlers(ch, conf.inboundHandlers(), ch.inboundHandlers(), ch.inboundMasks());
            fillHandlers(ch, conf.outboundHandlers(), ch.outboundHandlers(), ch.outboundMasks());
            installNode(slot, new TcNode(this, slot, ch, conf.thread(), conf.result()));
            queuePtask(new PTask.TcConf(fd, slot, ch, connecting, conf.connectTimeout()));
        }

        private void handleUConf(WTask.UConf conf) {
            if (exiting) {
                completeExitFailure(conf.thread(), conf.result());
                return;
            }
            Loc local = conf.local();
            Loc remote = conf.remote();
            Loc domainLoc = local != null ? local : remote;
            int domain = domainLoc == null ? NetOps.afInetCode() : domainLoc.domain();
            resetSetup();
            if (!(openSocket(domain, NetOps.sockDgramCode(), NetOps.ipprotoUdpCode())
                    && configureSocket(conf.options(), false, domain)
                    && (local == null || bind(local))
                    && (remote == null || connect(remote, false)))) {
                completeFailure(conf.thread(), conf.result(), finishSetup());
                return;
            }
            int fd = takeSocket();
            int slot = allocateSlot();
            ChRef.URef ref = new ChRef.URef(slot, queue);
            int inboundCount = conf.inboundHandlers() == null ? 0 : conf.inboundHandlers().size();
            int outboundCount = conf.outboundHandlers() == null ? 0 : conf.outboundHandlers().size();
            Ch.UCh ch = new Ch.UCh(this, fd, slot, ref, options(conf.options()), resources(conf.resources()),
                    inboundCount, outboundCount);
            fillHandlers(ch, conf.inboundHandlers(), ch.inboundHandlers(), ch.inboundMasks());
            fillHandlers(ch, conf.outboundHandlers(), ch.outboundHandlers(), ch.outboundMasks());
            installNode(slot, new UNode(this, slot, ch, conf.thread(), conf.result()));
            queuePtask(new PTask.UConf(fd, slot, ch));
        }

        private NetHandlerFacade facade(Class<?> handlerClass) {
            NetHandlerFacade facade = NetHandlers.facade(handlerClass);
            if (facade == null) {
                throw new NetException("net handler facade not found : " + handlerClass.getCanonicalName());
            }
            return facade;
        }

        private void fillHandlers(Ch ch, List<? extends Class<?>> classes, NetHandler<?>[] handlers, int[] masks) {
            if (classes == null) {
                return;
            }
            for (int i = 0; i < classes.size(); i++) {
                NetHandlerFacade facade = facade(classes.get(i));
                handlers[i] = facade.newHandler(ch);
                masks[i] = facade.mask();
            }
        }

        private void installNode(int slot, Node node) {
            if (slot >= nodes.length) {
                int length = Math.max(nodes.length * 2, Math.addExact(slot, 1));
                Node[] newNodes = new Node[length];
                System.arraycopy(nodes, 0, newNodes, 0, nodes.length);
                nodes = newNodes;
            }
            nodes[slot] = node;
        }

        private Node node(Ch ch) {
            return nodes[ch.slot()];
        }

        private Node refNode(ChRef ref) {
            int slot = ref.slot();
            if (slot < 0 || slot >= nodes.length) {
                return null;
            }
            Node node = nodes[slot];
            return node != null && node.ref() == ref ? node : null;
        }

        private TsNode node(Ch.TsCh ch) {
            return (TsNode) nodes[ch.slot()];
        }

        private TcNode node(Ch.TcCh ch) {
            return (TcNode) nodes[ch.slot()];
        }

        private UNode node(Ch.UCh ch) {
            return (UNode) nodes[ch.slot()];
        }

        private TcNode node(ChRef.TcRef ref) {
            return (TcNode) refNode(ref);
        }

        private UNode node(ChRef.URef ref) {
            return (UNode) refNode(ref);
        }

        private int allocateSlot() {
            if (freeCount > 0) {
                return freeSlots[--freeCount];
            }
            if (nextSlotId == Integer.MAX_VALUE) {
                throw new NetException("slot generator space exhausted");
            }
            int slot = nextSlotId;
            nextSlotId = Math.incrementExact(nextSlotId);
            return slot;
        }

        private void freeSlot(int slot) {
            if (freeCount == freeSlots.length) {
                int[] newFreeSlots = new int[Math.addExact(freeSlots.length, freeSlots.length)];
                System.arraycopy(freeSlots, 0, newFreeSlots, 0, freeSlots.length);
                freeSlots = newFreeSlots;
            }
            freeSlots[freeCount] = slot;
            freeCount = Math.incrementExact(freeCount);
        }

        private void handleExit(WTask.Exit exit) {
            if (exiting) {
                return;
            }
            exiting = true;
            if (hasNodes()) {
                queuePtask(new PTask.WorkerTimeout(exit.timeout()));
            }
            for (Node node : nodes) {
                if (node != null) {
                    node.enterExit();
                }
            }
            progressExit();
        }

        private void handleWorkerTimeout() {
            if (!exiting || exitForced) {
                return;
            }
            exitForced = true;
            for (Node node : nodes) {
                if (node != null) {
                    beginClose(node);
                }
            }
        }

        private void progressExit() {
            if (!exiting || exitForced) {
                return;
            }
            boolean nonServer = false;
            boolean pendingServer = false;
            for (Node node : nodes) {
                if (node == null) {
                    continue;
                }
                if (node.isServer()) {
                    if (!node.initialized) {
                        pendingServer = true;
                    }
                } else {
                    nonServer = true;
                }
            }
            if (nonServer || pendingServer) {
                return;
            }
            for (Node node : nodes) {
                if (node != null && node.isServer() && !node.closing) {
                    beginClose(node);
                }
            }
        }

        private void finishNode(Node node) {
            nodes[node.slot] = null;
            node.closing = true;
            node.removeHandlers();
            if (!node.socketClosed) {
                NetOps.closeSocket(node.ch().socket());
            }
            freeSlot(node.slot);
            if (exiting) {
                progressExit();
            }
        }

        private void beginClose(Node node) {
            if (node.closing) {
                return;
            }
            node.closing = true;
            queuePtask(new PTask.Close(node.slot, node.ch()));
        }

        private <R extends ChRef> void completeExitFailure(Thread thread, AtomicReference<Conf.Result<R>> result) {
            Failure[] failures = new Failure[]{new Failure(0, Failure.Op.EXIT)};
            result.setRelease(Conf.Result.failure(failures));
            LockSupport.unpark(thread);
        }

        private <R extends ChRef> void completeFailure(Thread thread, AtomicReference<Conf.Result<R>> result,
                                                       Failure[] failures) {
            result.setRelease(Conf.Result.failure(failures));
            LockSupport.unpark(thread);
        }

        void timeout(NetHandler<?> handler, Object data, Duration timeout) {
            Node node = node(handler.ch());
            if (node != null) {
                node.scheduleHandlerTimeout(handler, data, timeout);
            }
        }

        private static Map<String, NetOption> options(Map<String, NetOption> options) {
            return options == null ? Map.of() : options;
        }

        private static Object[] resources(Object[] resources) {
            return resources == null ? Utils.emptyObjectArray() : resources;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            waker.close();
            arenaBase.close();
        }
    }

    private sealed abstract static class Node permits TsNode, TcNode, UNode {
        final Engine engine;
        final int slot;
        Thread configureThread;
        int initInbound;
        int initOutbound;
        int interestRequested;
        int interestApplied;
        boolean initialized;
        boolean closing;
        boolean socketClosed;

        Node(Engine engine, int slot, Thread configureThread) {
            this.engine = engine;
            this.slot = slot;
            this.configureThread = configureThread;
        }

        abstract Ch ch();

        abstract ChRef ref();

        abstract void completeSuccess();

        abstract boolean initializeHandlers();

        abstract void removeHandlers();

        abstract void dispatchClosure();

        abstract int resolveInterest(int currentInterest);

        abstract void dispatchInterest(int previousInterest, int interest);

        abstract NetHandler<?> findHandler(Class<?> type);

        abstract int handlerMask(NetHandler<?> handler);

        abstract boolean isServer();

        abstract void enterExit();

        abstract void error(int error, Failure.Op op);

        final void initialize() {
            if (closing) {
                return;
            }
            initialized = true;
            interestApplied = Mux.READABLE;
            interestRequested = Mux.READABLE;
            completeSuccess();
            if (!initializeHandlers()) {
                return;
            }
            applyInterestHints();
            if (engine.exiting) {
                enterExit();
                engine.progressExit();
            }
        }

        final void interest(int interest) {
            if (closing) {
                return;
            }
            int previous = interestApplied;
            interestApplied = interest;
            dispatchInterest(previous, interest);
        }

        final void applyInterestHints() {
            int desired = resolveInterest(interestRequested);
            if (desired != interestRequested) {
                interestRequested = desired;
                engine.queuePtask(new PTask.Interest(slot, ch(), desired));
            }
        }

        final void finishPropagation() {
            if (ch().takeClose()) {
                engine.beginClose(this);
                return;
            }
            applyInterestHints();
        }

        final void closeFromRef() {
            if (closing) {
                return;
            }
            closing = true;
            dispatchClosure();
            engine.queuePtask(new PTask.Close(slot, ch()));
        }

        final void handlerTimeout(NetHandler<?> handler, Object data) {
            if (closing) {
                return;
            }
            if ((handlerMask(handler) & NetHandler.ON_TIMEOUT_MASK) == 0) {
                return;
            }
            handler.onTimeout(data);
            finishPropagation();
        }

        final void update(Class<?> type, Object oldData, Object newData) {
            if (closing) {
                return;
            }
            NetHandler<?> target = findHandler(type);
            if (target == null || (handlerMask(target) & NetHandler.ON_UPDATE_MASK) == 0) {
                return;
            }
            target.onUpdate(oldData, newData);
            finishPropagation();
        }

        final void timeout(Class<?> type, Object data, Duration timeout) {
            if (closing) {
                return;
            }
            NetHandler<?> target = findHandler(type);
            if (target == null) {
                return;
            }
            scheduleHandlerTimeout(target, data, timeout);
        }

        final void scheduleHandlerTimeout(NetHandler<?> handler, Object data, Duration timeout) {
            if (closing) {
                return;
            }
            if ((handlerMask(handler) & NetHandler.ON_TIMEOUT_MASK) == 0) {
                return;
            }
            engine.queuePtask(new PTask.HandlerTimeout(handler, data, timeout));
        }

        final Thread takeConfigureThread() {
            Thread thread = configureThread;
            configureThread = null;
            return thread;
        }
    }

    private static final class TsNode extends Node {
        private final Ch.TsCh ch;
        private final AtomicReference<Conf.Result<ChRef.TsRef>> configureResult;

        TsNode(Engine engine, int slot, Ch.TsCh ch, Thread configureThread,
               AtomicReference<Conf.Result<ChRef.TsRef>> configureResult) {
            super(engine, slot, configureThread);
            this.ch = ch;
            this.configureResult = configureResult;
        }

        @Override
        Ch.TsCh ch() {
            return ch;
        }

        @Override
        ChRef.TsRef ref() {
            return ch.ref();
        }

        @Override
        boolean isServer() {
            return true;
        }

        @Override
        void completeSuccess() {
            Thread thread = takeConfigureThread();
            configureResult.setRelease(Conf.Result.success(ch.ref()));
            LockSupport.unpark(thread);
        }

        @Override
        boolean initializeHandlers() {
            NetHandler.TsiHandler inbound = ch.inboundHandler();
            if (inbound != null) {
                if ((ch.inboundMask() & NetHandler.ON_INIT_MASK) != 0) {
                    inbound.onInit();
                }
                initInbound = 1;
                if (ch.takeClose()) {
                    engine.beginClose(this);
                    return false;
                }
            }
            NetHandler.TsoHandler outbound = ch.outboundHandler();
            if (outbound != null) {
                if ((ch.outboundMask() & NetHandler.ON_INIT_MASK) != 0) {
                    outbound.onInit();
                }
                initOutbound = 1;
                if (ch.takeClose()) {
                    engine.beginClose(this);
                    return false;
                }
            }
            return true;
        }

        @Override
        void removeHandlers() {
            if (initInbound > 0 && (ch.inboundMask() & NetHandler.ON_REMOVE_MASK) != 0) {
                ch.inboundHandler().onRemove();
            }
            if (initOutbound > 0 && (ch.outboundMask() & NetHandler.ON_REMOVE_MASK) != 0) {
                ch.outboundHandler().onRemove();
            }
        }

        @Override
        void dispatchClosure() {
            if (initOutbound > 0 && (ch.outboundMask() & NetHandler.ON_CLOSURE_MASK) != 0) {
                ch.outboundHandler().onClosure();
            }
        }

        @Override
        int resolveInterest(int currentInterest) {
            return currentInterest;
        }

        @Override
        void dispatchInterest(int previousInterest, int interest) {
        }

        @Override
        NetHandler<?> findHandler(Class<?> type) {
            NetHandler.TsiHandler inbound = ch.inboundHandler();
            if (inbound != null && inbound.getClass() == type) {
                return inbound;
            }
            NetHandler.TsoHandler outbound = ch.outboundHandler();
            if (outbound != null && outbound.getClass() == type) {
                return outbound;
            }
            return null;
        }

        @Override
        int handlerMask(NetHandler<?> handler) {
            if (ch.inboundHandler() == handler) {
                return ch.inboundMask();
            }
            if (ch.outboundHandler() == handler) {
                return ch.outboundMask();
            }
            return 0;
        }

        @Override
        void enterExit() {
            if (closing || !initialized) {
                return;
            }
            if ((interestRequested & Mux.READABLE) == 0) {
                return;
            }
            interestRequested &= ~Mux.READABLE;
            engine.queuePtask(new PTask.Interest(slot, ch, interestRequested));
        }

        @Override
        void error(int error, Failure.Op op) {
            engine.finishNode(this);
        }

        void accept() {
            if (engine.exiting || closing) {
                return;
            }
            NetHandler.TsiHandler tsi = ch.inboundHandler();
            int tsiMask = tsi == null ? 0 : ch.inboundMask();
            try (Allocator allocator = Allocator.newArenaAllocator(engine.arenaBase)) {
                long addr = allocator.alloc(Loc.ADDR_LEN);
                while (true) {
                    int accepted = NetOps.accept(ch.socket(), addr);
                    if (accepted < 0) {
                        break;
                    }
                    acceptChild(tsi, tsiMask, accepted, Loc.from(addr).domain());
                }
            }
            finishPropagation();
        }

        private void acceptChild(NetHandler.TsiHandler tsi, int tsiMask, int accepted, int domain) {
            Map<String, NetOption> childOptions = new HashMap<>(ch.options());
            Object[] childResources = Utils.emptyObjectArray();
            if (tsi != null) {
                if ((tsiMask & NetHandler.ON_CHILD_OPTIONS_MASK) != 0) {
                    childOptions.putAll(tsi.onChildOptions());
                }
                if ((tsiMask & NetHandler.ON_CHILD_RESOURCES_MASK) != 0) {
                    childResources = tsi.onChildResources();
                    Conf.checkResources(childResources);
                }
            }
            List<Class<? extends NetHandler.TiHandler>> inboundClasses =
                    tsi == null ? List.of() : tsi.onChildInboundHandlers();
            List<Class<? extends NetHandler.ToHandler>> outboundClasses =
                    tsi == null ? List.of() : tsi.onChildOutboundHandlers();
            Conf.checkHandlers(inboundClasses);
            Conf.checkHandlers(outboundClasses);
            engine.resetSetup();
            engine.socket = accepted;
            if (!engine.configureSocket(childOptions, true, domain)) {
                engine.finishSetup();
                return;
            }
            int fd = engine.takeSocket();
            int slot = engine.allocateSlot();
            ChRef.TcRef ref = new ChRef.TcRef(slot, engine.queue);
            int inboundCount = inboundClasses == null ? 0 : inboundClasses.size();
            int outboundCount = outboundClasses == null ? 0 : outboundClasses.size();
            Ch.TcCh child = new Ch.TcCh(engine, fd, slot, ref, ch, childOptions, childResources,
                    inboundCount, outboundCount);
            engine.fillHandlers(child, inboundClasses, child.inboundHandlers(), child.inboundMasks());
            engine.fillHandlers(child, outboundClasses, child.outboundHandlers(), child.outboundMasks());
            engine.installNode(slot, new TcNode(engine, slot, child, null, null));
            engine.queuePtask(new PTask.Child(fd, slot, child));
        }
    }

    private static final class TcNode extends Node {
        private final Ch.TcCh ch;
        private final AtomicReference<Conf.Result<ChRef.TcRef>> configureResult;

        TcNode(Engine engine, int slot, Ch.TcCh ch, Thread configureThread,
               AtomicReference<Conf.Result<ChRef.TcRef>> configureResult) {
            super(engine, slot, configureThread);
            this.ch = ch;
            this.configureResult = configureResult;
        }

        @Override
        Ch.TcCh ch() {
            return ch;
        }

        @Override
        ChRef.TcRef ref() {
            return ch.ref();
        }

        @Override
        boolean isServer() {
            return false;
        }

        @Override
        void completeSuccess() {
            if (configureResult == null) {
                return;
            }
            Thread thread = takeConfigureThread();
            configureResult.setRelease(Conf.Result.success(ch.ref()));
            LockSupport.unpark(thread);
        }

        @Override
        void error(int error, Failure.Op op) {
            Failure[] failures = null;
            if (!closing && !initialized && configureThread != null) {
                failures = engine.failWithSocket(op, error, ch.socket());
                socketClosed = true;
            }
            engine.finishNode(this);
            if (failures != null) {
                Thread thread = takeConfigureThread();
                configureResult.setRelease(Conf.Result.failure(failures));
                LockSupport.unpark(thread);
            }
        }

        @Override
        boolean initializeHandlers() {
            NetHandler.TiHandler[] inbound = ch.inboundHandlers();
            int[] inboundMasks = ch.inboundMasks();
            for (int i = 0; i < inbound.length; i++) {
                if ((inboundMasks[i] & NetHandler.ON_INIT_MASK) != 0) {
                    inbound[i].onInit();
                }
                initInbound = i + 1;
                if (ch.takeClose()) {
                    engine.beginClose(this);
                    return false;
                }
            }
            NetHandler.ToHandler[] outbound = ch.outboundHandlers();
            int[] outboundMasks = ch.outboundMasks();
            for (int i = 0; i < outbound.length; i++) {
                if ((outboundMasks[i] & NetHandler.ON_INIT_MASK) != 0) {
                    outbound[i].onInit();
                }
                initOutbound = i + 1;
                if (ch.takeClose()) {
                    engine.beginClose(this);
                    return false;
                }
            }
            return true;
        }

        @Override
        void removeHandlers() {
            NetHandler.TiHandler[] inbound = ch.inboundHandlers();
            int[] inboundMasks = ch.inboundMasks();
            for (int i = initInbound - 1; i >= 0; i--) {
                if ((inboundMasks[i] & NetHandler.ON_REMOVE_MASK) != 0) {
                    inbound[i].onRemove();
                }
            }
            NetHandler.ToHandler[] outbound = ch.outboundHandlers();
            int[] outboundMasks = ch.outboundMasks();
            for (int i = initOutbound - 1; i >= 0; i--) {
                if ((outboundMasks[i] & NetHandler.ON_REMOVE_MASK) != 0) {
                    outbound[i].onRemove();
                }
            }
        }

        @Override
        void dispatchClosure() {
            NetHandler.ToHandler[] outbound = ch.outboundHandlers();
            int[] outboundMasks = ch.outboundMasks();
            for (int i = 0; i < initOutbound; i++) {
                if ((outboundMasks[i] & NetHandler.ON_CLOSURE_MASK) != 0) {
                    outbound[i].onClosure();
                }
            }
        }

        @Override
        int resolveInterest(int currentInterest) {
            return ch.resolveInterest(currentInterest);
        }

        @Override
        void dispatchInterest(int previousInterest, int interest) {
            if (((previousInterest ^ interest) & Mux.WRITABLE) != 0) {
                dispatchWritability((interest & Mux.WRITABLE) != 0);
                if (closing) {
                    return;
                }
            }
            if (((previousInterest ^ interest) & Mux.READABLE) != 0) {
                dispatchReadability((interest & Mux.READABLE) != 0);
            }
        }

        private void dispatchWritability(boolean writable) {
            NetHandler.TiHandler[] handlers = ch.inboundHandlers();
            int[] masks = ch.inboundMasks();
            for (int i = 0; i < handlers.length; i++) {
                if ((masks[i] & NetHandler.ON_WRITABILITY_CHANGED_MASK) == 0) {
                    continue;
                }
                ch.clearPropagation();
                handlers[i].onWritabilityChanged(writable);
                if (!ch.broadcastRequested()) {
                    break;
                }
            }
            finishPropagation();
        }

        private void dispatchReadability(boolean readable) {
            NetHandler.TiHandler[] handlers = ch.inboundHandlers();
            int[] masks = ch.inboundMasks();
            for (int i = 0; i < handlers.length; i++) {
                if ((masks[i] & NetHandler.ON_READABILITY_CHANGED_MASK) == 0) {
                    continue;
                }
                ch.clearPropagation();
                handlers[i].onReadabilityChanged(readable);
                if (!ch.broadcastRequested()) {
                    break;
                }
            }
            finishPropagation();
        }

        @Override
        NetHandler<?> findHandler(Class<?> type) {
            NetHandler.TiHandler[] inbound = ch.inboundHandlers();
            for (NetHandler<?> handler : inbound) {
                if (handler.getClass() == type) {
                    return handler;
                }
            }
            NetHandler.ToHandler[] outbound = ch.outboundHandlers();
            for (NetHandler<?> handler : outbound) {
                if (handler.getClass() == type) {
                    return handler;
                }
            }
            return null;
        }

        @Override
        int handlerMask(NetHandler<?> handler) {
            NetHandler.TiHandler[] inbound = ch.inboundHandlers();
            int[] inboundMasks = ch.inboundMasks();
            for (int i = 0; i < inbound.length; i++) {
                if (inbound[i] == handler) {
                    return inboundMasks[i];
                }
            }
            NetHandler.ToHandler[] outbound = ch.outboundHandlers();
            int[] outboundMasks = ch.outboundMasks();
            for (int i = 0; i < outbound.length; i++) {
                if (outbound[i] == handler) {
                    return outboundMasks[i];
                }
            }
            return 0;
        }

        void recv(byte[] data) {
            if (closing) {
                return;
            }
            Object msg = data;
            NetHandler.TiHandler[] handlers = ch.inboundHandlers();
            int[] masks = ch.inboundMasks();
            for (int i = 0; i < handlers.length; i++) {
                if ((masks[i] & NetHandler.ON_MSG_MASK) == 0) {
                    continue;
                }
                ch.clearPropagation();
                handlers[i].onMsg(msg);
                if (!ch.broadcastRequested()) {
                    break;
                }
                if (ch.messageChanged()) {
                    msg = ch.pendingMessage();
                }
            }
            finishPropagation();
        }

        void write(Object data) {
            if (closing || ch.isShutdown()) {
                return;
            }
            Object msg = data;
            NetHandler.ToHandler[] handlers = ch.outboundHandlers();
            int[] masks = ch.outboundMasks();
            for (int i = 0; i < handlers.length; i++) {
                if ((masks[i] & NetHandler.ON_MSG_MASK) == 0) {
                    continue;
                }
                ch.clearPropagation();
                handlers[i].onMsg(msg);
                if (!ch.broadcastRequested()) {
                    break;
                }
                if (ch.messageChanged()) {
                    msg = ch.pendingMessage();
                }
            }
            finishPropagation();
        }

        void shutdown(Duration timeout) {
            if (closing || ch.isShutdown()) {
                return;
            }
            if (shutdownTcp() < 0) {
                engine.beginClose(this);
                return;
            }
            engine.queuePtask(new PTask.ShutdownTimeout(ch, timeout));
        }

        @Override
        void enterExit() {
            if (closing || !initialized || ch.isShutdown()) {
                return;
            }
            if (shutdownTcp() < 0) {
                engine.beginClose(this);
            }
        }

        private int shutdownTcp() {
            ch.markShutdown();
            return NetOps.shutdownWrite(ch.socket());
        }
    }

    private static final class UNode extends Node {
        private final Ch.UCh ch;
        private final AtomicReference<Conf.Result<ChRef.URef>> configureResult;

        UNode(Engine engine, int slot, Ch.UCh ch, Thread configureThread,
              AtomicReference<Conf.Result<ChRef.URef>> configureResult) {
            super(engine, slot, configureThread);
            this.ch = ch;
            this.configureResult = configureResult;
        }

        @Override
        Ch.UCh ch() {
            return ch;
        }

        @Override
        ChRef.URef ref() {
            return ch.ref();
        }

        @Override
        boolean isServer() {
            return false;
        }

        @Override
        void completeSuccess() {
            Thread thread = takeConfigureThread();
            configureResult.setRelease(Conf.Result.success(ch.ref()));
            LockSupport.unpark(thread);
        }

        @Override
        boolean initializeHandlers() {
            NetHandler.UiHandler[] inbound = ch.inboundHandlers();
            int[] inboundMasks = ch.inboundMasks();
            for (int i = 0; i < inbound.length; i++) {
                if ((inboundMasks[i] & NetHandler.ON_INIT_MASK) != 0) {
                    inbound[i].onInit();
                }
                initInbound = i + 1;
                if (ch.takeClose()) {
                    engine.beginClose(this);
                    return false;
                }
            }
            NetHandler.UoHandler[] outbound = ch.outboundHandlers();
            int[] outboundMasks = ch.outboundMasks();
            for (int i = 0; i < outbound.length; i++) {
                if ((outboundMasks[i] & NetHandler.ON_INIT_MASK) != 0) {
                    outbound[i].onInit();
                }
                initOutbound = i + 1;
                if (ch.takeClose()) {
                    engine.beginClose(this);
                    return false;
                }
            }
            return true;
        }

        @Override
        void removeHandlers() {
            NetHandler.UiHandler[] inbound = ch.inboundHandlers();
            int[] inboundMasks = ch.inboundMasks();
            for (int i = initInbound - 1; i >= 0; i--) {
                if ((inboundMasks[i] & NetHandler.ON_REMOVE_MASK) != 0) {
                    inbound[i].onRemove();
                }
            }
            NetHandler.UoHandler[] outbound = ch.outboundHandlers();
            int[] outboundMasks = ch.outboundMasks();
            for (int i = initOutbound - 1; i >= 0; i--) {
                if ((outboundMasks[i] & NetHandler.ON_REMOVE_MASK) != 0) {
                    outbound[i].onRemove();
                }
            }
        }

        @Override
        void dispatchClosure() {
            NetHandler.UoHandler[] outbound = ch.outboundHandlers();
            int[] outboundMasks = ch.outboundMasks();
            for (int i = 0; i < initOutbound; i++) {
                if ((outboundMasks[i] & NetHandler.ON_CLOSURE_MASK) != 0) {
                    outbound[i].onClosure();
                }
            }
        }

        @Override
        int resolveInterest(int currentInterest) {
            return ch.resolveInterest(currentInterest);
        }

        @Override
        void dispatchInterest(int previousInterest, int interest) {
            if (((previousInterest ^ interest) & Mux.WRITABLE) != 0) {
                dispatchWritability((interest & Mux.WRITABLE) != 0);
                if (closing) {
                    return;
                }
            }
            if (((previousInterest ^ interest) & Mux.READABLE) != 0) {
                dispatchReadability((interest & Mux.READABLE) != 0);
            }
        }

        private void dispatchWritability(boolean writable) {
            NetHandler.UiHandler[] handlers = ch.inboundHandlers();
            int[] masks = ch.inboundMasks();
            for (int i = 0; i < handlers.length; i++) {
                if ((masks[i] & NetHandler.ON_WRITABILITY_CHANGED_MASK) == 0) {
                    continue;
                }
                ch.clearPropagation();
                handlers[i].onWritabilityChanged(writable);
                if (!ch.broadcastRequested()) {
                    break;
                }
            }
            finishPropagation();
        }

        private void dispatchReadability(boolean readable) {
            NetHandler.UiHandler[] handlers = ch.inboundHandlers();
            int[] masks = ch.inboundMasks();
            for (int i = 0; i < handlers.length; i++) {
                if ((masks[i] & NetHandler.ON_READABILITY_CHANGED_MASK) == 0) {
                    continue;
                }
                ch.clearPropagation();
                handlers[i].onReadabilityChanged(readable);
                if (!ch.broadcastRequested()) {
                    break;
                }
            }
            finishPropagation();
        }

        @Override
        NetHandler<?> findHandler(Class<?> type) {
            NetHandler.UiHandler[] inbound = ch.inboundHandlers();
            for (NetHandler<?> handler : inbound) {
                if (handler.getClass() == type) {
                    return handler;
                }
            }
            NetHandler.UoHandler[] outbound = ch.outboundHandlers();
            for (NetHandler<?> handler : outbound) {
                if (handler.getClass() == type) {
                    return handler;
                }
            }
            return null;
        }

        @Override
        int handlerMask(NetHandler<?> handler) {
            NetHandler.UiHandler[] inbound = ch.inboundHandlers();
            int[] inboundMasks = ch.inboundMasks();
            for (int i = 0; i < inbound.length; i++) {
                if (inbound[i] == handler) {
                    return inboundMasks[i];
                }
            }
            NetHandler.UoHandler[] outbound = ch.outboundHandlers();
            int[] outboundMasks = ch.outboundMasks();
            for (int i = 0; i < outbound.length; i++) {
                if (outbound[i] == handler) {
                    return outboundMasks[i];
                }
            }
            return 0;
        }

        void recv(byte[] data, Loc remote) {
            if (closing) {
                return;
            }
            Object msg = data;
            NetHandler.UiHandler[] handlers = ch.inboundHandlers();
            int[] masks = ch.inboundMasks();
            for (int i = 0; i < handlers.length; i++) {
                if ((masks[i] & NetHandler.ON_MSG_MASK) == 0) {
                    continue;
                }
                ch.clearPropagation();
                handlers[i].onMsg(msg, remote);
                if (!ch.broadcastRequested()) {
                    break;
                }
                if (ch.messageChanged()) {
                    msg = ch.pendingMessage();
                }
            }
            finishPropagation();
        }

        void write(Object data, Loc remote) {
            if (closing) {
                return;
            }
            Object msg = data;
            NetHandler.UoHandler[] handlers = ch.outboundHandlers();
            int[] masks = ch.outboundMasks();
            for (int i = 0; i < handlers.length; i++) {
                if ((masks[i] & NetHandler.ON_MSG_MASK) == 0) {
                    continue;
                }
                ch.clearPropagation();
                handlers[i].onMsg(msg, remote);
                if (!ch.broadcastRequested()) {
                    break;
                }
                if (ch.messageChanged()) {
                    msg = ch.pendingMessage();
                }
            }
            finishPropagation();
        }

        @Override
        void enterExit() {
            if (closing || !initialized) {
                return;
            }
            engine.beginClose(this);
        }

        @Override
        void error(int error, Failure.Op op) {
            engine.finishNode(this);
        }
    }
}
