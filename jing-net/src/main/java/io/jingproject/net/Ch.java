package io.jingproject.net;

import java.time.Duration;
import java.util.Map;

public abstract class Ch {
    private final Worker.Engine engine;
    private final int socket;
    private final int slot;
    private final Map<String, NetOption> options;
    private final Object[] resources;
    private DataNode dataRoot;
    private boolean closeRequested;

    Ch(Worker.Engine engine, int socket, int slot, Map<String, NetOption> options, Object[] resources) {
        this.engine = engine;
        this.socket = socket;
        this.slot = slot;
        this.options = options;
        this.resources = resources;
    }

    // returns the handler-local data stored for the given type, or null when no data was stored.
    public final <T> T data(Class<T> clazz) {
        DataNode current = dataRoot;
        while (current != null) {
            if (current.clazz == clazz) {
                return clazz.cast(current.data);
            }
            current = current.next;
        }
        return null;
    }

    // stores handler-local data only when no data of the same type has been stored yet.
    public final <T> boolean setData(Class<T> clazz, T data) {
        DataNode current = dataRoot;
        while (current != null) {
            if (current.clazz == clazz) {
                return false;
            }
            current = current.next;
        }
        DataNode node = new DataNode(clazz, data);
        node.next = dataRoot;
        dataRoot = node;
        return true;
    }

    // requests that the channel close after the current propagation step; no onClosure is raised for this path.
    public final void close() {
        closeRequested = true;
    }

    // returns the raw socket for handler io; the framework still owns accept, inbound recv, and shutdown.
    public final int socket() {
        return socket;
    }

    final int slot() {
        return slot;
    }

    final Map<String, NetOption> options() {
        return options;
    }

    final Object[] resources() {
        return resources;
    }

    // forwards handler timeout registration to the owning worker; handlers use NetHandler.timeout.
    final void timeout(NetHandler<?> handler, Object data, Duration timeout) {
        engine.timeout(handler, data, timeout);
    }

    final boolean takeClose() {
        boolean requested = closeRequested;
        closeRequested = false;
        return requested;
    }

    private static final class DataNode {
        private final Class<?> clazz;
        private final Object data;
        private DataNode next;

        DataNode(Class<?> clazz, Object data) {
            this.clazz = clazz;
            this.data = data;
        }
    }

    public static final class TsCh extends Ch {
        private final ChRef.TsRef ref;
        private NetHandler.TsiHandler inboundHandler;
        private int inboundMask;
        private NetHandler.TsoHandler outboundHandler;
        private int outboundMask;

        TsCh(Worker.Engine engine, int socket, int slot, ChRef.TsRef ref, Map<String, NetOption> options,
             Object[] resources) {
            super(engine, socket, slot, options, resources);
            this.ref = ref;
        }

        public ChRef.TsRef ref() {
            return ref;
        }

        // returns the single inbound handler, or null when no inbound handler was configured.
        final NetHandler.TsiHandler inboundHandler() {
            return inboundHandler;
        }

        final int inboundMask() {
            return inboundMask;
        }

        // returns the single outbound handler, or null when no outbound handler was configured.
        final NetHandler.TsoHandler outboundHandler() {
            return outboundHandler;
        }

        final int outboundMask() {
            return outboundMask;
        }

        final void inboundHandler(NetHandler.TsiHandler handler, int mask) {
            inboundHandler = handler;
            inboundMask = mask;
        }

        final void outboundHandler(NetHandler.TsoHandler handler, int mask) {
            outboundHandler = handler;
            outboundMask = mask;
        }
    }

    public static final class TcCh extends Ch {
        private static final int READ_ON = 1;
        private static final int READ_OFF = 1 << 1;
        private static final int WRITE_ON = 1 << 2;
        private static final int WRITE_OFF = 1 << 3;
        private static final int BROADCAST = 1;
        private static final int MESSAGE = 1 << 1;
        private final ChRef.TcRef ref;
        private final TsCh serverCh;
        private final NetHandler.TiHandler[] inboundHandlers;
        private final int[] inboundMasks;
        private final NetHandler.ToHandler[] outboundHandlers;
        private final int[] outboundMasks;
        private int propagationHints;
        private Object message;
        private int interestHints;
        private boolean shutdown;

        TcCh(Worker.Engine engine, int socket, int slot, ChRef.TcRef ref, TsCh serverCh,
             Map<String, NetOption> options, Object[] resources, int inboundCount, int outboundCount) {
            super(engine, socket, slot, options, resources);
            this.ref = ref;
            this.serverCh = serverCh;
            this.inboundHandlers = new NetHandler.TiHandler[inboundCount];
            this.inboundMasks = new int[inboundCount];
            this.outboundHandlers = new NetHandler.ToHandler[outboundCount];
            this.outboundMasks = new int[outboundCount];
        }

        public ChRef.TcRef ref() {
            return ref;
        }

        // returns the tcp server channel that accepted this connection, or null for a connected client.
        public final TsCh serverCh() {
            return serverCh;
        }

        // returns whether the tcp write side was shut down; the read side remains active until peer close or timeout.
        public final boolean isShutdown() {
            return shutdown;
        }

        // requests readable interest for the next registration compare; the initial registration is already readable.
        public final void subscribeRead() {
            interestHints = (interestHints & ~READ_OFF) | READ_ON;
        }

        // requests that readable interest be removed at the next registration compare.
        public final void unsubscribeRead() {
            interestHints = (interestHints & ~READ_ON) | READ_OFF;
        }

        // requests writable interest for the next registration compare.
        public final void subscribeWrite() {
            interestHints = (interestHints & ~WRITE_OFF) | WRITE_ON;
        }

