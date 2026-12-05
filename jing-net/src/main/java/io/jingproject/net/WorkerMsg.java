package io.jingproject.net;

import java.time.Duration;
import java.util.List;
import java.util.Map;

public sealed interface WorkerMsg {

    int UPDATE = 0;
    int WRITE = 1;
    int TIMEOUT = 2;
    int SHUTDOWN = 3;
    int CLOSE = 4;

    record ConfigureMsg(
        ChRef ref,
        Loc local,
        int backlog,
        Loc remote,
        Map<String, NetOption> options,
        List<Object> resources,
        List<Class<?>> inboundHandlers,
        List<Class<?>> outboundHandlers
    ) implements WorkerMsg {

    }

    record RefMsg(
            ChRef ref,
            int type,
            Object val1,
            Object val2
    ) implements WorkerMsg {

    }

    record ShutdownMsg(
            Duration duration
    ) implements WorkerMsg {

    }
}
