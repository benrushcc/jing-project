package io.jingproject.net;

import java.io.Serial;

public final class NetError extends Error {
    @Serial
    private static final long serialVersionUID = 1L;

    public NetError(String message) {
        super(message);
    }

    public NetError(String message, Throwable cause) {
        super(message, cause);
    }
}