        // requests that writable interest be removed at the next registration compare.
        public final void unsubscribeWrite() {
            interestHints = (interestHints & ~WRITE_ON) | WRITE_OFF;
        }

        // continues an optional handler chain; fixed lifecycle and closure callbacks ignore this hint.
        public final void broadcast() {
            propagationHints |= BROADCAST;
        }

        // continues an optional handler chain and replaces the message for following onMsg handlers;
        // null is a valid message.
        public final void broadcast(Object message) {
            this.message = message;
            propagationHints |= BROADCAST | MESSAGE;
        }

        // marks the tcp write side as shut down before the worker calls native shutdown.
        final void markShutdown() {
            shutdown = true;
        }

        final NetHandler.TiHandler[] inboundHandlers() {
            return inboundHandlers;
        }

        final int[] inboundMasks() {
            return inboundMasks;
        }

        final NetHandler.ToHandler[] outboundHandlers() {
            return outboundHandlers;
        }

        final int[] outboundMasks() {
            return outboundMasks;
        }

        final void clearPropagation() {
            propagationHints &= ~(BROADCAST | MESSAGE);
            message = null;
        }

        final boolean broadcastRequested() {
            return (propagationHints & BROADCAST) != 0;
        }

        final boolean messageChanged() {
            return (propagationHints & MESSAGE) != 0;
        }

        final Object pendingMessage() {
            return message;
        }

        // applies pending interest hints to the current mux mask; each hint is consumed once.
        final int resolveInterest(int currentInterest) {
            int hints = interestHints;
            interestHints = 0;
            if ((hints & READ_ON) != 0) {
                currentInterest |= Mux.READABLE;
            }
            if ((hints & READ_OFF) != 0) {
                currentInterest &= ~Mux.READABLE;
            }
            if ((hints & WRITE_ON) != 0) {
                currentInterest |= Mux.WRITABLE;
            }
            if ((hints & WRITE_OFF) != 0) {
                currentInterest &= ~Mux.WRITABLE;
            }
            return currentInterest;
        }
    }

    public static final class UCh extends Ch {
        private static final int READ_ON = 1;
        private static final int READ_OFF = 1 << 1;
        private static final int WRITE_ON = 1 << 2;
        private static final int WRITE_OFF = 1 << 3;
        private static final int BROADCAST = 1;
        private static final int MESSAGE = 1 << 1;
        private final ChRef.URef ref;
        private final NetHandler.UiHandler[] inboundHandlers;
        private final int[] inboundMasks;
        private final NetHandler.UoHandler[] outboundHandlers;
        private final int[] outboundMasks;
        private int propagationHints;
        private Object message;
        private int interestHints;

        UCh(Worker.Engine engine, int socket, int slot, ChRef.URef ref, Map<String, NetOption> options,
            Object[] resources, int inboundCount, int outboundCount) {
            super(engine, socket, slot, options, resources);
            this.ref = ref;
            this.inboundHandlers = new NetHandler.UiHandler[inboundCount];
            this.inboundMasks = new int[inboundCount];
            this.outboundHandlers = new NetHandler.UoHandler[outboundCount];
            this.outboundMasks = new int[outboundCount];
        }

        public ChRef.URef ref() {
            return ref;
        }

        // requests readable interest for the next registration compare; the initial registration is already readable.
        public final void subscribeRead() {
            interestHints = (interestHints & ~READ_OFF) | READ_ON;
        }

        // requests that readable interest be removed at the next registration compare.
        public final void unsubscribeRead() {
            interestHints = (interestHints & ~READ_ON) | READ_OFF;
        }

        // requests writable interest for the next registration compare.
        public final void subscribeWrite() {
            interestHints = (interestHints & ~WRITE_OFF) | WRITE_ON;
        }

        // requests that writable interest be removed at the next registration compare.
        public final void unsubscribeWrite() {
            interestHints = (interestHints & ~WRITE_ON) | WRITE_OFF;
        }

        // continues an optional handler chain; fixed lifecycle and closure callbacks ignore this hint.
        public final void broadcast() {
            propagationHints |= BROADCAST;
        }

        // continues an optional handler chain and replaces the message for following onMsg handlers;
        // null is a valid message.
        public final void broadcast(Object message) {
            this.message = message;
            propagationHints |= BROADCAST | MESSAGE;
        }

        final NetHandler.UiHandler[] inboundHandlers() {
            return inboundHandlers;
        }

        final int[] inboundMasks() {
            return inboundMasks;
        }

        final NetHandler.UoHandler[] outboundHandlers() {
            return outboundHandlers;
        }

        final int[] outboundMasks() {
            return outboundMasks;
        }

        final void clearPropagation() {
            propagationHints &= ~(BROADCAST | MESSAGE);
            message = null;
        }

        final boolean broadcastRequested() {
            return (propagationHints & BROADCAST) != 0;
        }

        final boolean messageChanged() {
            return (propagationHints & MESSAGE) != 0;
        }

        final Object pendingMessage() {
            return message;
        }

        // applies pending interest hints to the current mux mask; each hint is consumed once.
        final int resolveInterest(int currentInterest) {
            int hints = interestHints;
            interestHints = 0;
            if ((hints & READ_ON) != 0) {
                currentInterest |= Mux.READABLE;
            }
            if ((hints & READ_OFF) != 0) {
                currentInterest &= ~Mux.READABLE;
            }
            if ((hints & WRITE_ON) != 0) {
                currentInterest |= Mux.WRITABLE;
            }
            if ((hints & WRITE_OFF) != 0) {
                currentInterest &= ~Mux.WRITABLE;
            }
            return currentInterest;
        }
    }
}
