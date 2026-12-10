package io.jingproject.net;

import io.jingproject.bindings.LinuxBindings;
import io.jingproject.bindings.PosixBindings;
import io.jingproject.bindings.alloc.Allocator;
import io.jingproject.common.anno.Fragile;
import io.jingproject.ffm.ForeignException;
import io.jingproject.ffm.Libs;
import io.jingproject.ffm.NativeSegmentAccess;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

@Fragile
public sealed interface Waker extends AutoCloseable permits Waker.UdsWaker, Waker.EfdWaker, Waker.SpairWaker {
    Pub pub();

    Sub sub();

    @Override
    void close();

    final class UdsWaker implements Waker {
        private static final AtomicInteger COUNTER = new AtomicInteger(0);
        private static final String PREFIX = "jing_waker";
        private static final String SUFFIX = ".sock";
        private static final String TMP_DIR = System.getProperty("java.io.tmpdir");
        private final int pubSocket;
        private final int subSocket;

        public UdsWaker() {
            int counter = COUNTER.getAndIncrement();
            Path udsPath = Path.of(TMP_DIR, PREFIX + ProcessHandle.current().pid() + "_" + counter + SUFFIX).toAbsolutePath();
            if (Files.exists(udsPath, LinkOption.NOFOLLOW_LINKS)) {
                throw new ForeignException("file already exists : " + udsPath);
            }
            int afUnixCode = NetOps.afUnixCode();
            int sockStreamCode = NetOps.sockStreamCode();
            int server = NetOps.socket(afUnixCode, sockStreamCode, 0);
            if (server < 0) {
                int err = -server;
                throw new ForeignException("failed to create uds server socket", err);
            }
            int ps = NetOps.socket(afUnixCode, sockStreamCode, 0);
            if (ps < 0) {
                int err = -ps;
                throw new ForeignException("failed to create uds server socket", err);
            }
            try (Allocator allocator = Allocator.newAllocator()) {
                int len = NetOps.udsLen();
                long addr = allocator.alloc(len);
                NativeSegmentAccess.fill(addr, len, (byte) '\0');
                NativeSegmentAccess.setStr(addr, len, udsPath.toString(), StandardCharsets.US_ASCII);
                int br = NetOps.udsBind(server, addr);
                if (br < 0) {
                    int err = -br;
                    throw new ForeignException("failed to bind uds server socket", err);
                }
                int lr = NetOps.listen(server, 1);
                if (lr < 0) {
                    int err = -lr;
                    throw new ForeignException("failed to listen uds server socket", err);
                }
                int cr = NetOps.udsConnect(ps, addr);
                if (cr < 0) {
                    int err = -cr;
                    throw new ForeignException("failed to connect uds server socket", err);
                }
            }
            int ss = NetOps.udsAccept(server);
            if (ss < 0) {
                int err = -ss;
                throw new ForeignException("failed to accept uds server socket", err);
            }
            int pr = NetOps.setNonBlocking(ps);
            if (pr < 0) {
                int err = -pr;
                throw new ForeignException("failed to set uds pub socket as non-blocking", err);
            }
            int sr = NetOps.setNonBlocking(ss);
            if (sr < 0) {
                int err = -sr;
                throw new ForeignException("failed to set uds sub socket as non-blocking", err);
            }
            int cr = NetOps.closeSocket(server);
            if (cr < 0) {
                int err = -cr;
                throw new ForeignException("failed to close uds server socket", err);
            }
            try {
                Files.delete(udsPath);
            } catch (IOException e) {
                throw new ForeignException("failed to remove unix domain socket file", e);
            }
            this.pubSocket = ps;
            this.subSocket = ss;
        }

        @Override
        public Pub pub() {
            return new Pub.SocketPub(pubSocket);
        }

        @Override
        public Sub sub() {
            return new Sub.SocketSub(subSocket);
        }

