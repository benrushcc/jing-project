package io.jingproject.net;

import io.jingproject.bindings.alloc.Allocator;
import io.jingproject.common.ConfigurationFactory;
import io.jingproject.common.MpscQueue;
import io.jingproject.common.Utils;
import io.jingproject.ffm.NativeSegmentAccess;

import java.lang.invoke.VarHandle;
import java.time.Duration;
import java.util.PriorityQueue;

public final class Poller implements Runnable, AutoCloseable {
    private static final int MIN_BUF_SIZE = 1024;
    private static final int RCV_SIZE = ConfigurationFactory.confAsInt("jing.net.poller.rcvsize", 65536);
    private static final int RCVF_SIZE = ConfigurationFactory.confAsInt("jing.net.poller.rcvfsize", 32768);
    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(30);
    private final MpscQueue<WTask> wq;
    private final Sub sub;
    private final PTask[] pTasks;
    private final Mux mux;
    private final Allocator allocator;
    private final long recvBuf;
    private final long addrBuf;
    private final PriorityQueue<Timer> timers;
    private Node[] nodes = new Node[64];
    private WTask[] outBatch = new WTask[64];
    private int outCount;
    private boolean stopping;

    static {
        if (RCV_SIZE < MIN_BUF_SIZE) {
            throw new ExceptionInInitializerError("recv buffer size too small : " + RCV_SIZE);
        }
        if (RCVF_SIZE < MIN_BUF_SIZE) {
            throw new ExceptionInInitializerError("recvfrom buffer size too small : " + RCVF_SIZE);
        }
    }

    public Poller(MpscQueue<WTask> wq, Sub sub, PTask[] pTasks) {
        this.wq = wq;
        this.sub = sub;
        this.pTasks = pTasks;
        this.mux = Mux.newInstance();
        this.allocator = Allocator.newAllocator();
        this.recvBuf = allocator.alloc(Math.max(RCV_SIZE, RCVF_SIZE));
        this.addrBuf = allocator.alloc(Loc.ADDR_LEN);
        this.timers = new PriorityQueue<>((a, b) -> Long.compare(a.due, b.due));
        this.mux.ctl(sub.socket(), 0, Mux.READABLE, -1);
    }

    @Override
    public void run() {
        try {
            while (!stopping) {
                int timeout = nextTimeout();
                int polled = mux.poll(timeout);
                processWaker(polled);
                if (stopping) {
                    break;
                }
                processWritableEvents(polled);
                processReadableEvents(polled);
                processTimers();
                flushOutput();
            }
        } finally {
            close();
        }
    }

    private int nextTimeout() {
        Timer timer = timers.peek();
        if (timer == null) {
            return -1;
        }
        long delay = timer.due - System.nanoTime();
        if (delay <= 0L) {
            return 0;
        }
        long millis = (delay + 999_999L) / 1_000_000L;
        return (int) Math.min(millis, Integer.MAX_VALUE);
    }

    private void processWaker(int polled) {
        for (int i = 0; i < polled; i++) {
            Mux.MuxEvent event = mux.event(i);
            if (event.data() == -1) {
                handleWakeup();
                if (stopping) {
                    return;
                }
            }
        }
    }

    private void handleWakeup() {
        int count = sub.read();
        VarHandle.acquireFence();
        for (int i = 0; i < count; i++) {
            handlePTask(pTasks[i]);
            if (stopping) {
                return;
            }
        }
        emit(new WTask.IoReady());
    }

    private void processWritableEvents(int polled) {
        for (int i = 0; i < polled; i++) {
            Mux.MuxEvent event = mux.event(i);
            if (event.data() >= 0 && event.writable()) {
                Node node = node(event.data());
                if (node != null && node.type == Type.TCP && !node.initialized) {
                    initializeTcp(node, true);
                }
            }
        }
    }

    private void processReadableEvents(int polled) {
        for (int i = 0; i < polled; i++) {
            Mux.MuxEvent event = mux.event(i);
            if (event.data() >= 0 && event.readable()) {
                Node node = node(event.data());
                if (node != null) {
                    handleReadable(node);
                }
            }
        }
    }

    private Node node(int slot) {
        return slot >= 0 && slot < nodes.length ? nodes[slot] : null;
    }

