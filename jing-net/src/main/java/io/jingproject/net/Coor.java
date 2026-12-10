package io.jingproject.net;

import io.jingproject.common.ConfigurationFactory;
import io.jingproject.common.LifeCycle;
import io.jingproject.common.MpscQueue;
import io.jingproject.common.anno.Fragile;

import java.time.Duration;

@Fragile
public final class Coor implements LifeCycle {
    private static final int WORKER_QUEUE_SIZE = ConfigurationFactory.confAsInt("jing.net.worker.queuesize", 1024);
    private static final String WORKER_THREAD_NAME_PREFIX = ConfigurationFactory.conf("jing.net.worker.prefix", "jing-worker-");
    private static final long SHUTDOWN_TIMEOUT = ConfigurationFactory.confAsLong("jing.net.shutdowntimeout", 30000L);
    private final Node[] nodes;

    public Coor(int size) {
        this.nodes = new Node[size];
        for(int i = 0; i < size; i++) {
            MpscQueue<WTask> queue = new MpscQueue<>(WORKER_QUEUE_SIZE);
            Slots slots = new Slots();
            Worker worker = new Worker(queue, slots, i);
            Thread workerThread = Thread.ofPlatform().name(WORKER_THREAD_NAME_PREFIX, i).unstarted(worker);
            nodes[i] = new Node(queue, slots, workerThread);
        }
    }

    public int size() {
        return nodes.length;
    }

    public MpscQueue<WTask> queue(int seq) {
        return nodes[seq].queue();
    }

    public int newSlot(int seq) {
        return nodes[seq].slots().nextSlot();
    }

    @Override
    public void start() {
        for (Node node : nodes) {
            node.wThread().start();
        }
    }

    @Override
    public void stop() {
        for (Node node : nodes) {
            node.queue().produce(new WTask.Exit(Duration.ofMillis(SHUTDOWN_TIMEOUT)));
        }
        for (Node node : nodes) {
            try {
                node.wThread().join();
            } catch (InterruptedException e) {
                throw new NetException("thread interrupted while shutting down");
            }
        }
    }

    private record Node(
            MpscQueue<WTask> queue,
            Slots slots,
            Thread wThread
    ) {
    }
}
