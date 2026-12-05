package io.jingproject.ffm;

import java.io.Serial;

// exception for FFM (Foreign Function & Memory) related errors.
public final class ForeignException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;
    private final int err;

    public ForeignException(String message) {
        super(message);
        this.err = -1;
    }

    public ForeignException(String message, Throwable throwable) {
        super(message, throwable);
        this.err = -1;
    }

    public ForeignException(String message, int err) {
        super(message + " (err : " + err + ")");
        this.err = err;
    }

    public int err() {
        return err;
    }
}
