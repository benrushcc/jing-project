package io.jingproject.netcodectest;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

final class NetTrace {
    private static final Object LOCK = new Object();
    private static final List<String> EVENTS = new ArrayList<>();
    private static CountDownLatch latch = new CountDownLatch(0);

    private NetTrace() {
        throw new UnsupportedOperationException("utility class");
    }

    static void reset(int expected) {
        synchronized (LOCK) {
            EVENTS.clear();
            latch = new CountDownLatch(expected);
        }
    }

    static void add(String event) {
        synchronized (LOCK) {
            EVENTS.add(event);
            latch.countDown();
        }
    }

    static boolean await(long timeout, TimeUnit unit) throws InterruptedException {
        CountDownLatch current;
        synchronized (LOCK) {
            current = latch;
        }
        return current.await(timeout, unit);
    }

    static List<String> events() {
        synchronized (LOCK) {
            return List.copyOf(EVENTS);
        }
    }
}