    private void handleReadable(Node node) {
        switch (node.type) {
            case TCP_SERVER -> emit(new WTask.IoAccept((Ch.TsCh) node.ch));
            case TCP -> {
                if (!node.initialized) {
                    initializeTcp(node, false);
                    return;
                }
                int r = NetOps.recv(node.socket, recvBuf, RCV_SIZE);
                if (r < 0) {
                    int err = -r;
                    if (isBlock(err)) {
                        return;
                    }
                    removeNode(node);
                    emit(new WTask.IoErr(node.ch, err, Failure.Op.RECV));
                } else if (r == 0) {
                    removeNode(node);
                    emit(new WTask.IoClosed(node.ch));
                } else {
                    byte[] data = new byte[r];
                    NativeSegmentAccess.copy(recvBuf, data, 0, r);
                    emit(new WTask.IoRecv((Ch.TcCh) node.ch, data));
                }
            }
            case UDP -> {
                int r = NetOps.recvfrom(node.socket, recvBuf, RCVF_SIZE, addrBuf);
                if (r < 0) {
                    int err = -r;
                    if (isBlock(err)) {
                        return;
                    }
                    removeNode(node);
                    emit(new WTask.IoErr(node.ch, err, Failure.Op.RECVFROM));
                } else {
                    byte[] data;
                    if (r == 0) {
                        data = Utils.emptyByteArray();
                    } else {
                        data = new byte[r];
                        NativeSegmentAccess.copy(recvBuf, data, 0, r);
                    }
                    emit(new WTask.IoUdp((Ch.UCh) node.ch, data, Loc.from(addrBuf)));
                }
            }
        }
    }

    private void initializeTcp(Node node, boolean writable) {
        int opt = NetOps.getErrOpt(node.socket);
        if (opt != 0) {
            int err = opt < 0 ? -opt : opt;
            removeNode(node);
            emit(new WTask.IoErr(node.ch, err, Failure.Op.CONNECT));
            return;
        }
        if (!writable) {
            return;
        }
        node.initialized = true;
        setInterest(node, Mux.READABLE);
        emit(new WTask.IoInitialized(node.ch));
    }

    private void handlePTask(PTask task) {
        switch (task) {
            case PTask.TsConf conf -> {
                Node node = new Node(conf.slot(), conf.socket(), conf.ch(), Type.TCP_SERVER);
                node.initialized = true;
                installNode(node, Mux.READABLE);
                emit(new WTask.IoInitialized(node.ch));
            }
            case PTask.TcConf conf -> {
                Node node = new Node(conf.slot(), conf.socket(), conf.ch(), Type.TCP);
                if (conf.connecting()) {
                    node.initialized = false;
                    installNode(node, Mux.WRITABLE);
                    scheduleTimeout(conf.connectTimeout() == null ? DEFAULT_CONNECT_TIMEOUT : conf.connectTimeout(),
                            TimeoutType.CONNECT, node, null, null);
                } else {
                    node.initialized = true;
                    installNode(node, Mux.READABLE);
                    emit(new WTask.IoInitialized(node.ch));
                }
            }
            case PTask.UConf conf -> {
                Node node = new Node(conf.slot(), conf.socket(), conf.ch(), Type.UDP);
                node.initialized = true;
                installNode(node, Mux.READABLE);
                emit(new WTask.IoInitialized(node.ch));
            }
            case PTask.Child child -> {
                Node node = new Node(child.slot(), child.socket(), child.ch(), Type.TCP);
                node.initialized = true;
                installNode(node, Mux.READABLE);
                emit(new WTask.IoInitialized(node.ch));
            }
            case PTask.Interest interest -> {
                Node node = node(interest.slot(), interest.ch());
                if (node != null) {
                    setInterest(node, interest.interest());
                    emit(new WTask.IoInterest(interest.ch(), node.rwState));
                }
            }
            case PTask.ShutdownTimeout timeout -> {
                Node node = node(timeout.ch().slot(), timeout.ch());
                if (node != null) {
                    scheduleTimeout(timeout.timeout(), TimeoutType.SHUTDOWN, node, null, null);
                }
            }
            case PTask.Close close -> {
                Node node = node(close.slot(), close.ch());
                if (node != null) {
                    removeNode(node);
                    emit(new WTask.IoClosed(node.ch));
                }
            }
            case PTask.HandlerTimeout timeout -> {
                Ch ch = timeout.handler().ch();
                Node node = node(ch.slot(), ch);
                if (node != null) {
                    scheduleTimeout(timeout.timeout(), TimeoutType.HANDLER, node, timeout.handler(), timeout.data());
                }
            }
            case PTask.WorkerTimeout timeout ->
                    scheduleTimeout(timeout.timeout(), TimeoutType.WORKER, null, null, null);
            case PTask.Stop _ -> stopping = true;
        }
    }

