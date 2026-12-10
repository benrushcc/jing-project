package io.jingproject.net;

import io.jingproject.common.MpscQueue;

import java.time.Duration;

public sealed abstract class ChRef permits ChRef.TsRef, ChRef.TcRef, ChRef.URef {
    private static final int SIZE = 4;
    protected final int slot;
    protected final MpscQueue<WTask> queue;
    protected WTask[] pending;
    protected int index;

    protected ChRef(int slot, MpscQueue<WTask> queue) {
        this.slot = slot;
        this.queue = queue;
        this.pending = new WTask[SIZE];
        this.index = 0;
    }

    protected void enqueue(WTask task) {
        pending[index] = task;
        index = Math.incrementExact(index);
    }

    public int slot() {
        return slot;
    }

    public void update(Object oldData, Object newData) {
        enqueue(new WTask.Update(this, oldData, newData));
    }

    public void timeout(Object data, Duration timeout) {
        enqueue(new WTask.Timeout(this, data, timeout));
    }

    public void close() {
        enqueue(new WTask.Close(this));
    }

    public void sync() {
        if (index == 0) {
            return;
        }
        if (index == 1) {
            queue.produce(pending[0]);
        } else {
            queue.produce(pending, index);
        }
        index = 0;
    }

    public static final class TsRef extends ChRef {
        public TsRef(int slot, MpscQueue<WTask> queue) {
            super(slot, queue);
        }
    }

    public static final class URef extends ChRef {
        URef(int slot, MpscQueue<WTask> queue) {
            super(slot, queue);
        }
    }

    public static final class TcRef extends ChRef {

        public TcRef(int slot, MpscQueue<WTask> queue) {
            super(slot, queue);
        }

        public void write(Object entity) {
            enqueue(new WTask.Write(this, entity));
        }

        public void shutdown(Duration duration) {
            enqueue(new WTask.Shutdown(this, duration));
        }

    }
}
