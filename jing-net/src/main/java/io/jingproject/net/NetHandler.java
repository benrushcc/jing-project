package io.jingproject.net;

import io.jingproject.common.anno.ProcessorApi;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@ProcessorApi
public abstract sealed class NetHandler<C extends Ch> permits NetHandler.TsiHandler, NetHandler.TsoHandler,
        NetHandler.TiHandler, NetHandler.ToHandler, NetHandler.UiHandler, NetHandler.UoHandler {
    public static final int ON_INIT_MASK = 1 << 1;
    public static final int ON_UPDATE_MASK = 1 << 2;
    public static final int ON_TIMEOUT_MASK = 1 << 3;
    public static final int ON_CHILD_OPTIONS_MASK = 1 << 4;
    public static final int ON_CHILD_RESOURCES_MASK = 1 << 5;
    public static final int ON_CHILD_INBOUND_HANDLERS_MASK = 1 << 6;
    public static final int ON_CHILD_OUTBOUND_HANDLERS_MASK = 1 << 7;
    public static final int ON_READABILITY_CHANGED_MASK = 1 << 8;
    public static final int ON_WRITABILITY_CHANGED_MASK = 1 << 9;
    public static final int ON_MSG_MASK = 1 << 10;
    public static final int ON_CLOSURE_MASK = 1 << 11;
    public static final int ON_REMOVE_MASK = 1 << 12;

    private final C ch;

    protected NetHandler(C ch) {
        this.ch = ch;
    }

    // returns the channel bound to this handler for its whole lifetime.
    public final C ch() {
        return ch;
    }

    // schedules a handler timeout; an active handler that implements onTimeout receives it, and it is not cancellable.
    public final void timeout(Object data, Duration timeout) {
        ch.timeout(this, data, timeout);
    }

    // called when the channel is ready; init runs inbound order then outbound order without broadcast.
    public void onInit() {
        throw new UnsupportedOperationException();
    }

    // called only for a handler selected by its type; update is never propagated along the chain.
    public void onUpdate(Object oldData, Object newData) {
        throw new UnsupportedOperationException();
    }

    // called only for the handler that registered this timeout; timeout is never propagated along the chain.
    public void onTimeout(Object data) {
        throw new UnsupportedOperationException();
    }

    // called for an initialized handler when its channel is unloaded; only init handlers can be removed.
    public void onRemove() {
        throw new UnsupportedOperationException();
    }

    public abstract static non-sealed class TsiHandler extends NetHandler<Ch.TsCh> {
        protected TsiHandler(Ch.TsCh ch) {
            super(ch);
        }

        // returns child socket options; the returned map is used directly without a copy.
        public Map<String, NetOption> onChildOptions() {
            throw new UnsupportedOperationException();
        }

        // returns the child resources as an object array; values must be identity objects and must not repeat.
        public Object[] onChildResources() {
            throw new UnsupportedOperationException();
        }

        // returns child inbound handler types in invocation order; duplicate types are rejected.
        public abstract List<Class<? extends TiHandler>> onChildInboundHandlers();

        // returns child outbound handler types in invocation order; duplicate types are rejected.
        public abstract List<Class<? extends ToHandler>> onChildOutboundHandlers();
    }

    public abstract static non-sealed class TsoHandler extends NetHandler<Ch.TsCh> {
        protected TsoHandler(Ch.TsCh ch) {
            super(ch);
        }

        // called only for a ref.close request and only along the outbound server chain; no broadcast is required.
        public void onClosure() {
            throw new UnsupportedOperationException();
        }
    }

    public abstract static non-sealed class ToHandler extends NetHandler<Ch.TcCh> {
        protected ToHandler(Ch.TcCh ch) {
            super(ch);
        }

        // optional outbound chain callback; call ch.broadcast to continue and ch.broadcast(message) to replace data.
        public void onMsg(Object msg) {
            throw new UnsupportedOperationException();
        }

        // called only for a ref.close request and in outbound chain order; no broadcast is required.
        public void onClosure() {
            throw new UnsupportedOperationException();
        }
    }

    public abstract static non-sealed class TiHandler extends NetHandler<Ch.TcCh> {
        protected TiHandler(Ch.TcCh ch) {
            super(ch);
        }

        // reports the applied readable registration state; this optional chain requires broadcast.
        public void onReadabilityChanged(boolean readable) {
            throw new UnsupportedOperationException();
        }

        // reports the applied writable registration state; this optional chain requires broadcast.
        public void onWritabilityChanged(boolean writable) {
            throw new UnsupportedOperationException();
        }

        // optional inbound chain callback; call ch.broadcast to continue and ch.broadcast(message) to replace data.
        public void onMsg(Object msg) {
            throw new UnsupportedOperationException();
        }
    }

    public abstract static non-sealed class UiHandler extends NetHandler<Ch.UCh> {
        protected UiHandler(Ch.UCh ch) {
            super(ch);
        }

        // reports the applied readable registration state; this optional chain requires broadcast.
        public void onReadabilityChanged(boolean readable) {
            throw new UnsupportedOperationException();
        }

        // reports the applied writable registration state; this optional chain requires broadcast.
        public void onWritabilityChanged(boolean writable) {
            throw new UnsupportedOperationException();
        }

        // optional inbound chain callback; call ch.broadcast to continue and ch.broadcast(message) to replace data.
        public void onMsg(Object msg, Loc remote) {
            throw new UnsupportedOperationException();
        }
    }

    public abstract static non-sealed class UoHandler extends NetHandler<Ch.UCh> {
        protected UoHandler(Ch.UCh ch) {
            super(ch);
        }

        // optional outbound chain callback; call ch.broadcast to continue and ch.broadcast(message) to replace data.
        public void onMsg(Object msg, Loc remote) {
            throw new UnsupportedOperationException();
        }

        // called only for a ref.close request in outbound chain order; no broadcast is required.
        public void onClosure() {
            throw new UnsupportedOperationException();
        }
    }
}
