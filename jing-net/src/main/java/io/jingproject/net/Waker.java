package io.jingproject.net;

import io.jingproject.bindings.LinuxBindings;
import io.jingproject.bindings.PosixBindings;
import io.jingproject.common.anno.Fragile;
import io.jingproject.ffm.Libs;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

@Fragile
public interface Waker extends AutoCloseable {
    Pub pub();

    Sub sub();

    @Override
    void close();

    final class UdsWaker implements Waker {
        private static final AtomicInteger COUNTER = new AtomicInteger(0);
        private static final String PREFIX = "jing_waker";
        private static final String SUFFIX = ".sock";
        private static final String TMP_DIR = System.getProperty("java.io.tmpdir");
        private static final int AF_UNIX = NetBindings.IMPL.afUnixCode();
        private static final int SOCK_STREAM = NetBindings.IMPL.sockStreamCode();
        private final int pubSocket;
        private final int subSocket;

        UdsWaker() {
            try(Arena arena = Arena.ofConfined()) {
                int counter = COUNTER.getAndIncrement();
                Path udsPath = Path.of(TMP_DIR, PREFIX + ProcessHandle.current().pid() + "_" + counter + SUFFIX).toAbsolutePath();
                if (Files.exists(udsPath, LinkOption.NOFOLLOW_LINKS)) {
                    throw new NetException("file already exists : " + udsPath);
                }
                int server = NetBindings.IMPL.socket(AF_UNIX, SOCK_STREAM, 0);
                if(server < 0) {
                    int err = -server;
                    throw new NetException("failed to create uds server socket, err : " + err);
                }
                MemorySegment seg = arena.allocateFrom(udsPath.toString());
                int bindResult = NetBindings.IMPL.udsBind(server, seg.address(), seg.byteSize());
                if(bindResult < 0) {
                    int err = -bindResult;
                    throw new NetException("failed to bind uds server socket, err : " + err);
                }
                int listenResult = NetBindings.IMPL.listen(server, 1);
                if(listenResult < 0) {
                    int err = -listenResult;
                    throw new NetException("failed to listen uds server socket, err : " + err);
                }
                int ps = NetBindings.IMPL.socket(AF_UNIX, SOCK_STREAM, 0);
                if(ps < 0) {
                    int err = -ps;
                    throw new NetException("failed to create uds server socket, err : " + err);
                }
                int connectResult = NetBindings.IMPL.udsConnect(ps, seg.address(), seg.byteSize());
                if(connectResult < 0) {
                    int err = -connectResult;
                    throw new NetException("failed to connect uds server socket, err : " + err);
                }
                int ss = NetBindings.IMPL.udsAccept(server);
                if(ss < 0) {
                    int err = -ss;
                    throw new NetException("failed to accept uds server socket, err : " + err);
                }
                int pr = NetBindings.IMPL.setNonBlocking(ps);
                if(pr < 0) {
                    int err = -pr;
                    throw new NetException("failed to set uds pub socket as non-blocking, err : " + err);
                }
                int sr = NetBindings.IMPL.setNonBlocking(ss);
                if(sr < 0) {
                    int err = -sr;
                    throw new NetException("failed to set uds sub socket as non-blocking, err : " + err);
                }
                int closeResult = NetBindings.IMPL.closeSocket(server);
                if(closeResult < 0) {
                    int err = -closeResult;
                    throw new NetException("failed to close uds server socket, err : " + err);
                }
                Files.delete(udsPath);
                this.pubSocket = ps;
                this.subSocket = ss;
            } catch (IOException e) {
                throw new NetException("failed to remove unix domain socket file", e);
            }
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
            int pr = NetBindings.IMPL.closeSocket(pubSocket);
            if(pr < 0) {
                int err = -pr;
                throw new NetException("failed to close uds pub socket, err : " + err);
            }
            int sr = NetBindings.IMPL.closeSocket(subSocket);
            if(sr < 0) {
                int err = -sr;
                throw new NetException("failed to close uds sub socket, err : " + err);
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

        EfdWaker() {
            int fd = LINUX_BINDINGS.eventfd(EFD_CLOEXEC | EFD_NONBLOCK);
            if(fd < 0) {
                int err = -fd;
                throw new NetException("failed to create eventfd, err : " + err);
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
                throw new NetException("failed to close eventfd, err : " + err);
            }
        }
    }

    final class SpairWaker implements Waker {
        private static final PosixBindings POSIX_BINDINGS =
                Objects.requireNonNull(Libs.impl(PosixBindings.class), "cannot initialize posix system bindings");
        private static final int AF_UNIX = NetBindings.IMPL.afUnixCode();
        private static final int SOCK_STREAM = NetBindings.IMPL.sockStreamCode();
        private final int pubSocket;
        private final int subSocket;

        public SpairWaker() {
            long socketpair = POSIX_BINDINGS.socketpair(AF_UNIX, SOCK_STREAM);
            int f0 = (int) (socketpair >>> Integer.SIZE);
            int f1 = (int) socketpair;
            if(f0 < 0) {
                int err = -f0;
                throw new NetException("failed to create spair, err : " + err);
            }
            int r0 = NetBindings.IMPL.setNonBlocking(f0);
            if(r0 < 0) {
                int err = -r0;
                throw new NetException("failed to set spair pub socket as non-blocking, err : " + err);
            }
            int r1 = NetBindings.IMPL.setNonBlocking(f1);
            if(r1 < 0) {
                int err = -r1;
                throw new NetException("failed to set spair sub socket as non-blocking, err : " + err);
            }
            pubSocket = f0;
            subSocket = f1;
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
            int pr = NetBindings.IMPL.closeSocket(pubSocket);
            if(pr < 0) {
                int err = -pr;
                throw new NetException("failed to close spair pub socket, err : " + err);
            }
            int sr = NetBindings.IMPL.closeSocket(subSocket);
            if(sr < 0) {
                int err = -sr;
                throw new NetException("failed to close spair sub socket, err : " + err);
            }
        }
    }
}
