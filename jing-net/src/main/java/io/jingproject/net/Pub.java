package io.jingproject.net;

import io.jingproject.bindings.PosixBindings;
import io.jingproject.bindings.alloc.Allocator;
import io.jingproject.common.anno.Fragile;
import io.jingproject.ffm.ForeignException;
import io.jingproject.ffm.Libs;
import io.jingproject.ffm.NativeSegmentAccess;

import java.util.Objects;

@Fragile
public sealed interface Pub extends AutoCloseable permits Pub.SocketPub, Pub.EfdPub {
    void write(int value);

    final class SocketPub implements Pub {
        private final Allocator allocator;
        private final long buf;
        private final int socket;

        SocketPub(int socket) {
            this.allocator = Allocator.newAllocator();
            this.buf = allocator.alloc(Integer.BYTES);
            this.socket = socket;
        }

        @Override
        public void write(int value) {
            NativeSegmentAccess.setInt(buf, 0L, value);
            int r = NetOps.send(socket, buf, Integer.BYTES);
            if (r != Integer.BYTES) {
                throw new ForeignException("failed to write int to socket");
            }
        }

        @Override
        public void close() {
            allocator.close();
        }
    }

    final class EfdPub implements Pub {
        private static final PosixBindings POSIX_BINDINGS =
                Objects.requireNonNull(Libs.impl(PosixBindings.class), "cannot initialize posix system bindings");
        private final Allocator allocator;
        private final long buf;
        private final int efd;

        EfdPub(int efd) {
            this.allocator = Allocator.newAllocator();
            this.buf = allocator.alloc(Long.BYTES);
            this.efd = efd;
        }

        @Override
        public void write(int value) {
            NativeSegmentAccess.setLong(buf, 0L, value);
            int r = POSIX_BINDINGS.write(efd, buf, Long.BYTES);
            if (r != Long.BYTES) {
                throw new ForeignException("failed to write uint64_t to eventfd");
            }
        }

        @Override
        public void close() {
            allocator.close();
        }
    }
}
