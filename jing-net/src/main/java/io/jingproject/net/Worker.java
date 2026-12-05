package io.jingproject.net;

import io.jingproject.bindings.alloc.Allocator;
import io.jingproject.bindings.alloc.ArenaBase;
import io.jingproject.common.MpscQueue;
import io.jingproject.common.Os;
import io.jingproject.common.log.Logger;
import io.jingproject.common.log.LoggerFactory;
import io.jingproject.ffm.NativeSegmentAccess;

import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Map;

public final class Worker implements Runnable {
    private static final Logger log = LoggerFactory.getLogger(Worker.class);
    private static final String WAKER_TYPE = System.getProperty("jing.net.waker", "");
    private static final NetBindings NET_BINDINGS = NetBindings.IMPL;
    private static final int CONNECT_BLOCK = NET_BINDINGS.connectBlockCode();
    private static final int SEND_BLOCK = NET_BINDINGS.sendBlockCode();

    private static final int AF_INET = NET_BINDINGS.afInetCode();
    private static final int AF_INET6 = NET_BINDINGS.afInet6Code();
    private static final int AF_UNIX = NET_BINDINGS.afUnixCode();

    private static final int SOL_SOCKET = NET_BINDINGS.solSocketCode();

    private static final int SOCK_STREAM = NET_BINDINGS.sockStreamCode();
    private static final int SOCK_DGRAM = NET_BINDINGS.sockDgramCode();

    private static final int IPPROTO_TCP = NET_BINDINGS.ipprotoTcpCode();
    private static final int IPPROTO_UDP = NET_BINDINGS.ipprotoUdpCode();
    private static final int IPPROTO_IPV6 = NET_BINDINGS.ipprotoIpv6Code();

    private static final int SO_REUSEADDR = NET_BINDINGS.soReuseAddrCode();
    private static final int TCP_NODELAY = NET_BINDINGS.tcpNoDelayCode();
    private static final int IPV6_V6ONLY = NET_BINDINGS.ipv6OnlyCode();
    private static final int SO_RCVBUF = NET_BINDINGS.soRcvbufCode();
    private static final int SO_SNDBUF = NET_BINDINGS.soSndbufCode();

    private final NetConfig config;
    private final MpscQueue<WorkerMsg> queue;
    private final Slots slots;
    private final int seq;

    public Worker(NetConfig config, MpscQueue<WorkerMsg> queue, Slots slots, int seq) {
        this.config = config;
        this.queue = queue;
        this.slots = slots;
        this.seq = seq;
    }

    private static void logSwallowed(String action, RuntimeException e) {
        log.error("exception swallowed while invoking [" + action + "], cause : " + e.getMessage(), e);
    }

    private static Waker newWaker() {
       return switch (Os.current()) {
           case WINDOWS -> new Waker.UdsWaker();
           case LINUX -> {
               if(WAKER_TYPE.equals("uds")) {
                   yield new Waker.UdsWaker();
               }
               if(WAKER_TYPE.equals("spair")) {
                   yield new Waker.SpairWaker();
               }
               yield new Waker.EfdWaker();
           }
           case MACOS -> {
               if(WAKER_TYPE.equals("uds")) {
                   yield new Waker.UdsWaker();
               }
               yield new Waker.SpairWaker();
           }
       };
    }

    private static abstract class Node {
        protected final Loc local;
        protected final Map<String, NetOption> options;
        protected final List<Object> resources;

        public Node(WorkerMsg.ConfigureMsg configureMsg) {
            this.local = configureMsg.local();
            this.options = configureMsg.options();
            this.resources = configureMsg.resources();
        }


    }

    private static final class TcpServerNode extends Node {
        private final TcpServerChRef ref;
        private final int inboundMask;
        private final TcpServerInboundHandler inboundHandler;
        private final int outboundMask;
        private final TcpServerOutboundHandler outboundHandler;

        public TcpServerNode(WorkerMsg.ConfigureMsg configureMsg) {
            super(configureMsg);
            this.ref = (TcpServerChRef) configureMsg.ref();
            NetHandlerFacade inboundFacade = NetHandlers.siFacade(configureMsg.inboundHandlers().getFirst());
            this.inboundMask = inboundFacade.mask();
            this.inboundHandler = (TcpServerInboundHandler) inboundFacade.newHandler();
            NetHandlerFacade outboundFacade = NetHandlers.soFacade(configureMsg.inboundHandlers().getFirst());
            this.outboundMask = outboundFacade.mask();
            this.outboundHandler = (TcpServerOutboundHandler) outboundFacade.newHandler();
        }

        public void fail(TcpServerFailure failure) {
            if((inboundMask & TcpServerInboundHandler.ON_FAILURE_MASK) != 0) {
                inboundHandler.onFailure(failure);
            }
            if((outboundMask & TcpServerInboundHandler.ON_FAILURE_MASK) != 0) {
                outboundHandler.onFailure(failure);
            }
        }
    }

