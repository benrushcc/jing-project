package io.jingproject.net;

import io.jingproject.common.anno.ProcessorApi;

import java.util.List;
import java.util.Map;

@ProcessorApi
public sealed interface NetHandler<T extends Ch> {
    int ON_FAILURE_MASK = 1;
    int ON_INIT_MASK = 1 << 1;
    int ON_UPDATE_MASK = 1 << 2;
    int ON_TIMEOUT_MASK = 1 << 3;
    int ON_REMOVE_MASK = 1 << 4;

    default void onFailure(List<Failure> failures) {
        throw new UnsupportedOperationException();
    }

    default void onInit(T ch) {
        throw new UnsupportedOperationException();
    }

    default void onUpdate(T ch, Object oldData, Object newData) {
        throw new UnsupportedOperationException();
    }

    default void onTimeout(T ch, Object data) {
        throw new UnsupportedOperationException();
    }

    default void onRemove(T ch) {
        throw new UnsupportedOperationException();
    }

    non-sealed interface TsiHandler extends NetHandler<Ch.TsCh> {

        default Map<String, Object> onChildOptions(Ch.TsCh tsch) {
            throw new UnsupportedOperationException();
        }

        default Map<Class<?>, Object> onChildResources(Ch.TsCh tsch) {
            throw new UnsupportedOperationException();
        }

        List<Class<? extends TiHandler>> onChildInboundHandlers(Ch.TsCh tsch);

        List<Class<? extends ToHandler>> onChildOutboundHandlers(Ch.TsCh tsch);

    }

    non-sealed interface TsoHandler extends NetHandler<Ch.TsCh> {

        default void onClosure(Ch.TsCh channel) {
            throw new UnsupportedOperationException();
        }

    }


    non-sealed interface ToHandler extends NetHandler<Ch.TcCh> {

        default void onMsg(Ch.TcCh channel, Object msg) {
            throw new UnsupportedOperationException();
        }

        default void onClosure(Ch.TcCh channel) {
            throw new UnsupportedOperationException();
        }

    }

    non-sealed interface TiHandler extends NetHandler<Ch.TcCh> {

        default void onReadabilityChanged(Ch.TcCh ch, boolean readable) {
            throw new UnsupportedOperationException();
        }

        default void onWritabilityChanged(Ch.TcCh ch, boolean writable) {
            throw new UnsupportedOperationException();
        }

        default void onMsg(Ch.TcCh ch, Object msg) {
            throw new UnsupportedOperationException();
        }

        default void onClosure(Ch.TcCh ch) {
            throw new UnsupportedOperationException();
        }

    }

    non-sealed interface UiHandler extends NetHandler<Ch.UCh> {

        default void onMsg(Ch.UCh channel, Object msg) {
            throw new UnsupportedOperationException();
        }

        default void onClosure(Ch.UCh channel) {
            throw new UnsupportedOperationException();
        }

    }

    non-sealed interface UoHandler extends NetHandler<Ch.UCh> {

        default void onMsg(Ch.UCh channel, Object msg) {
            throw new UnsupportedOperationException();
        }

        default void onClosure(Ch.UCh channel) {
            throw new UnsupportedOperationException();
        }

    }
}
