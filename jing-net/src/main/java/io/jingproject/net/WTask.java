package io.jingproject.net;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

public sealed interface WTask {
    record IoReady() implements WTask {
    }

    record IoInitialized(Ch ch) implements WTask {
    }

    record IoAccept(Ch.TsCh ch) implements WTask {
    }

    record IoRecv(Ch.TcCh ch, byte[] data) implements WTask {
    }

    record IoUdp(Ch.UCh ch, byte[] data, Loc remote) implements WTask {
    }

    record IoInterest(Ch ch, int interest) implements WTask {
    }

    record IoClosed(Ch ch) implements WTask {
    }

    record IoErr(Ch ch, int error, Failure.Op op) implements WTask {
    }

    record WorkerTimeout() implements WTask {
    }

    record TsConf(
            Thread thread,
            AtomicReference<Conf.Result<ChRef.TsRef>> result,
            Loc local,
            Map<String, NetOption> options,
            Object[] resources,
            int backlog,
            Class<? extends NetHandler.TsiHandler> inboundHandler,
            Class<? extends NetHandler.TsoHandler> outboundHandler
    ) implements WTask {
    }

    record TcConf(
            Thread thread,
            AtomicReference<Conf.Result<ChRef.TcRef>> result,
            Loc local,
            Map<String, NetOption> options,
            Object[] resources,
            Loc remote,
            Duration connectTimeout,
            List<Class<? extends NetHandler.TiHandler>> inboundHandlers,
            List<Class<? extends NetHandler.ToHandler>> outboundHandlers
    ) implements WTask {
    }

    record UConf(
            Thread thread,
            AtomicReference<Conf.Result<ChRef.URef>> result,
            Loc local,
            Map<String, NetOption> options,
            Object[] resources,
            Loc remote,
            List<Class<? extends NetHandler.UiHandler>> inboundHandlers,
            List<Class<? extends NetHandler.UoHandler>> outboundHandlers
    ) implements WTask {
    }

    record HandlerTimeout(NetHandler<?> handler, Object data) implements WTask {
    }

    record Update(ChRef ref, Class<? extends NetHandler<?>> type, Object oldData, Object newData) implements WTask {
    }

    record Timeout(ChRef ref, Class<? extends NetHandler<?>> type, Object data, Duration timeout) implements WTask {
    }

    record Write(ChRef.TcRef ref, Object data) implements WTask {
    }

    record UdpWrite(ChRef.URef ref, Object data, Loc remote) implements WTask {
    }

    record Shutdown(ChRef.TcRef ref, Duration timeout) implements WTask {
    }

    record Close(ChRef ref) implements WTask {
    }

    record Exit(Duration timeout) implements WTask {
    }
}
