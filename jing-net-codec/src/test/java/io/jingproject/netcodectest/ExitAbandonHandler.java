package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.ChRef;
import io.jingproject.net.Conf;
import io.jingproject.net.Loc;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;
import io.jingproject.net.WTask;
import io.jingproject.common.MpscQueue;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@NetHandlerable
public final class ExitAbandonHandler extends NetHandler.TsiHandler {
    private static final AtomicReference<Loc> REMOTE = new AtomicReference<>();
    private static final AtomicReference<AtomicReference<Conf.Result<ChRef.TcRef>>> RESULT =
            new AtomicReference<>();
    private static final AtomicReference<CountDownLatch> ENQUEUED = new AtomicReference<>();
    private static final Thread WAITER = new Thread();

    public ExitAbandonHandler(Ch.TsCh ch) {
        super(ch);
    }

    public static void prepare(Loc remote, AtomicReference<Conf.Result<ChRef.TcRef>> result) {
        REMOTE.set(remote);
        RESULT.set(result);
        ENQUEUED.set(new CountDownLatch(1));
    }

    public static boolean awaitEnqueued(long timeout, TimeUnit unit) throws InterruptedException {
        return ENQUEUED.get().await(timeout, unit);
    }

    @Override
    public void onInit() {
        MpscQueue<WTask> queue = ch().ref().queue();
        queue.produce(new WTask.TcConf(WAITER, RESULT.get(), null, Map.of(), new Object[0], REMOTE.get(),
                Duration.ofSeconds(30), null, null));
        queue.produce(new WTask.Exit(Duration.ZERO));
        ENQUEUED.get().countDown();
    }

    @Override
    public List<Class<? extends NetHandler.TiHandler>> onChildInboundHandlers() {
        return List.of();
    }

    @Override
    public List<Class<? extends NetHandler.ToHandler>> onChildOutboundHandlers() {
        return List.of();
    }
}
