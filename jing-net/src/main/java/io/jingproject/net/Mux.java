package io.jingproject.net;

import io.jingproject.bindings.LinuxBindings;
import io.jingproject.bindings.MacosBindings;
import io.jingproject.bindings.PosixBindings;
import io.jingproject.bindings.WinBindings;
import io.jingproject.bindings.alloc.Allocator;
import io.jingproject.common.ConfigurationFactory;
import io.jingproject.common.Os;
import io.jingproject.common.anno.Fragile;
import io.jingproject.ffm.ForeignException;
import io.jingproject.ffm.Libs;
import io.jingproject.ffm.NativeSegmentAccess;

import java.lang.foreign.MemoryLayout;
import java.lang.foreign.ValueLayout;
import java.util.Objects;

@Fragile
public interface Mux extends AutoCloseable {
    int MAX_EVENTS = maxEvents();
    int READABLE = 0x0001;
    int WRITABLE = 0x0002;

    private static int maxEvents() {
        int r = ConfigurationFactory.confAsInt("jing.net.poller.maxevents", 1024);
        if(r < 0 || r > 4096) {
            throw new ExceptionInInitializerError("max events out of range : " + r);
        }
        return r;
    }

    static Mux newInstance() {
        return switch (Os.current()) {
            case WINDOWS -> new WepollMux();
            case LINUX -> new EpollMux();
            case MACOS -> new KqueueMux();
        };
    }

    void ctl(int socket, int from, int to, int data);

    int poll(int timeout);

    MuxEvent event(int index);

    @Override
    void close();