    private void installNode(Node node, int interest) {
        if (node.slot >= nodes.length) {
            int newLength = Math.max(nodes.length * 2, Math.addExact(node.slot, 1));
            Node[] newNodes = new Node[newLength];
            System.arraycopy(nodes, 0, newNodes, 0, nodes.length);
            nodes = newNodes;
        }
        nodes[node.slot] = node;
        node.rwState = 0;
        setInterest(node, interest);
    }

    private void scheduleTimeout(Duration timeout, TimeoutType type, Node owner, NetHandler<?> handler, Object data) {
        long delay = timeout == null ? 0L : timeout.toNanos();
        timers.add(new Timer(System.nanoTime() + delay, type, owner, handler, data));
    }

    private void setInterest(Node node, int interest) {
        int old = node.rwState;
        if (old == interest) {
            return;
        }
        if (old != 0 || interest != 0) {
            mux.ctl(node.socket, old, interest, node.slot);
        }
        node.rwState = interest;
    }

    private void removeNode(Node node) {
        if (node.slot < nodes.length && nodes[node.slot] == node) {
            nodes[node.slot] = null;
        }
        if (node.rwState != 0) {
            mux.ctl(node.socket, node.rwState, 0, node.slot);
            node.rwState = 0;
        }
    }

    private Node node(int slot, Ch ch) {
        if (slot < 0 || slot >= nodes.length) {
            return null;
        }
        Node node = nodes[slot];
        if (node == null || node.ch != ch) {
            return null;
        }
        return node;
    }

    private void processTimers() {
        long now = System.nanoTime();
        while (true) {
            Timer timer = timers.peek();
            if (timer == null || timer.due > now) {
                return;
            }
            timers.poll();
            switch (timer.type) {
                case CONNECT -> {
                    Node node = timer.owner;
                    if (node != null && node.initialized) {
                        continue;
                    }
                    if (node != null && node.slot < nodes.length && nodes[node.slot] == node) {
                        removeNode(node);
                        emit(new WTask.IoErr(node.ch, 0, Failure.Op.CONNECT_TIMEOUT));
                    }
                }
                case HANDLER -> {
                    if (timer.owner != null && timer.owner.slot < nodes.length
                            && nodes[timer.owner.slot] == timer.owner) {
                        emit(new WTask.HandlerTimeout(timer.handler, timer.data));
                    }
                }
                case WORKER -> emit(new WTask.WorkerTimeout());
                case SHUTDOWN -> {
                    Node node = timer.owner;
                    if (node != null && node.slot < nodes.length && nodes[node.slot] == node) {
                        removeNode(node);
                        emit(new WTask.IoClosed(node.ch));
                    }
                }
            }
        }
    }

    private void emit(WTask task) {
        if (outCount == outBatch.length) {
            WTask[] newBatch = new WTask[Math.addExact(outBatch.length, outBatch.length)];
            System.arraycopy(outBatch, 0, newBatch, 0, outBatch.length);
            outBatch = newBatch;
        }
        outBatch[outCount] = task;
        outCount = Math.incrementExact(outCount);
    }

    private void flushOutput() {
        if (outCount == 0) {
            return;
        }
        wq.produce(outBatch, outCount);
        outCount = 0;
    }

    private static boolean isBlock(int err) {
        return err == NetOps.sendBlockCode() || err == NetOps.connectBlockCode();
    }

    @Override
    public void close() {
        mux.close();
        allocator.close();
    }

    private enum Type {
        TCP_SERVER,
        TCP,
        UDP
    }

    private enum TimeoutType {
        CONNECT,
        HANDLER,
        WORKER,
        SHUTDOWN
    }

    private static final class Node {
        private final int slot;
        private final int socket;
        private final Ch ch;
        private final Type type;
        private int rwState;
        private boolean initialized;

        private Node(int slot, int socket, Ch ch, Type type) {
            this.slot = slot;
            this.socket = socket;
            this.ch = ch;
            this.type = type;
        }
    }

    private static final class Timer {
        private final long due;
        private final TimeoutType type;
        private final Node owner;
        private final NetHandler<?> handler;
        private final Object data;

        private Timer(long due, TimeoutType type, Node owner, NetHandler<?> handler, Object data) {
            this.due = due;
            this.type = type;
            this.owner = owner;
            this.handler = handler;
            this.data = data;
        }
    }
}