        @Override
        public void close() {
            int pr = NetOps.closeSocket(pubSocket);
            if (pr < 0) {
                int err = -pr;
                throw new ForeignException("failed to close uds pub socket, err : " + err);
            }
            int sr = NetOps.closeSocket(subSocket);
            if (sr < 0) {
                int err = -sr;
                throw new ForeignException("failed to close uds sub socket, err : " + err);
            }
        }
    }

    final class EfdWaker implements Waker {
        private static final LinuxBindings LINUX_BINDINGS =
                Objects.requireNonNull(Libs.impl(LinuxBindings.class), "cannot initialize linux system bindings");
        private static final PosixBindings POSIX_BINDINGS =
                Objects.requireNonNull(Libs.impl(PosixBindings.class), "cannot initialize posix system bindings");
        private static final int EFD_CLOEXEC = LINUX_BINDINGS.efdCloexec();
        private static final int EFD_NONBLOCK = LINUX_BINDINGS.efdNonblock();

        private final int efd;

        public EfdWaker() {
            int fd = LINUX_BINDINGS.eventfd(EFD_CLOEXEC | EFD_NONBLOCK);
            if (fd < 0) {
                int err = -fd;
                throw new ForeignException("failed to create eventfd, err : " + err);
            }
            this.efd = fd;
        }

        @Override
        public Pub pub() {
            return new Pub.EfdPub(efd);
        }

        @Override
        public Sub sub() {
            return new Sub.EfdSub(efd);
        }

        @Override
        public void close() {
            int r = POSIX_BINDINGS.posixClose(efd);
            if (r < 0) {
                int err = -r;
                throw new ForeignException("failed to close eventfd, err : " + err);
            }
        }
    }

    final class SpairWaker implements Waker {
        private static final PosixBindings POSIX_BINDINGS =
                Objects.requireNonNull(Libs.impl(PosixBindings.class), "cannot initialize posix system bindings");
        private static final MemoryLayout PAIR_LAYOUT = MemoryLayout.structLayout(
                ValueLayout.JAVA_INT.withName("fd0"),
                ValueLayout.JAVA_INT.withName("fd1")
        );
        private static final long FD0_OFFSET = PAIR_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("fd0"));
        private static final long FD1_OFFSET = PAIR_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("fd1"));
        private static final int AF_UNIX = NetOps.afUnixCode();
        private static final int SOCK_STREAM = NetOps.sockStreamCode();
        private final int pubSocket;
        private final int subSocket;

        public SpairWaker() {
            int fd0, fd1;
            try (Allocator allocator = Allocator.newAllocator()) {
                long p = allocator.alloc(PAIR_LAYOUT.byteSize());
                int r = POSIX_BINDINGS.socketpair(AF_UNIX, SOCK_STREAM, p);
                if (r < 0) {
                    int err = -r;
                    throw new ForeignException("failed to create spair, err : " + err);
                }
                fd0 = NativeSegmentAccess.getInt(p, FD0_OFFSET);
                fd1 = NativeSegmentAccess.getInt(p, FD1_OFFSET);
            }
            int r0 = NetOps.setNonBlocking(fd0);
            if (r0 < 0) {
                int err = -r0;
                throw new ForeignException("failed to set spair pub socket as non-blocking, err : " + err);
            }
            int r1 = NetOps.setNonBlocking(fd1);
            if (r1 < 0) {
                int err = -r1;
                throw new ForeignException("failed to set spair sub socket as non-blocking, err : " + err);
            }
            pubSocket = fd0;
            subSocket = fd1;
        }

        @Override
        public Pub pub() {
            return new Pub.SocketPub(pubSocket);
        }

        @Override
        public Sub sub() {
            return new Sub.SocketSub(subSocket);
        }

        @Override
        public void close() {
            int pr = NetOps.closeSocket(pubSocket);
            if (pr < 0) {
                int err = -pr;
                throw new ForeignException("failed to close spair pub socket, err : " + err);
            }
            int sr = NetOps.closeSocket(subSocket);
            if (sr < 0) {
                int err = -sr;
                throw new ForeignException("failed to close spair sub socket, err : " + err);
            }
        }
    }
}
