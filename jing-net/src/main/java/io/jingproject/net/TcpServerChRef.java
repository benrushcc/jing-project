package io.jingproject.net;

import io.jingproject.common.MpscQueue;

public final class TcpServerChRef extends ChRef {
    public TcpServerChRef(int slot, MpscQueue<WorkerMsg> queue) {
        super(slot, queue);
    }
}
