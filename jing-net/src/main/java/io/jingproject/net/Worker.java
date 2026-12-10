package io.jingproject.net;

import io.jingproject.bindings.alloc.Allocator;
import io.jingproject.bindings.alloc.ArenaBase;
import io.jingproject.common.ConfigurationFactory;
import io.jingproject.common.MpscQueue;
import io.jingproject.common.Os;

import java.util.Map;

public final class Worker implements Runnable {
    private static final int SIZE = 64;
    private static final int FAILURE_SIZE = 16;
    private static final String WAKER_TYPE = System.getProperty("jing.net.waker", "");
    private static final String POLLER_THREAD_NAME_PREFIX = ConfigurationFactory.conf("jing.net.poller.prefix", "jing-poller-");
    private static final long ARENA_SIZE = ConfigurationFactory.confAsLong("jing.net.worker.arenasize", 67108864L);
    private static final int ARENA_SHRINK_THRESHOLD = ConfigurationFactory.confAsInt("jing.net.worker.arenashrinkthreshold", 2);
    private static final int ARENA_INITIAL_PAGES = ConfigurationFactory.confAsInt("jing.net.worker.arenainitialpages", 16);
    private static final int WTASK_BATCH_SIZE = ConfigurationFactory.confAsInt("jing.net.wtask.batchsize", 1024);
    private static final int PTASK_BATCH_SIZE = ConfigurationFactory.confAsInt("jing.net.ptask.batchsize", 1024);
    private final MpscQueue<WTask> queue;
    private final Slots slots;
    private final int seq;

    public Worker(MpscQueue<WTask> queue, Slots slots, int seq) {
        this.queue = queue;
        this.slots = slots;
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
        try(Engine engine = new Engine(queue, slots, seq)) {
            engine.loop();
        }
    }

    private static abstract class Node {
        private final int socket;
        private final Map<String, NetOption> options;
        private final Object[] resources;

        Node(int socket, Map<String, NetOption> options, Object[] resources) {
            this.socket = socket;
            this.options = options;
            this.resources = resources;
        }
    }

    private static final class TsNode extends Node {
        private final ChRef.TsRef ref;
        private final int inboundMask;
        private final NetHandler.TsiHandler inboundHandler;
        private final int outboundMask;
        private final NetHandler.TsoHandler outboundHandler;

        TsNode(WTask.TsConf tsConf, int socket) {
            super(socket, tsConf.options(), tsConf.resources());
            this.ref = tsConf.ref();
            NetHandlerFacade inboundFacade = NetHandlers.siFacade(tsConf.inboundHandler());
            this.inboundMask = inboundFacade.mask();
            this.inboundHandler = (NetHandler.TsiHandler) inboundFacade.newHandler();
            NetHandlerFacade outboundFacade = NetHandlers.soFacade(tsConf.outboundHandler());
            this.outboundMask = outboundFacade.mask();
            this.outboundHandler = (NetHandler.TsoHandler) outboundFacade.newHandler();
        }
    }

    private static final class TcNode extends Node {
        private final ChRef.TcRef ref;
        private final Loc remote;
        private final int[] inboundMasks;
        private final NetHandler.TiHandler[] inboundHandlers;
        private final int[] outboundMasks;
        private final NetHandler.ToHandler[] outboundHandlers;

        public TcNode(WTask.TcConf tcConf, int socket) {
            super(socket, tcConf.options(), tcConf.resources());
            this.ref = tcConf.ref();
            this.remote = tcConf.remote();
            int isize = tcConf.inboundHandlers().size();
            this.inboundMasks = new int[isize];
            this.inboundHandlers = new NetHandler.TiHandler[isize];
            int osize = tcConf.outboundHandlers().size();
            this.outboundMasks = new int[osize];
            this.outboundHandlers = new NetHandler.ToHandler[osize];
            for (int i = 0; i < isize; i++) {
                Class<? extends NetHandler.TiHandler> c = tcConf.inboundHandlers().get(i);
                NetHandlerFacade n = NetHandlers.tiFacade(c);
                inboundMasks[i] = n.mask();
                inboundHandlers[i] = (NetHandler.TiHandler) n.newHandler();
            }
            for(int i = 0; i < osize; i++) {
                Class<? extends NetHandler.ToHandler> c = tcConf.outboundHandlers().get(i);
                NetHandlerFacade n = NetHandlers.toFacade(c);
                outboundMasks[i] = n.mask();
                outboundHandlers[i] = (NetHandler.ToHandler) n.newHandler();
            }
        }


    }

