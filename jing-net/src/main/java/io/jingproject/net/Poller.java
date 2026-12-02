package io.jingproject.net;

import io.jingproject.bindings.alloc.Allocator;
import io.jingproject.bindings.alloc.ArenaBase;

import java.lang.invoke.VarHandle;

public final class Poller implements Runnable {
    private static final int INITIAL = 0;
    private final NetConfig config;
    private final PollerMsg[] pollerMsgs;
    private final Sub sub;

    Poller(NetConfig config, PollerMsg[] pollerMsgs, Sub sub) {
        this.config = config;
        this.pollerMsgs = pollerMsgs;
        this.sub = sub;
    }

    private static final class Entry {
        private final int socket;
        private final int slot;
        private int state;

        Entry(int socket, int slot) {
            this.socket = socket;
            this.slot = slot;
        }
    }

    private static final class Engine implements AutoCloseable {
        private static final int SIZE = 64;
        private final ArenaBase arenaBase;
        private final Allocator allocator;
        private final Multiplexer multiplexer;
        private final int maxEvents;
        private final MultiplexerEvent[] multiplexerEvents;
        private final long events;
        private int state = INITIAL;
        private Entry[] entries = new Entry[SIZE];
        private int timeout = -1;

        Engine(NetConfig config) {
            this.arenaBase = ArenaBase.newInstance(config.pollerArenaSize(), config.pollerArenaShrinkThreshold(), config.pollerArenaInitialPages());
            this.allocator = Allocator.newArenaAllocator(arenaBase);
            this.multiplexer = Multiplexer.newInstance();
            this.maxEvents = config.pollerMaxEvents();
            this.multiplexerEvents = new MultiplexerEvent[maxEvents];
            this.events = allocator.alloc(Math.multiplyExact(maxEvents, multiplexer.size()));

        }

        int poll() {
            return multiplexer.poll(events, maxEvents, timeout, multiplexerEvents);
        }

        MultiplexerEvent getEvent(int index) {
            return multiplexerEvents[index];
        }

        public Multiplexer multiplexer() {
            return multiplexer;
        }

        @Override
        public void close() {

        }
    }

    @Override
    public void run() {
        try (Engine engine = new Engine(config)) {
            engine.multiplexer().ctl(sub.socket(), 0, Multiplexer.READABLE, -1);
            for( ; ; ) {
                int polled = engine.poll();
                for(int i = 0; i < polled; i++) {
                    MultiplexerEvent event = engine.getEvent(i);
                    int data = event.data();
                    if(data == -1) {
                        handlePub(engine, event);
                    }
                }
            }
        }
    }

    private void handlePub(Engine engine, MultiplexerEvent event) {
        VarHandle.acquireFence();
        int count = sub.read();
        for(int i = 0; i < count; i++) {
            PollerMsg pollerMsg = pollerMsgs[i];
        }
    }
}
