package io.jingproject.net;

public interface NetHandler {
    int ON_FAILURE_MASK = 1;

    default void onFailure(Throwable throwable) {
        throw new UnsupportedOperationException();
    }
}
