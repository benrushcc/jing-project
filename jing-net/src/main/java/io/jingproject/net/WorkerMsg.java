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
        ChannelRef ref,
        Loc local,
        Loc remote,
        Map<String, NetOption> options,
        List<Object> resources,
        List<Class<?>> inboundHandlers,
        List<Class<?>> outboundHandlers
    ) implements WorkerMsg {
        public ConfigureMsg {

        }
    }

    record RefMsg(
            ChannelRef ref,
            int type,
            Object val1,
            Object val2
    ) implements WorkerMsg {
        public RefMsg {

        }
    }

    record ShutdownMsg(
            Duration duration
    ) implements WorkerMsg {
        public ShutdownMsg {
            if(duration == null) {
                throw new NetException("shutdown duration cannot be null");
            }
        }
    }
}
