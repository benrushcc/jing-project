package io.jingproject.net;

import io.jingproject.bindings.PosixBindings;
import io.jingproject.bindings.alloc.Allocator;
import io.jingproject.common.anno.Fragile;
import io.jingproject.ffm.ForeignException;
import io.jingproject.ffm.Libs;
import io.jingproject.ffm.NativeSegmentAccess;

import java.util.Objects;

@Fragile
public sealed interface Sub extends AutoCloseable permits Sub.SocketSub, Sub.EfdSub {

    int socket();

    int read();

    final class SocketSub implements Sub {
        private final Allocator allocator;
        private final long buf;
        private final int socket;

        SocketSub(int socket) {
            this.allocator = Allocator.newAllocator();
            this.buf = allocator.alloc(Integer.BYTES);
            this.socket = socket;
        }

        @Override
        public int socket() {
            return socket;
        }

        @Override
        public int read() {
            int r = NetOps.recv(socket, buf, Integer.BYTES);
            if (r != Integer.BYTES) {
                throw new ForeignException("failed to read int from socket");
            }
            return NativeSegmentAccess.getInt(buf, 0L);
        }

        @Override
        public void close() {
            allocator.close();
        }
    }

    final class EfdSub implements Sub {
        private static final PosixBindings POSIX_BINDINGS =
                Objects.requireNonNull(Libs.impl(PosixBindings.class), "cannot initialize posix system bindings");
        private final Allocator allocator;
        private final long buf;
        private final int efd;

        EfdSub(int efd) {
            this.allocator = Allocator.newAllocator();
            this.buf = allocator.alloc(Long.BYTES);
            this.efd = efd;
        }

        @Override
        public int socket() {
            return efd;
        }

        @Override
        public int read() {
            int r = POSIX_BINDINGS.read(efd, buf, Long.BYTES);
            if (r != Long.BYTES) {
                throw new ForeignException("failed to read uint64_t from eventfd");
            }
            return Math.toIntExact(NativeSegmentAccess.getLong(buf, 0L));
        }

        @Override
        public void close() {
            allocator.close();
        }
    }
}
