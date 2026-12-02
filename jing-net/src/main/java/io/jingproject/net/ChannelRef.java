package io.jingproject.net;

import io.jingproject.common.BatchQueue;

import java.time.Duration;

public sealed abstract class ChannelRef permits TcpServerChannelRef, TcpChannelRef, UdpChannelRef {
    protected final int slot;
    protected final BatchQueue<WorkerMsg> queue;

    protected ChannelRef(int slot, BatchQueue<WorkerMsg> queue) {
        this.slot = slot;
        this.queue = queue;
    }

    public int slot() {
        return slot;
    }

    protected void update(Object oldData, Object newData) {
        queue.produce(new WorkerMsg.RefMsg(this, WorkerMsg.UPDATE, oldData, newData));
    }

    protected void timeout(Object entity, Duration timeout) {
        queue.produce(new WorkerMsg.RefMsg(this, WorkerMsg.TIMEOUT, entity, timeout));
    }

    protected void close() {
        queue.produce(new WorkerMsg.RefMsg(this, WorkerMsg.CLOSE, null, null));
    }
}
