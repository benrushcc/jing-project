package io.jingproject.net;

import io.jingproject.common.MpscQueue;
import io.jingproject.common.LifeCycle;

import java.util.List;
import java.util.stream.IntStream;

public final class Coor implements LifeCycle {
    private final NetConfig config;
    private final List<Entry> entries;

    private record Entry(
            MpscQueue<WorkerMsg> queue,
            Slots slots,
            Thread workerThread
    ) {
    }

    public Coor() {
        this(NetConfig.create());
    }

    public Coor(NetConfig config) {
        this.config = config;
        this.entries = IntStream.range(0, config.threadPairs()).mapToObj(i -> {
            MpscQueue<WorkerMsg> queue = new MpscQueue<>(config.workerQueueSize());
            Slots slots = new Slots();
            Worker worker = new Worker(config, queue, slots, i);
            Thread workerThread = Thread.ofPlatform().name(config.workerThreadNamePrefix(), i).unstarted(worker);
            return new Entry(queue, slots, workerThread);
        }).toList();
    }

    public NetConfig config() {
        return config;
    }

    public MpscQueue<WorkerMsg> queue(int seq) {
        return entries.get(seq).queue();
    }

    public int newSlot(int seq) {
        return entries.get(seq).slots().nextSlot();
    }

    @Override
    public void start() {
        for (Entry entry : entries) {
            entry.workerThread().start();
        }
    }

    @Override
    public void stop() {
        for (Entry entry : entries) {
            entry.queue().produce(new WorkerMsg.ShutdownMsg(config.shutdownTimeout()));
        }
        for (Entry entry : entries) {
            try {
                entry.workerThread().join();
            } catch (InterruptedException e) {
                throw new NetException("thread interrupted while shutting down");
            }
        }
    }
}
