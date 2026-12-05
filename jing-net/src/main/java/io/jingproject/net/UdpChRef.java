package io.jingproject.net;

import io.jingproject.common.MpscQueue;

public final class UdpChRef extends ChRef {
    UdpChRef(int slot, MpscQueue<WorkerMsg> queue) {
        super(slot, queue);
    }
}
