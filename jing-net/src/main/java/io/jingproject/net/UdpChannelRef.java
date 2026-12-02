package io.jingproject.net;

import io.jingproject.common.BatchQueue;

public final class UdpChannelRef extends ChannelRef {
    UdpChannelRef(int slot, BatchQueue<WorkerMsg> queue) {
        super(slot, queue);
    }
}
