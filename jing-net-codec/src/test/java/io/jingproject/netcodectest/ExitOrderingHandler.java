package io.jingproject.netcodectest;

import io.jingproject.net.Ch;
import io.jingproject.net.ChRef;
import io.jingproject.net.Conf;
import io.jingproject.net.Loc;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerable;
import io.jingproject.net.NetOps;
import io.jingproject.net.WTask;
import io.jingproject.common.MpscQueue;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

@NetHandlerable
public final class ExitOrderingHandler extends NetHandler.TsiHandler {
    private static final AtomicReference<AtomicReference<Conf.Result<ChRef.TsRef>>> BEFORE =
            new AtomicReference<>();
    private static final AtomicReference<AtomicReference<Conf.Result<ChRef.TsRef>>> AFTER =
            new AtomicReference<>();
    private static final Thread WAITER = new Thread();

    public ExitOrderingHandler(Ch.TsCh ch) {
        super(ch);
    }

    public static void prepare(AtomicReference<Conf.Result<ChRef.TsRef>> before,
                               AtomicReference<Conf.Result<ChRef.TsRef>> after) {
        BEFORE.set(before);
        AFTER.set(after);
    }

    @Override
    public void onInit() {
        Loc local = new Loc(NetOps.afInetCode(), "127.0.0.1", 0);
        MpscQueue<WTask> queue = ch().ref().queue();
        queue.produce(new WTask.TsConf(WAITER, BEFORE.get(), local, Map.of(), new Object[0], 0, null, null));
        queue.produce(new WTask.Exit(Duration.ofSeconds(5)));
        queue.produce(new WTask.TsConf(WAITER, AFTER.get(), local, Map.of(), new Object[0], 0, null, null));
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
