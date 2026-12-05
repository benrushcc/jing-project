package io.jingproject.net;

public interface Handler<T extends Ch, F extends Failure> {
    int ON_FAILURE_MASK = 1;
    int ON_INIT_MASK = 1 << 1;
    int ON_UPDATE_MASK = 1 << 2;
    int ON_REMOVE_MASK = 1 << 3;

    default void onFailure(F failure) {
        throw new UnsupportedOperationException();
    }

    default void onInit(T ch) {
        throw new UnsupportedOperationException();
    }

    default void onUpdate(T ch, Object oldData, Object newData) {
        throw new UnsupportedOperationException();
    }

    default void onRemove(T ch) {
        throw new UnsupportedOperationException();
    }
}
