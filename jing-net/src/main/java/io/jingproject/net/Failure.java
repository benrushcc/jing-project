package io.jingproject.net;

public abstract class Failure {
    protected final int err;

    protected Failure(int err) {
        this.err = err;
    }
}
