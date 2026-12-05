package io.jingproject.net;

import io.jingproject.common.MpscQueue;

import java.time.Duration;

public sealed abstract class ChRef permits TcpServerChRef, TcpChRef, UdpChRef {
    protected final int slot;
    protected final MpscQueue<WorkerMsg> queue;

    protected ChRef(int slot, MpscQueue<WorkerMsg> queue) {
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