    private static final class TcpNode extends Node {
        private final TcpChRef ref;
        private final Loc remote;
        private final List<MaskedInboundHandler> inboundHandlers;
        private final List<MaskedOutboundHandler> outboundHandlers;

        record MaskedInboundHandler(int mask, TcpInboundHandler tcpInboundHandler) {

        }

        record MaskedOutboundHandler(int mask, TcpOutboundHandler tcpOutboundHandler) {

        }

        public TcpNode(WorkerMsg.ConfigureMsg configureMsg) {
            super(configureMsg);
            this.ref = (TcpChRef) configureMsg.ref();
            this.remote = configureMsg.remote();
            this.inboundHandlers = configureMsg.inboundHandlers().stream().map(implType -> {
                NetHandlerFacade fc = NetHandlers.tiFacade(implType);
                int mask = fc.mask();
                TcpInboundHandler handler = (TcpInboundHandler) fc.newHandler();
                return new MaskedInboundHandler(mask, handler);
            }).toList();
            this.outboundHandlers = configureMsg.outboundHandlers().stream().map(implType -> {
                NetHandlerFacade fc = NetHandlers.toFacade(implType);
                int mask = fc.mask();
                TcpOutboundHandler handler = (TcpOutboundHandler) fc.newHandler();
                return new MaskedOutboundHandler(mask, handler);
            }).toList();
        }


        protected void fail(TcpFailure failure) {
            for (MaskedInboundHandler m : inboundHandlers) {
                if((m.mask() & TcpInboundHandler.ON_FAILURE_MASK) != 0) {
                    m.tcpInboundHandler().onFailure(failure);
                }
            }
            for (MaskedOutboundHandler m : outboundHandlers) {
                if((m.mask() & TcpOutboundHandler.ON_FAILURE_MASK) != 0) {
                    m.tcpOutboundHandler().onFailure(failure);
                }
            }
        }
    }

    private static final class UdpNode extends Node {
        private final UdpChRef ref;

        public UdpNode(WorkerMsg.ConfigureMsg configureMsg) {
            super(configureMsg);
            this.ref = (UdpChRef) configureMsg.ref();
        }

        public void fail(Throwable throwable) {

        }
    }

    private static final class Engine implements AutoCloseable {
        private static final int SIZE = 64;
        private final ArenaBase arenaBase;
        private final Waker waker;
        private final Pub pub;
        private final PollerMsg[] pollerMsgs;
        private final WorkerMsg[] workerMsgs;
        private final Thread pollerThread;
        private Node[] entries = new Node[SIZE];
        private int pollerIndex;
        private int state;

        Engine(NetConfig config, int seq) {
            this.arenaBase = ArenaBase.newInstance(config.pollerArenaSize(), config.pollerArenaShrinkThreshold(), config.pollerArenaInitialPages());
            this.waker = newWaker();
            this.pub = waker.pub();
            this.pollerMsgs = new PollerMsg[config.pollerBatchSize()];
            this.workerMsgs = new WorkerMsg[config.workerBatchSize()];
            Poller poller = new Poller(config, pollerMsgs, waker.sub());
            this.pollerThread = Thread.ofPlatform().name(config.pollerThreadNamePrefix(), seq).start(poller);
        }

        public WorkerMsg[] workerMsgs() {
            return workerMsgs;
        }

        public int state() {
            return state;
        }

        public void setState(int state) {
            this.state = state;
        }

        public void addNode(int slot, Node node) {
            int len = entries.length;
            if(slot == len) {
                Node[] newNodes = new Node[Math.multiplyExact(2, len)];
                System.arraycopy(entries, 0, newNodes, 0, len);
                entries = newNodes;
            }
            if(entries[slot] != null) {
                throw new NetError("node already exists");
            }
            entries[slot] = node;
        }

        public Allocator newAlloc() {
            return Allocator.newArenaAllocator(arenaBase);
        }

        @Override
        public void close() {

        }
    }

    @Override
    public void run() {
        try(Engine engine = new Engine(config, seq)) {
            WorkerMsg[] workerMsgs = engine.workerMsgs();
            for( ; ; ) {
                int consumed = queue.consume(workerMsgs, workerMsgs.length);
                for(int i = 0; i < consumed; i++) {
                    WorkerMsg workerMsg = workerMsgs[i];
                    switch (workerMsg) {
                        case WorkerMsg.ConfigureMsg configureMsg -> handleConfigureMsg(engine, configureMsg);
                        case WorkerMsg.RefMsg refMsg -> handleRefMsg(engine, refMsg);
                        case WorkerMsg.ShutdownMsg shutdownMsg -> handleShutdownMsg(engine, shutdownMsg);
                    }
                }
            }
        } catch (Throwable t) {
            log.error("worker-" + seq + " failed with fatal error, exiting thread now", t);
        }
    }

