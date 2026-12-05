package io.jingproject.net;

import io.jingproject.common.MpscQueue;

import java.time.Duration;

public final class TcpChRef extends ChRef {

    public TcpChRef(int slot, MpscQueue<WorkerMsg> queue) {
        super(slot, queue);
    }

    public void write(Object entity) {
        queue.produce(new WorkerMsg.RefMsg(this, WorkerMsg.WRITE, entity, null));
    }

    public void shutdown(Duration duration) {
        queue.produce(new WorkerMsg.RefMsg(this, WorkerMsg.SHUTDOWN, duration, null));
    }

}
