package io.jingproject.net;

import io.jingproject.bindings.alloc.Allocator;
import io.jingproject.common.ConfigurationFactory;
import io.jingproject.common.MpscQueue;
import io.jingproject.common.Utils;

import java.lang.foreign.MemorySegment;

public final class Poller implements Runnable, AutoCloseable {
    private static final int SIZE = 64;
    private static final int TCP_SERVER_TYPE = 0;
    private static final int TCP_TYPE = 1;
    private static final int UDP_TYPE = 2;
    private static final int MAX_EVENTS = ConfigurationFactory.confAsInt("jing.net.poller.maxevents", 1024);
    private static final int RCV_SIZE = ConfigurationFactory.confAsInt("jing.net.poller.rcvsize", 65536);
    private static final int RCVF_SIZE = ConfigurationFactory.confAsInt("jing.net.poller.rcvfsize", 32768);
    private final MpscQueue<WTask> queue;
    private final Slots slots;
    private final Sub sub;
    private final PTask[] pTasks;
    private final Mux mux;
    private final Allocator allocator;
    private final long addr;
    private final long rcvBuf;
    private final long rcvfBuf;

    private WTask[] wTasks;
    private int windex;
    private Node[] nodes;

    public Poller(MpscQueue<WTask> queue, Slots slots, Waker waker, PTask[] pTasks) {
        this.queue = queue;
        this.slots = slots;
        this.sub = waker.sub();
        this.pTasks = pTasks;
        this.mux = Mux.newInstance();
        this.allocator = Allocator.newAllocator();
        this.addr = allocator.alloc(Loc.ADDR_LEN);
        this.rcvBuf = allocator.alloc(RCV_SIZE);
        this.rcvfBuf = allocator.alloc(RCVF_SIZE);
        this.wTasks = new WTask[SIZE];
        this.windex = 0;
        this.nodes = new Node[SIZE];
    }

    @Override
    public void run() {

    }

    private void addEntry(int slot, Node entry) {
        int len = nodes.length;
        if (slot == len) {
            Node[] newEntries = new Node[Math.addExact(len, len)];
            System.arraycopy(nodes, 0, newEntries, 0, len);
            nodes = newEntries;
        }
        if (nodes[slot] != null) {
            throw new NetError("entry already exists");
        }
        nodes[slot] = entry;
    }

    private void addWTask(WTask task) {
        int len = wTasks.length;
        if (windex == len) {
            WTask[] newWTasks = new WTask[Math.addExact(len, len)];
            System.arraycopy(wTasks, 0, newWTasks, 0, len);
            wTasks = newWTasks;
        }
        wTasks[windex] = task;
        windex = Math.incrementExact(windex);
    }

    public void loop() {
        int timeout = -1;
        for (; ; ) {
            int polled = mux.poll(timeout);
            for (int index = 0; index < polled; index++) {
                Mux.MuxEvent event = mux.event(index);
                int slot = event.data();
                if (slot == -1) {
                    handleWakeup();
                    continue;
                }
                Node entry = nodes[slot];
                switch (entry.type) {
                    case TCP_SERVER_TYPE -> processTcpServerMultiplexerEvent(event, slot, entry);
                    case TCP_TYPE -> processTcpMultiplexerEvent(event, slot, entry);
                    case UDP_TYPE -> processUdpMultiplexerEvent(event, slot, entry);
                    default -> throw new NetError("unexpected entry domain : " + entry.type);
                }
            }
            if (windex > 0) {
                queue.produce(wTasks, windex);
                windex = 0;
            }
        }
    }


    private void processTcpServerMultiplexerEvent(Mux.MuxEvent event, int slot, Node entry) {
        int accepted = NetOps.accept(entry.socket, addr);
        if (accepted < 0) {
            addWTask(new WTask.IoErr(slot, new Failure(-accepted, Failure.Op.ACCEPT)));
            return;
        }
        int newSlot = slots.nextSlot();
        mux.ctl(accepted, 0, Mux.WRITABLE, newSlot);
        addEntry(newSlot, new Node(TCP_TYPE, accepted, Mux.WRITABLE));
        addWTask(new WTask.IoAccept(newSlot, accepted));
    }

