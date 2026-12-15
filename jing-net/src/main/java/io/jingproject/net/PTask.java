package io.jingproject.net;

import java.time.Duration;

public sealed interface PTask {
    record TsConf(int socket, int slot, Ch.TsCh ch) implements PTask {
    }

    record TcConf(int socket, int slot, Ch.TcCh ch, boolean connecting, Duration connectTimeout) implements PTask {
    }

    record UConf(int socket, int slot, Ch.UCh ch) implements PTask {
    }

    record Child(int socket, int slot, Ch.TcCh ch) implements PTask {
    }

    record Interest(int slot, Ch ch, int interest) implements PTask {
    }

    record ShutdownTimeout(Ch.TcCh ch, Duration timeout) implements PTask {
    }

    record Close(int slot, Ch ch) implements PTask {
    }

    record HandlerTimeout(NetHandler<?> handler, Object data, Duration timeout) implements PTask {
    }

    record WorkerTimeout(Duration timeout) implements PTask {
    }

    record Stop() implements PTask {
    }
}
