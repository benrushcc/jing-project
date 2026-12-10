package io.jingproject.common;

import java.util.Objects;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

public final class MpscQueue<T> {
    private static final int MIN_CAPACITY = 16;
    private final int capacity;
    private final Object[] items;
    private final ReentrantLock lock;
    private final Condition notEmpty;
    private final Condition notFull;
    private int head;   // consumer next read position
    private int tail;   // producer next write position
    private int count;  // elements count

    public MpscQueue(int capacity) {
        if (capacity < MIN_CAPACITY) {
            throw new IllegalArgumentException("capacity too small : " + capacity);
        }
        this.capacity = capacity;
        this.items = new Object[capacity];
        this.lock = new ReentrantLock();
        this.notEmpty = lock.newCondition();
        this.notFull = lock.newCondition();
        this.head = 0;
        this.tail = 0;
        this.count = 0;
    }

    public void produce(T[] data, int len) {
        if(data == null || len <= 0 || len > Math.min(data.length, capacity)) {
            throw new IllegalArgumentException();
        }
        lock.lock();
        try {
            while (count + len > capacity) {
                notFull.awaitUninterruptibly();
            }
            int first = Math.min(len, capacity - tail);
            System.arraycopy(data, 0, items, tail, first);
            if (len > first) {
                System.arraycopy(data, first, items, 0, len - first);
            }
            tail = (tail + len) % capacity;
            count += len;
            notEmpty.signal();
        } finally {
            lock.unlock();
        }
    }

    public void produce(T t) {
        lock.lock();
        try {
            while (count == capacity) {
                notFull.awaitUninterruptibly();
            }
            items[tail] = t;
            tail = (tail + 1) % capacity;
            count++;
            notEmpty.signal();
        } finally {
            lock.unlock();
        }
    }

    @SuppressWarnings("SuspiciousSystemArraycopy")
    public int consume(T[] data, int len) {
        if(data == null || len <= 0 || len > Math.min(data.length, capacity)) {
            throw new IllegalArgumentException();
        }
        lock.lock();
        try {
            while (count == 0) {
                notEmpty.awaitUninterruptibly();
            }
            int n = Math.min(len, count);
            int first = Math.min(n, capacity - head);
            System.arraycopy(items, head, data, 0, first);
            if (n > first) {
                System.arraycopy(items, 0, data, first, n - first);
            }
            head = (head + n) % capacity;
            count -= n;
            notFull.signalAll();
            return n;
        } finally {
            lock.unlock();
        }
    }
}