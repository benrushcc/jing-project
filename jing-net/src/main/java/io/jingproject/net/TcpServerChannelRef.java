package io.jingproject.net;

import io.jingproject.common.BatchQueue;

public final class TcpServerChannelRef extends ChannelRef {
    public TcpServerChannelRef(int slot, BatchQueue<WorkerMsg> queue) {
        super(slot, queue);
    }
}