    final class WepollMux implements Mux {
        private static final WinBindings WIN_BINDINGS = Objects.requireNonNull(Libs.impl(WinBindings.class), "cannot initialize windows system bindings");
        private static final MemoryLayout WEPOLL_DATA_LAYOUT = MemoryLayout.unionLayout(
                ValueLayout.ADDRESS.withName("ptr"),
                ValueLayout.JAVA_INT.withName("fd"),
                ValueLayout.JAVA_INT.withName("u32"),
                ValueLayout.JAVA_LONG.withName("u64"),
                ValueLayout.ADDRESS.withName("sock"),
                ValueLayout.ADDRESS.withName("hnd")
        );
        private static final MemoryLayout WEPOLL_EVENT_LAYOUT = MemoryLayout.structLayout(
                ValueLayout.JAVA_INT.withName("events"),
                MemoryLayout.paddingLayout(4),
                WEPOLL_DATA_LAYOUT.withName("data")
        );
        private static final long WEPOLL_EVENTS_OFFSET = WEPOLL_EVENT_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("events"));
        private static final long WEPOLL_DATA_OFFSET = WEPOLL_EVENT_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("data"));
        private static final long WEPOLL_FD_OFFSET = WEPOLL_DATA_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("fd"));
        private static final int WEPOLL_ADD;
        private static final int WEPOLL_MOD;
        private static final int WEPOLL_DEL;
        private static final int WEPOLL_IN;
        private static final int WEPOLL_OUT;
        private static final int WEPOLL_RDHUP;
        private static final int WEPOLL_HUP;
        private static final int WEPOLL_ERR;

        static {
            WEPOLL_ADD = WIN_BINDINGS.wepollAdd();
            WEPOLL_MOD = WIN_BINDINGS.wepollMod();
            WEPOLL_DEL = WIN_BINDINGS.wepollDel();
            WEPOLL_IN = WIN_BINDINGS.wepollIn();
            WEPOLL_OUT = WIN_BINDINGS.wepollOut();
            WEPOLL_RDHUP = WIN_BINDINGS.wepollRdhup();
            WEPOLL_HUP = WIN_BINDINGS.wepollHup();
            WEPOLL_ERR = WIN_BINDINGS.wepollErr();
        }

        private final Allocator allocator;
        private final long events;
        private final long handle;

        WepollMux() {
            long hd = WIN_BINDINGS.wepollCreate();
            if (NativeSegmentAccess.isErrPtr(hd)) {
                int err = NativeSegmentAccess.errCode(hd);
                throw new ForeignException("failed to create wepoll mux", err);
            }
            this.allocator = Allocator.newAllocator();
            this.events = allocator.alloc(Math.multiplyExact(MAX_EVENTS, WEPOLL_EVENT_LAYOUT.byteSize()));
            this.handle = hd;
        }

        private static int op(int from, int to) {
            if (to == 0) {
                return WEPOLL_DEL;
            }
            if (from == 0) {
                return WEPOLL_ADD;
            }
            return WEPOLL_MOD;
        }

        private static int mask(int to) {
            int r = 0;
            if ((to & READABLE) != 0) {
                r |= WEPOLL_IN;
            }
            if ((to & WRITABLE) != 0) {
                r |= WEPOLL_OUT;
            }
            return r;
        }

        @Override
        public void ctl(int socket, int from, int to, int data) {
            int op = op(from, to);
            int mask = mask(to);
            int r = WIN_BINDINGS.wepollCtl(handle, socket, op, mask, data);
            if (r < 0) {
                int err = -r;
                throw new ForeignException("failed to ctl wepoll mux", err);
            }
        }

        @Override
        public int poll(int timeout) {
            int r = WIN_BINDINGS.wepollWait(handle, events, MAX_EVENTS, timeout);
            if (r < 0) {
                int err = -r;
                throw new ForeignException("failed to poll wepoll mux", err);
            }
            return r;
        }

        @Override
        public MuxEvent event(int index) {
            long base = index * WEPOLL_EVENT_LAYOUT.byteSize();
            int event = NativeSegmentAccess.getInt(events, base + WEPOLL_EVENTS_OFFSET);
            boolean readable = (event & (WEPOLL_IN | WEPOLL_RDHUP | WEPOLL_HUP | WEPOLL_ERR)) != 0;
            boolean writable = (event & WEPOLL_OUT) != 0;
            int data = NativeSegmentAccess.getInt(events, base + WEPOLL_DATA_OFFSET + WEPOLL_FD_OFFSET);
            return new MuxEvent(readable, writable, data);
        }

        @Override
        public void close() {
            allocator.close();
            int r = WIN_BINDINGS.wepollClose(handle);
            if (r < 0) {
                int err = -r;
                throw new ForeignException("failed to close wepoll mux", err);
            }
        }
    }

    final class EpollMux implements Mux {
        private static final LinuxBindings LINUX_BINDINGS =
                Objects.requireNonNull(Libs.impl(LinuxBindings.class), "cannot initialize linux system bindings");
        private static final PosixBindings POSIX_BINDINGS =
                Objects.requireNonNull(Libs.impl(PosixBindings.class), "cannot initialize posix system bindings");
        private static final MemoryLayout EPOLL_DATA_LAYOUT = MemoryLayout.unionLayout(
                ValueLayout.ADDRESS_UNALIGNED.withName("ptr"),
                ValueLayout.JAVA_INT_UNALIGNED.withName("fd"),
                ValueLayout.JAVA_INT_UNALIGNED.withName("u32"),
                ValueLayout.JAVA_LONG_UNALIGNED.withName("u64")
        );
        private static final MemoryLayout EPOLL_EVENT_LAYOUT = MemoryLayout.structLayout(
                ValueLayout.JAVA_INT_UNALIGNED.withName("events"),
                EPOLL_DATA_LAYOUT.withName("data")
        );
        private static final long EPOLL_EVENTS_OFFSET = EPOLL_EVENT_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("events"));
        private static final long EPOLL_DATA_OFFSET = EPOLL_EVENT_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("data"));
        private static final long EPOLL_FD_OFFSET = EPOLL_DATA_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("fd"));
        private static final int EINTR;
        private static final int EPOLL_ADD;
        private static final int EPOLL_MOD;
        private static final int EPOLL_DEL;
        private static final int EPOLL_IN;
        private static final int EPOLL_OUT;
        private static final int EPOLL_RDHUP;
        private static final int EPOLL_HUP;
        private static final int EPOLL_ERR;

        static {
            EINTR = LINUX_BINDINGS.eintr();
            EPOLL_ADD = LINUX_BINDINGS.epollAdd();
            EPOLL_MOD = LINUX_BINDINGS.epollMod();
            EPOLL_DEL = LINUX_BINDINGS.epollDel();
            EPOLL_IN = LINUX_BINDINGS.epollIn();
            EPOLL_OUT = LINUX_BINDINGS.epollOut();
            EPOLL_RDHUP = LINUX_BINDINGS.epollRdhup();
            EPOLL_HUP = LINUX_BINDINGS.epollHup();
            EPOLL_ERR = LINUX_BINDINGS.epollErr();
        }

        private final Allocator allocator;
        private final long events;
        private final int epfd;

        EpollMux() {
            int fd = LINUX_BINDINGS.epollCreate();
            if (fd < 0) {
                int err = -fd;
                throw new ForeignException("failed to create epoll mux", err);
            }
            this.allocator = Allocator.newAllocator();
            this.events = allocator.alloc(Math.multiplyExact(MAX_EVENTS, EPOLL_EVENT_LAYOUT.byteSize()));
            this.epfd = fd;
        }

        private static int op(int from, int to) {
            if (to == 0) {
                return EPOLL_DEL;
            }
            if (from == 0) {
                return EPOLL_ADD;
            }
            return EPOLL_MOD;
        }

        private static int mask(int to) {
            int r = 0;
            if ((to & READABLE) != 0) {
                r |= EPOLL_IN;
            }
            if ((to & WRITABLE) != 0) {
                r |= EPOLL_OUT;
            }
            return r;
        }

        @Override
        public void ctl(int socket, int from, int to, int data) {
            int op = op(from, to);
            int mask = mask(to);
            int r = LINUX_BINDINGS.epollCtl(epfd, socket, op, mask, data);
            if (r < 0) {
                int err = -r;
                throw new ForeignException("failed to ctl epoll mux", err);
            }
        }

        @Override
        public int poll(int timeout) {
            int r = LINUX_BINDINGS.epollWait(epfd, events, MAX_EVENTS, timeout);
            if (r < 0) {
                int err = -r;
                if(err == EINTR) {
                    return 0;
                }
                throw new ForeignException("failed to poll epoll mux", err);
            }
            return r;
        }

        @Override
        public MuxEvent event(int index) {
            long base = index * EPOLL_EVENT_LAYOUT.byteSize();
            int event = NativeSegmentAccess.getInt(events, base + EPOLL_EVENTS_OFFSET);
            boolean readable = (event & (EPOLL_IN | EPOLL_RDHUP | EPOLL_HUP | EPOLL_ERR)) != 0;
            boolean writable = (event & EPOLL_OUT) != 0;
            int data = NativeSegmentAccess.getInt(events, base + EPOLL_DATA_OFFSET + EPOLL_FD_OFFSET);
            return new MuxEvent(readable, writable, data);
        }

        @Override
        public void close() {
            allocator.close();
            int r = POSIX_BINDINGS.posixClose(epfd);
            if (r < 0) {
                int err = -r;
                throw new ForeignException("failed to close epoll mux", err);
            }
        }
    }

    final class KqueueMux implements Mux {
        private static final MacosBindings MACOS_BINDINGS = Objects.requireNonNull(Libs.impl(MacosBindings.class), "cannot initialize macos system bindings");
        private static final PosixBindings POSIX_BINDINGS = Objects.requireNonNull(Libs.impl(PosixBindings.class), "cannot initialize posix system bindings");
        private static final MemoryLayout KEVENT_LAYOUT = MemoryLayout.structLayout(
                ValueLayout.JAVA_LONG_UNALIGNED.withName("ident"),
                ValueLayout.JAVA_SHORT_UNALIGNED.withName("filter"),
                ValueLayout.JAVA_SHORT_UNALIGNED.withName("flags"),
                ValueLayout.JAVA_INT_UNALIGNED.withName("fflags"),
                ValueLayout.JAVA_LONG_UNALIGNED.withName("data"),
                ValueLayout.ADDRESS_UNALIGNED.withName("udata")
        ).withByteAlignment(4L);
        private static final long FILTER_OFFSET = KEVENT_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("filter"));
        private static final long UDATA_OFFSET = KEVENT_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("udata"));
        private static final int EINTR;
        private static final int EVFILT_READ;
        private static final int EVFILT_WRITE;

        static {
            EINTR = MACOS_BINDINGS.eintr();
            EVFILT_READ = MACOS_BINDINGS.evfiltRead();
            EVFILT_WRITE = MACOS_BINDINGS.evfiltWrite();
        }

        private final Allocator allocator;
        private final long events;
        private final int kqfd;

        KqueueMux() {
            int fd = MACOS_BINDINGS.kqueue();
            if (fd < 0) {
                int err = -fd;
                throw new ForeignException("failed to create kqueue mux", err);
            }
            this.allocator = Allocator.newAllocator();
            this.events = allocator.alloc(Math.multiplyExact(MAX_EVENTS, KEVENT_LAYOUT.byteSize()));
            this.kqfd = fd;
        }

        @Override
        public void ctl(int socket, int from, int to, int data) {
            int mr = (to & READABLE) - (from & READABLE);
            int mw = (to & WRITABLE) - (from & WRITABLE);
            int r = MACOS_BINDINGS.keventCtl(kqfd, socket, mr, mw, data);
            if (r < 0) {
                int err = -r;
                throw new ForeignException("failed to ctl kqueue mux", err);
            }
        }

        @Override
        public int poll(int timeout) {
            int r = MACOS_BINDINGS.keventWait(kqfd, events, MAX_EVENTS, timeout);
            if (r < 0) {
                int err = -r;
                if(err == EINTR) {
                    return 0;
                }
                throw new ForeignException("failed to poll kqueue mux", err);
            }
            return r;
        }

        @Override
        public MuxEvent event(int index) {
            long base = index * KEVENT_LAYOUT.byteSize();
            short filter = NativeSegmentAccess.getShort(events, base + FILTER_OFFSET);
            int data = (int) NativeSegmentAccess.getLong(events, base + UDATA_OFFSET);
            boolean readable = filter == EVFILT_READ;
            boolean writable = filter == EVFILT_WRITE;
            return new MuxEvent(readable, writable, data);
        }

        @Override
        public void close() {
            allocator.close();
            int r = POSIX_BINDINGS.posixClose(kqfd);
            if (r < 0) {
                int err = -r;
                throw new ForeignException("failed to close kqueue mux", err);
            }
        }
    }

    value record MuxEvent(
            boolean readable,
            boolean writable,
            int data
    ) {

    }
}