    private static final class UNode extends Node {
        private final ChRef.URef ref;
        private final Loc remote;
        private final int[] inboundMasks;
        private final NetHandler.UiHandler[] inboundHandlers;
        private final int[] outboundMasks;
        private final NetHandler.UoHandler[] outboundHandlers;

        public UNode(WTask.UConf uConf, int socket) {
            super(socket, uConf.options(), uConf.resources());
            this.ref = uConf.ref();
            this.remote = uConf.remote();
            int isize = uConf.inboundHandlers().size();
            this.inboundMasks = new int[isize];
            this.inboundHandlers = new NetHandler.UiHandler[isize];
            int osize = uConf.outboundHandlers().size();
            this.outboundMasks = new int[osize];
            this.outboundHandlers = new NetHandler.UoHandler[osize];
            for (int i = 0; i < isize; i++) {
                Class<? extends NetHandler.UiHandler> c = uConf.inboundHandlers().get(i);
                NetHandlerFacade n = NetHandlers.uiFacade(c);
                inboundMasks[i] = n.mask();
                inboundHandlers[i] = (NetHandler.UiHandler) n.newHandler();
            }
            for(int i = 0; i < osize; i++) {
                Class<? extends NetHandler.UoHandler> c = uConf.outboundHandlers().get(i);
                NetHandlerFacade n = NetHandlers.uoFacade(c);
                outboundMasks[i] = n.mask();
                outboundHandlers[i] = (NetHandler.UoHandler) n.newHandler();
            }
        }

    }

    private static final class Engine implements AutoCloseable {
        private final MpscQueue<WTask> queue;
        private final Slots slots;
        private final Waker waker;
        private final Pub pub;
        private final WTask[] wTasks;
        private final PTask[] pTasks;
        private final Failure[] failures;
        private int fIndex = 0;
        private final ArenaBase arenaBase;
        private final Thread pollerThread;
        private Node[] nodes;

        private PTask[] pendingPTasks;
        private int pIndex = 0;

        private int socket = -1;
        private boolean blocked = false;
        private boolean pReady = true;

        Engine(MpscQueue<WTask> queue, Slots slots, int seq) {
            this.queue = queue;
            this.slots = slots;
            this.waker = newWaker();
            this.pub = waker.pub();
            this.wTasks = new WTask[WTASK_BATCH_SIZE];
            this.pTasks = new PTask[PTASK_BATCH_SIZE];
            this.failures = new Failure[FAILURE_SIZE];
            this.arenaBase = ArenaBase.newInstance(ARENA_SIZE, ARENA_SHRINK_THRESHOLD, ARENA_INITIAL_PAGES);
            this.pollerThread = Thread.ofPlatform().name(POLLER_THREAD_NAME_PREFIX, seq).start(new Poller(queue, slots, waker, pTasks));
            this.nodes = new Node[SIZE];
        }

        public void loop() {

        }

        private void handle(WTask wTask) {
            switch (wTask) {
                case WTask.IoReady _ -> handleIoReady();
                case WTask.IoErr ioErr -> handleIoErr();
                case WTask.IoAccept ioAccept -> handleIoAccept();
                case WTask.IoRecv ioRecv -> handleIoRecv();
                case WTask.IoRecvfrom ioRecvfrom -> handleIoRecvfrom();
                case WTask.IoWritable ioWritable -> handleIoWritable();
                case WTask.TsConf tsConf -> handleTsConf(tsConf);
                case WTask.TcConf tcConf -> handleTcConf(tcConf);
                case WTask.UConf uConf -> handleUConf(uConf);
                case WTask.Update update -> handleUpdate(update);
                case WTask.Timeout timeout -> handleTimeout(timeout);
                case WTask.Write write -> handleWrite(write);
                case WTask.Shutdown shutdown -> handleShutdown(shutdown);
                case WTask.Close close -> handleClose(close);
                case WTask.Exit exit -> handleExit(exit);
            }
        }

