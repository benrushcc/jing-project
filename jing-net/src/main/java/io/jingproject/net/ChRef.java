package io.jingproject.net;

import io.jingproject.common.MpscQueue;

import java.time.Duration;

public sealed abstract class ChRef permits ChRef.TsRef, ChRef.TcRef, ChRef.URef {
    private static final int SIZE = 4;
    protected final int slot;
    protected final MpscQueue<WTask> queue;

    protected ChRef(int slot, MpscQueue<WTask> queue) {
        this.slot = slot;
        this.queue = queue;
    }

    public final int slot() {
        return slot;
    }

    public final MpscQueue<WTask> queue() {
        return queue;
    }

    sealed abstract static class Op<S extends Op<S, R, C>, R extends ChRef, C extends Ch> permits TsOp, TcOp, UOp {
        protected final R ref;
        protected WTask[] tasks = new WTask[SIZE];
        protected int index = 0;

        protected Op(R ref) {
            this.ref = ref;
        }

        @SuppressWarnings("unchecked")
        protected final S self() {
            return (S) this;
        }

        protected final void checkLength() {
            if (index == tasks.length) {
                WTask[] newTasks = new WTask[Math.addExact(tasks.length, tasks.length)];
                System.arraycopy(tasks, 0, newTasks, 0, tasks.length);
                tasks = newTasks;
            }
        }

        // appends a single-handler update request; call sync to submit it, and update is never propagated.
        public final S update(Class<? extends NetHandler<C>> type, Object oldData, Object newData) {
            checkLength();
            tasks[index] = new WTask.Update(ref, type, oldData, newData);
            index = Math.incrementExact(index);
            return self();
        }

        // appends a single-handler timeout request; call sync to submit it, and the timeout is not cancellable.
        public final S timeout(Class<? extends NetHandler<C>> type, Object data, Duration timeout) {
            checkLength();
            tasks[index] = new WTask.Timeout(ref, type, data, timeout);
            index = Math.incrementExact(index);
            return self();
        }

        // appends a ref-originated close request; call sync to submit it, and only this path raises onClosure.
        public final S close() {
            checkLength();
            tasks[index] = new WTask.Close(ref);
            index = Math.incrementExact(index);
            return self();
        }

        // submits all requests collected in this operation; dropping the operation submits nothing.
        public final void sync() {
            if (index == 0) {
                return;
            }
            if (index == 1) {
                ref.queue().produce(tasks[0]);
                return;
            }
            ref.queue().produce(tasks, index);
        }
    }

    public static final class TsOp extends Op<TsOp, TsRef, Ch.TsCh> {
        TsOp(TsRef ref) {
            super(ref);
        }
    }

    public static final class TcOp extends Op<TcOp, TcRef, Ch.TcCh> {
        TcOp(TcRef ref) {
            super(ref);
        }

        // appends an outbound chain event without native send; call sync to submit it, ignored after shutdown.
        public TcOp write(Object data) {
            checkLength();
            tasks[index] = new WTask.Write(ref, data);
            index = Math.incrementExact(index);
            return this;
        }

        // appends a tcp write-side shutdown request; call sync to submit it, then wait up to timeout for peer close.
        public TcOp shutdown(Duration timeout) {
            checkLength();
            tasks[index] = new WTask.Shutdown(ref, timeout);
            index = Math.incrementExact(index);
            return this;
        }
    }

    public static final class UOp extends Op<UOp, URef, Ch.UCh> {
        UOp(URef ref) {
            super(ref);
        }

        // appends an outbound chain event without native send; call sync to submit it.
        public UOp write(Object data) {
            checkLength();
            tasks[index] = new WTask.UdpWrite(ref, data, null);
            index = Math.incrementExact(index);
            return this;
        }

        // appends an outbound chain event with an explicit remote endpoint; call sync to submit it.
        public UOp write(Object data, Loc remote) {
            checkLength();
            tasks[index] = new WTask.UdpWrite(ref, data, remote);
            index = Math.incrementExact(index);
            return this;
        }
    }