    private void handleConfigureMsg(Engine engine, WorkerMsg.ConfigureMsg configureMsg) {
        switch (configureMsg.ref()) {
            case TcpServerChRef tcpServerChannelRef -> handleTcpServerConfigureMsg(engine, tcpServerChannelRef, configureMsg);
            case TcpChRef tcpChannelRef -> handleTcpConfigureMsg(engine, tcpChannelRef, configureMsg);
            case UdpChRef udpChannelRef -> handleUdpConfigureMsg(engine, udpChannelRef, configureMsg);
        }
    }

    private void handleTcpServerConfigureMsg(Engine engine, TcpServerChRef ref, WorkerMsg.ConfigureMsg configureMsg) {
        try(Allocator allocator = engine.newAlloc()) {
            Loc loc = configureMsg.local();
            int ipType = loc.ipType() == Loc.IPV4 ? AF_INET : AF_INET6;
            int socket = NET_BINDINGS.socket(ipType, SOCK_STREAM, IPPROTO_TCP);
            if(socket < 0) {
                int err = -socket;
                throw new NetException("failed to create tcp server socket, err : " + err);
            }
            setNonBlocking(socket);
            Map<String, NetOption> options = configureMsg.options();
            if(options.get(NetOption.REUSE_ADDR) instanceof NetOption.BoolOption(boolean v)) {
                setOpt(socket, SOL_SOCKET, SO_REUSEADDR, v ? 1 : 0);
            }
            if (options.get(NetOption.TCP_NODELAY) instanceof NetOption.BoolOption(boolean v)) {
                setOpt(socket, IPPROTO_TCP, TCP_NODELAY, v ? 1 : 0);
            }
            if (options.get(NetOption.IPV6_ONLY) instanceof NetOption.BoolOption(boolean v)) {
                setOpt(socket, IPPROTO_IPV6, IPV6_V6ONLY, v ? 1 : 0);
            }
            if (options.get(NetOption.SO_RCVBUF) instanceof NetOption.IntOption(int v)) {
                setOpt(socket, SOL_SOCKET, SO_RCVBUF, v);
            }
            if (options.get(NetOption.SO_SNDBUF) instanceof NetOption.IntOption(int v)) {
                setOpt(socket, SOL_SOCKET, SO_SNDBUF, v);
            }
            long addr = 0L;
            MemorySegment localAddr = loc.ipAddress();
            if(localAddr != null) {
                long localAddrSize = localAddr.byteSize();
                addr = allocator.alloc(Loc.ADDR_LEN);
                MemorySegment.copy(localAddr, 0L, MemorySegment.ofAddress(addr), 0L, localAddrSize);
                NativeSegmentAccess.setByte(addr, localAddrSize, (byte) '\0');
            }
            bind(socket, ipType, addr, loc.port());
            listen(socket, configureMsg.backlog());
        } catch (RuntimeException e) {
            logSwallowed("tcp server configure", e);
            return ;
        }
        try {
            TcpServerNode node = new TcpServerNode(configureMsg);
            engine.addNode(ref.slot(), node);
        } catch (Throwable t) {
            throw new NetError("failed to configure tcp server", t);
        }
    }

    private void handleTcpConfigureMsg(Engine engine, TcpChRef ref, WorkerMsg.ConfigureMsg configureMsg) {
    }

    private void handleUdpConfigureMsg(Engine engine, UdpChRef ref, WorkerMsg.ConfigureMsg configureMsg) {
    }

    private void handleRefMsg(Engine engine, WorkerMsg.RefMsg refMsg) {
        switch (refMsg.ref()) {
            case TcpServerChRef tcpServerChannelRef -> {

            }
            case TcpChRef tcpChannelRef -> {

            }
            case UdpChRef udpChannelRef -> {

            }
        }
    }

    private void handleShutdownMsg(Engine engine, WorkerMsg.ShutdownMsg shutdownMsg) {

    }

    private static NetException cleanupOnFailure(int socket, String message) {
        NetException primary = new NetException(message);
        int r = NET_BINDINGS.closeSocket(socket);
        if (r < 0) {
            int err = -r;
            primary.addSuppressed(new NetException("failed to close socket, err : " + err));
        }
        return primary;
    }

    private static void setNonBlocking(int socket) {
        int r = NET_BINDINGS.setNonBlocking(socket);
        if(r < 0) {
            int err = -r;
            throw cleanupOnFailure(socket, "failed to set socket as non-blocking, err : " + err);
        }
    }

    private static void setOpt(int socket, int level, int opt, int val) {
        int r = NET_BINDINGS.setSockopt(socket, level, opt, val);
        if(r < 0) {
            int err = -r;
            throw cleanupOnFailure(socket, "failed to set socket opt, err : " + err);
        }
    }

    private static void bind(int socket, int type, long addr, int port) {
        int r = NET_BINDINGS.bind(socket, type, addr, port);
        if(r < 0) {
            int err = -r;
            throw cleanupOnFailure(socket, "failed to bind, err : " + err);
        }
    }

    private static void listen(int socket, int backlog) {
        int r = NET_BINDINGS.listen(socket, backlog);
        if(r < 0) {
            int err = -r;
            throw cleanupOnFailure(socket, "failed to listen, err : " + err);
        }
    }
}