        private void handleIoReady() {

        }

        private void handleIoErr() {

        }

        private void handleIoAccept() {

        }

        private void handleIoRecv() {

        }

        private void handleIoRecvfrom() {

        }

        private void handleIoWritable() {

        }

        private void handleTsConf(WTask.TsConf tsConf) {
            int slot = tsConf.ref().slot();
            if(slot == nodes.length) {
                Node[] newNodes = new Node[Math.addExact(nodes.length, nodes.length)];
                System.arraycopy(nodes, 0, newNodes, 0, nodes.length);
                nodes = newNodes;
            }
            if(nodes[slot] != null) {
                return ;
            }
            TsNode tsNode = new TsNode(tsConf, socket);
            Loc local = tsConf.local();
            Map<String, NetOption> options = tsConf.options();
            int backlog = tsConf.backlog();
            if(tcpSocket(local) && setNonBlocking() && setReuseAddr(options) && setTcpNoDelay(options) &&
                    setIpv6Only(local, options) && setSoRcvbuf(options) && setSoSndbuf(options) && bind(local) && listen(backlog)) {
                nodes[slot] = tsNode;
                pTasks[pIndex++] = new PTask.TsConf(socket, slot);
                return ;
            }
        }

        private void handleTcConf(WTask.TcConf tcConf) {
            Loc local = tcConf.local();
            Map<String, NetOption> options = tcConf.options();
            Loc remote = tcConf.remote();
            if (tcpSocket(local) && setNonBlocking() && setReuseAddr(options) && setTcpNoDelay(options) &&
                    setIpv6Only(local, options) && setSoRcvbuf(options) && setSoSndbuf(options) && bind(local) && connect(remote)) {

            }
        }

        private void handleUConf(WTask.UConf uConf) {
            Loc local = uConf.local();
            Map<String, NetOption> options = uConf.options();
            if (udpSocket(local) && setNonBlocking() && setReuseAddr(options) && setIpv6Only(local, options)
                    && setSoRcvbuf(options) && setSoSndbuf(options) && bind(local)) {

            } else {

            }
        }

        private void handleUpdate(WTask.Update update) {

        }

        private void handleTimeout(WTask.Timeout timeout) {

        }

        private void handleWrite(WTask.Write write) {

        }

        private void handleShutdown(WTask.Shutdown shutdown) {

        }

        private void handleClose(WTask.Close close) {

        }

        private void handleExit(WTask.Exit exit) {

        }

        private boolean tcpSocket(Loc loc) {
            int r = NetOps.socket(loc.domain(), NetOps.sockStreamCode(), NetOps.ipprotoTcpCode());
            if (r < 0) {
                failures[fIndex++] = new Failure(-r, Failure.Op.SOCKET, "failed to create tcp socket");
                return false;
            }
            socket = r;
            return true;
        }

        private boolean udpSocket(Loc loc) {
            int r = NetOps.socket(loc.domain(), NetOps.sockDgramCode(), NetOps.ipprotoUdpCode());
            if (r < 0) {
                failures[fIndex++] = new Failure(-r, Failure.Op.SOCKET, "failed to create udp socket");
                return false;
            }
            socket = r;
            return true;
        }

        private boolean setNonBlocking() {
            int r = NetOps.setNonBlocking(socket);
            if (r < 0) {
                failures[fIndex++] = new Failure(-r, Failure.Op.NON_BLOCK);
                return false;
            }
            return true;
        }

        private boolean setReuseAddr(Map<String, NetOption> options) {
            if (options.get(NetOption.REUSE_ADDR) instanceof NetOption.BoolOption(boolean v)) {
                int solSocketCode = NetOps.solSocketCode();
                int soReuseAddrCode = NetOps.soReuseAddrCode();
                int r = NetOps.setSockopt(socket, solSocketCode, soReuseAddrCode, v ? 1 : 0);
                if (r < 0) {
                    failures[fIndex++] = new Failure(-r, Failure.Op.SET_SOCKET_OPT, "failed to set REUSE_ADDR opt");
                    return false;
                }
            }
            return true;
        }

