package io.jingproject.net;

import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

public final class Slots {
    private static final int FREE_LIST_INITIAL_SIZE = 16;
    private final Lock lock = new ReentrantLock();
    private int gen = 0;
    private int[] freeList = new int[FREE_LIST_INITIAL_SIZE];
    private int freeListIndex = 0;

    public int nextSlot() {
        lock.lock();
        try {
            if (freeListIndex == 0) {
                if (gen == Integer.MAX_VALUE) {
                    throw new IllegalStateException("slot generator space exhausted");
                }
                return gen++;
            }
            return freeList[--freeListIndex];
        } finally {
            lock.unlock();
        }
    }

    public void freeSlot(int slot) {
        lock.lock();
        try {
            if (freeListIndex == freeList.length) {
                int[] newFreeList = new int[Math.addExact(freeList.length, freeList.length)];
                System.arraycopy(freeList, 0, newFreeList, 0, freeList.length);
                freeList = newFreeList;
            }
            if (freeListIndex == Integer.MAX_VALUE) {
                throw new IllegalStateException("slot generator space exhausted");
            }
            freeList[freeListIndex++] = slot;
        } finally {
            lock.unlock();
        }
    }
}