    public static final class TsRef extends ChRef {
        TsRef(int slot, MpscQueue<WTask> queue) {
            super(slot, queue);
        }

        public TsOp update(Class<? extends NetHandler<Ch.TsCh>> type, Object oldData, Object newData) {
            return new TsOp(this).update(type, oldData, newData);
        }

        public void updateAndSync(Class<? extends NetHandler<Ch.TsCh>> type, Object oldData, Object newData) {
            queue().produce(new WTask.Update(this, type, oldData, newData));
        }

        public TsOp timeout(Class<? extends NetHandler<Ch.TsCh>> type, Object data, Duration timeout) {
            return new TsOp(this).timeout(type, data, timeout);
        }

        public void timeoutAndSync(Class<? extends NetHandler<Ch.TsCh>> type, Object data, Duration timeout) {
            queue().produce(new WTask.Timeout(this, type, data, timeout));
        }

        public TsOp close() {
            return new TsOp(this).close();
        }

        public void closeAndSync() {
            queue().produce(new WTask.Close(this));
        }
    }

    public static final class TcRef extends ChRef {
        TcRef(int slot, MpscQueue<WTask> queue) {
            super(slot, queue);
        }

        public TcOp update(Class<? extends NetHandler<Ch.TcCh>> type, Object oldData, Object newData) {
            return new TcOp(this).update(type, oldData, newData);
        }

        public void updateAndSync(Class<? extends NetHandler<Ch.TcCh>> type, Object oldData, Object newData) {
            queue().produce(new WTask.Update(this, type, oldData, newData));
        }

        public TcOp timeout(Class<? extends NetHandler<Ch.TcCh>> type, Object data, Duration timeout) {
            return new TcOp(this).timeout(type, data, timeout);
        }

        public void timeoutAndSync(Class<? extends NetHandler<Ch.TcCh>> type, Object data, Duration timeout) {
            queue().produce(new WTask.Timeout(this, type, data, timeout));
        }

        public TcOp write(Object data) {
            return new TcOp(this).write(data);
        }

        public void writeAndSync(Object data) {
            queue().produce(new WTask.Write(this, data));
        }

        public TcOp shutdown(Duration timeout) {
            return new TcOp(this).shutdown(timeout);
        }

        public void shutdownAndSync(Duration timeout) {
            queue().produce(new WTask.Shutdown(this, timeout));
        }

        public TcOp close() {
            return new TcOp(this).close();
        }

        public void closeAndSync() {
            queue().produce(new WTask.Close(this));
        }
    }

    public static final class URef extends ChRef {
        URef(int slot, MpscQueue<WTask> queue) {
            super(slot, queue);
        }

        public UOp update(Class<? extends NetHandler<Ch.UCh>> type, Object oldData, Object newData) {
            return new UOp(this).update(type, oldData, newData);
        }

        public void updateAndSync(Class<? extends NetHandler<Ch.UCh>> type, Object oldData, Object newData) {
            queue().produce(new WTask.Update(this, type, oldData, newData));
        }

        public UOp timeout(Class<? extends NetHandler<Ch.UCh>> type, Object data, Duration timeout) {
            return new UOp(this).timeout(type, data, timeout);
        }

        public void timeoutAndSync(Class<? extends NetHandler<Ch.UCh>> type, Object data, Duration timeout) {
            queue().produce(new WTask.Timeout(this, type, data, timeout));
        }

        public UOp write(Object data) {
            return new UOp(this).write(data);
        }

        public UOp write(Object data, Loc remote) {
            return new UOp(this).write(data, remote);
        }

        public void writeAndSync(Object data) {
            queue().produce(new WTask.UdpWrite(this, data, null));
        }

        public void writeAndSync(Object data, Loc remote) {
            queue().produce(new WTask.UdpWrite(this, data, remote));
        }

        public UOp close() {
            return new UOp(this).close();
        }

        public void closeAndSync() {
            queue().produce(new WTask.Close(this));
        }
    }
}