        private boolean setTcpNoDelay(Map<String, NetOption> options) {
            if (options.get(NetOption.TCP_NODELAY) instanceof NetOption.BoolOption(boolean v)) {
                int ipprotoTcpCode = NetOps.ipprotoTcpCode();
                int tcpNoDelayCode = NetOps.tcpNoDelayCode();
                int r = NetOps.setSockopt(socket, ipprotoTcpCode, tcpNoDelayCode, v ? 1 : 0);
                if (r < 0) {
                    failures[fIndex++] = new Failure(-r, Failure.Op.SET_SOCKET_OPT, "failed to set TCP_NODELAY opt");
                    return false;
                }
            }
            return true;
        }

        private boolean setIpv6Only(Loc loc, Map<String, NetOption> options) {
            if (loc.domain() != NetOps.afInet6Code()) {
                failures[fIndex++] = new Failure(0, Failure.Op.SET_SOCKET_OPT, "IPV6_ONLY not supported : " + loc);
                return false;
            }
            if (options.get(NetOption.IPV6_ONLY) instanceof NetOption.BoolOption(boolean v)) {
                int ipprotoIpv6Code = NetOps.ipprotoIpv6Code();
                int ipv6OnlyCode = NetOps.ipv6OnlyCode();
                int r = NetOps.setSockopt(socket, ipprotoIpv6Code, ipv6OnlyCode, v ? 1 : 0);
                if (r < 0) {
                    failures[fIndex++] = new Failure(-r, Failure.Op.SET_SOCKET_OPT, "failed to set IPV6_ONLY opt");
                    return false;
                }
            }
            return true;
        }

        private boolean setSoRcvbuf(Map<String, NetOption> options) {
            if (options.get(NetOption.SO_RCVBUF) instanceof NetOption.IntOption(int v)) {
                int solSocketCode = NetOps.solSocketCode();
                int soRcvbufCode = NetOps.soRcvbufCode();
                int r = NetOps.setSockopt(socket, solSocketCode, soRcvbufCode, v);
                if (r < 0) {
                    failures[fIndex++] = new Failure(-r, Failure.Op.SET_SOCKET_OPT, "failed to set SO_RCVBUF opt");
                    return false;
                }
            }
            return true;
        }

        private boolean setSoSndbuf(Map<String, NetOption> options) {
            if (options.get(NetOption.SO_SNDBUF) instanceof NetOption.IntOption(int v)) {
                int solSocketCode = NetOps.solSocketCode();
                int soSndbufCode = NetOps.soSndbufCode();
                int r = NetOps.setSockopt(socket, solSocketCode, soSndbufCode, v);
                if (r < 0) {
                    failures[fIndex++] = new Failure(-r, Failure.Op.SET_SOCKET_OPT, "failed to set SO_SNDBUF opt");
                    return false;
                }
            }
            return true;
        }

        private boolean bind(Loc loc) {
            try (Allocator allocator = Allocator.newArenaAllocator(arenaBase)) {
                long addr = allocator.alloc(Loc.ADDR_LEN);
                loc.into(addr);
                int r = NetOps.bind(socket, addr);
                if (r < 0) {
                    failures[fIndex++] = new Failure(-r, Failure.Op.BIND, "failed to bind ip : " + loc);
                    return false;
                }
                return true;
            }
        }

        private boolean listen(int backlog) {
            int r = NetOps.listen(socket, backlog);
            if (r < 0) {
                failures[fIndex++] = new Failure(-r, Failure.Op.LISTEN);
                return false;
            }
            return true;
        }

        private boolean connect(Loc loc) {
            try (Allocator allocator = Allocator.newArenaAllocator(arenaBase)) {
                long addr = allocator.alloc(Loc.ADDR_LEN);
                loc.into(addr);
                int r = NetOps.connect(socket, addr);
                if (r < 0) {
                    int err = -r;
                    if (err == NetOps.connectBlockCode()) {
                        blocked = true;
                        return true;
                    }
                    failures[fIndex++] = new Failure(err, Failure.Op.CONNECT, "failed to connect ip : " + loc);
                    return false;
                }
                return true;
            }
        }

        @Override
        public void close() {

        }
    }
}
