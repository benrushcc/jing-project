package io.jingproject.net;

import io.jingproject.common.BatchQueue;

import java.time.Duration;

public final class TcpChannelRef extends ChannelRef {

    public TcpChannelRef(int slot, BatchQueue<WorkerMsg> queue) {
        super(slot, queue);
    }

    public void write(Object entity) {
        queue.produce(new WorkerMsg.RefMsg(this, WorkerMsg.WRITE, entity, null));
    }

    public void shutdown(Duration duration) {
        queue.produce(new WorkerMsg.RefMsg(this, WorkerMsg.SHUTDOWN, duration, null));
    }

}