    private void processTcpMultiplexerEvent(Mux.MuxEvent event, int slot, Node entry) {
        if (event.writable()) {
            addWTask(new WTask.IoWritable(slot));
        }
        if (event.readable()) {
            int r = NetOps.recv(entry.socket, rcvBuf, RCV_SIZE);
            if (r < 0) {
                addWTask(new WTask.IoErr(slot, new Failure(-r, Failure.Op.RECV)));
                return;
            }
            byte[] data;
            if (r == 0) {
                data = Utils.emptyByteArray();
            } else {
                data = new byte[r];
                MemorySegment.copy(MemorySegment.ofAddress(rcvBuf), 0L, MemorySegment.ofArray(data), 0L, r);
            }
            addWTask(new WTask.IoRecv(slot, data));
        }
    }

    private void processUdpMultiplexerEvent(Mux.MuxEvent event, int slot, Node entry) {
        if (event.writable()) {
            addWTask(new WTask.IoWritable(slot));
        }
        if (event.readable()) {
            int r = NetOps.recvfrom(entry.socket, rcvfBuf, RCVF_SIZE, addr);
            if (r < 0) {
                addWTask(new WTask.IoErr(slot, new Failure(-r, Failure.Op.RECVFROM)));
                return;
            }
            Loc remote = Loc.from(addr);
            byte[] data;
            if (r == 0) {
                data = Utils.emptyByteArray();
            } else {
                data = new byte[r];
                MemorySegment.copy(MemorySegment.ofAddress(rcvfBuf), 0L, MemorySegment.ofArray(data), 0L, r);
            }
            addWTask(new WTask.IoRecvfrom(slot, data, remote));
        }
    }

    private void processPollerMsg(PTask pTask) {

    }

    private void handleWakeup() {
        int count = sub.read();
        for (int i = 0; i < count; i++) {
            PTask pTask = pTasks[i];
            switch (pTask) {
                case PTask.TsConf tsConf -> handleTsConf(tsConf);
                case PTask.TcConf tcConf -> handleTcConf(tcConf);
                case PTask.UConf uConf -> handleUConf(uConf);
            }
        }
        wTasks[windex++] = WTask.READY;
    }

    private void handleTsConf(PTask.TsConf tsConf) {
        int slot = tsConf.slot();
        if (slot == nodes.length) {
            Node[] newEntries = new Node[Math.addExact(nodes.length, nodes.length)];
            System.arraycopy(nodes, 0, newEntries, 0, nodes.length);
            nodes = newEntries;
        }
        if(nodes[slot] != null) {
            return ;
        }
        int socket = tsConf.socket();
        mux.ctl(socket, 0, Mux.READABLE, slot);
        nodes[slot] = new Node(TCP_SERVER_TYPE, socket, Mux.READABLE);
    }

    private void handleTcConf(PTask.TcConf tcConf) {
        int slot = tcConf.slot();
        if (slot == nodes.length) {
            Node[] newEntries = new Node[Math.addExact(nodes.length, nodes.length)];
            System.arraycopy(nodes, 0, newEntries, 0, nodes.length);
            nodes = newEntries;
        }
        if(nodes[slot] != null) {
            return ;
        }
        int socket = tcConf.socket();
        mux.ctl(socket, 0, Mux.WRITABLE, slot);
        nodes[slot] = new Node(TCP_SERVER_TYPE, socket, Mux.READABLE);
    }

    private void handleUConf(PTask.UConf uConf) {
        int slot = uConf.slot();
        if (slot == nodes.length) {
            Node[] newEntries = new Node[Math.addExact(nodes.length, nodes.length)];
            System.arraycopy(nodes, 0, newEntries, 0, nodes.length);
            nodes = newEntries;
        }
        if(nodes[slot] != null) {
            return ;
        }
        int socket = uConf.socket();
        mux.ctl(socket, 0, Mux.READABLE, slot);
        nodes[slot] = new Node(UDP_TYPE, socket, Mux.READABLE);
    }

    @Override
    public void close() {
        allocator.close();
    }

    public static final class Node {
        private final int type;
        private final int socket;
        private int rwState;
        private boolean initialzied = false;

        public Node(int type, int socket, int rwState) {
            this.type = type;
            this.socket = socket;
            this.rwState = rwState;
        }
    }
}
