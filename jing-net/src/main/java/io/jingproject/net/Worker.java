package io.jingproject.net;

import io.jingproject.common.BatchQueue;
import io.jingproject.common.Os;
import io.jingproject.common.log.Logger;
import io.jingproject.common.log.LoggerFactory;

import java.util.List;
import java.util.Map;

public final class Worker implements Runnable {
    private static final Logger log = LoggerFactory.getLogger(Worker.class);
    private static final String WAKER_TYPE = System.getProperty("jing.net.waker", "");

    private final NetConfig config;
    private final BatchQueue<WorkerMsg> queue;
    private final Slots slots;
    private final int seq;

    public Worker(NetConfig config, BatchQueue<WorkerMsg> queue, Slots slots, int seq) {
        this.config = config;
        this.queue = queue;
        this.slots = slots;
        this.seq = seq;
    }

    private static void logSwallowed(String action, Throwable throwable) {
        log.error("exception swallowed while invoking [" + action + "], cause : " + throwable.getMessage(), throwable);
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

        protected abstract void fail(Throwable throwable);
    }

    private static final class TcpServerNode extends Node {
        private final TcpServerChannelRef ref;
        private final int inboundMask;
        private final TcpServerInboundHandler inboundHandler;
        private final int outboundMask;
        private final TcpServerOutboundHandler outboundHandler;

        public TcpServerNode(WorkerMsg.ConfigureMsg configureMsg) {
            super(configureMsg);
            this.ref = (TcpServerChannelRef) configureMsg.ref();
            NetHandlerFacade inboundFacade = NetHandlers.siFacade(configureMsg.inboundHandlers().getFirst());
            this.inboundMask = inboundFacade.mask();
            this.inboundHandler = (TcpServerInboundHandler) inboundFacade.newHandler();
            NetHandlerFacade outboundFacade = NetHandlers.soFacade(configureMsg.inboundHandlers().getFirst());
            this.outboundMask = outboundFacade.mask();
            this.outboundHandler = (TcpServerOutboundHandler) outboundFacade.newHandler();
        }

        @Override
        protected void fail(Throwable throwable) {
            if((inboundMask & TcpServerInboundHandler.ON_FAILURE_MASK) != 0) {
                try {
                    inboundHandler.onFailure(throwable);
                } catch (RuntimeException e) {
                    logSwallowed("tcp server inbound handler onFailure()", e);
                }
            }
            if((outboundMask & TcpServerInboundHandler.ON_FAILURE_MASK) != 0) {
                try {
                    outboundHandler.onFailure(throwable);
                } catch (RuntimeException e) {
                    logSwallowed("tcp server outbound handler onFailure()", e);
                }
            }
        }
    }

    private static final class TcpNode extends Node {
        private final TcpChannelRef ref;
        private final Loc remote;
        private final List<MaskedInboundHandler> inboundHandlers;
        private final List<MaskedOutboundHandler> outboundHandlers;

        record MaskedInboundHandler(int mask, TcpInboundHandler tcpInboundHandler) {

        }

        record MaskedOutboundHandler(int mask, TcpOutboundHandler tcpOutboundHandler) {

        }

        public TcpNode(WorkerMsg.ConfigureMsg configureMsg) {
            super(configureMsg);
            this.ref = (TcpChannelRef) configureMsg.ref();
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

        @Override
        protected void fail(Throwable throwable) {
            for (MaskedInboundHandler m : inboundHandlers) {
                if((m.mask() & TcpInboundHandler.ON_FAILURE_MASK) != 0) {
                    try {
                        m.tcpInboundHandler().onFailure(throwable);
                    } catch (RuntimeException e) {
                        logSwallowed("tcp inbound handler onFailure()", e);
                    }
                }
            }
            for (MaskedOutboundHandler m : outboundHandlers) {
                if((m.mask() & TcpOutboundHandler.ON_FAILURE_MASK) != 0) {
                    try {
                        m.tcpOutboundHandler().onFailure(throwable);
                    } catch (RuntimeException e) {
                        logSwallowed("tcp outbound handler onFailure()", e);
                    }
                }
            }
        }
    }

    private static final class UdpNode extends Node {
        private final UdpChannelRef ref;

        public UdpNode(WorkerMsg.ConfigureMsg configureMsg) {
            super(configureMsg);
            this.ref = (UdpChannelRef) configureMsg.ref();
        }

        @Override
        protected void fail(Throwable throwable) {

        }
    }

    private static final class Engine implements AutoCloseable {
        private static final int SIZE = 64;
        private final Waker waker;
        private final Pub pub;
        private final PollerMsg[] pollerMsgs;
        private final WorkerMsg[] workerMsgs;
        private final Thread pollerThread;
        private Node[] entries = new Node[SIZE];
        private int pollerIndex;
        private int state;

        Engine(NetConfig config, int seq) {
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
        }
    }

    private void handleConfigureMsg(Engine engine, WorkerMsg.ConfigureMsg configureMsg) {
        switch (configureMsg.ref()) {
            case TcpServerChannelRef tcpServerChannelRef -> handleTcpServerConfigureMsg(engine, tcpServerChannelRef, configureMsg);
            case TcpChannelRef tcpChannelRef -> handleTcpConfigureMsg(engine, tcpChannelRef, configureMsg);
            case UdpChannelRef udpChannelRef -> handleUdpConfigureMsg(engine, udpChannelRef, configureMsg);
        }
    }

    private void handleTcpServerConfigureMsg(Engine engine, TcpServerChannelRef tcpServerChannelRef, WorkerMsg.ConfigureMsg configureMsg) {

    }

    private void handleTcpConfigureMsg(Engine engine, TcpChannelRef tcpChannelRef, WorkerMsg.ConfigureMsg configureMsg) {
    }

    private void handleUdpConfigureMsg(Engine engine, UdpChannelRef udpChannelRef, WorkerMsg.ConfigureMsg configureMsg) {
    }

    private void handleRefMsg(Engine engine, WorkerMsg.RefMsg refMsg) {
        switch (refMsg.ref()) {
            case TcpServerChannelRef tcpServerChannelRef -> {

            }
            case TcpChannelRef tcpChannelRef -> {

            }
            case UdpChannelRef udpChannelRef -> {

            }
        }
    }

    private void handleShutdownMsg(Engine engine, WorkerMsg.ShutdownMsg shutdownMsg) {

    }
}
