package io.jingproject.net;

import io.jingproject.bindings.LinuxBindings;
import io.jingproject.bindings.MacosBindings;
import io.jingproject.bindings.PosixBindings;
import io.jingproject.bindings.WinBindings;
import io.jingproject.common.Os;
import io.jingproject.common.anno.Fragile;
import io.jingproject.ffm.ForeignException;
import io.jingproject.ffm.Libs;
import io.jingproject.ffm.NativeSegmentAccess;

import java.lang.foreign.MemoryLayout;
import java.lang.foreign.ValueLayout;
import java.util.Objects;

@Fragile
public interface Multiplexer extends AutoCloseable {
    int READABLE = 0x0001;
    int WRITABLE = 0x0002;

    long size();

    void ctl(int socket, int from, int to, int data);

    int poll(long events, int maxEvents, int timeout, MultiplexerEvent[] multiplexerEvents);

    @Override
    void close();

    static Multiplexer newInstance() {
        return switch (Os.current()) {
            case WINDOWS -> new WepollMultiplexer();
            case LINUX -> new EpollMultiplexer();
            case MACOS -> new KqueueMultiplexer();
        };
    }

    final class WepollMultiplexer implements Multiplexer {
        private static final WinBindings WIN_BINDINGS = Libs.impl(WinBindings.class);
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
        private static final long SIZE = WEPOLL_EVENT_LAYOUT.byteSize();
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
            if (WIN_BINDINGS == null) {
                throw new ExceptionInInitializerError("cannot initialize windows system bindings");
            }
            WEPOLL_ADD = WIN_BINDINGS.wepollAdd();
            WEPOLL_MOD = WIN_BINDINGS.wepollMod();
            WEPOLL_DEL = WIN_BINDINGS.wepollDel();
            WEPOLL_IN = WIN_BINDINGS.wepollIn();
            WEPOLL_OUT = WIN_BINDINGS.wepollOut();
            WEPOLL_RDHUP = WIN_BINDINGS.wepollRdhup();
            WEPOLL_HUP = WIN_BINDINGS.wepollHup();
            WEPOLL_ERR = WIN_BINDINGS.wepollErr();
        }

        private final long handle;

        WepollMultiplexer() {
            long hd = WIN_BINDINGS.wepollCreate();
            if (NativeSegmentAccess.isErrPtr(hd)) {
                int err = NativeSegmentAccess.errCode(hd);
                throw new ForeignException("failed to create wepoll multiplexer, err : " + err);
            }
            this.handle = hd;
        }

        @Override
        public long size() {
            return SIZE;
        }

        private static int op(int from, int to) {
            if(to == 0) {
                return WEPOLL_DEL;
            }
            if(from == 0) {
                return WEPOLL_ADD;
            }
            return WEPOLL_MOD;
        }

        private static int mask(int to) {
            int r = 0;
            if((to & READABLE) != 0) {
                r |= WEPOLL_IN;
            }
            if((to & WRITABLE) != 0) {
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
                throw new ForeignException("failed to ctl wepoll multiplexer, err : " + err);
            }
        }

        @Override
        public int poll(long events, int maxEvents, int timeout, MultiplexerEvent[] multiplexerEvents) {
            int r = WIN_BINDINGS.wepollWait(handle, events, maxEvents, timeout);
            if(r < 0) {
                int err = -r;
                throw new ForeignException("failed to poll wepoll multiplexer, err : " + err);
            }
            int wmask = WEPOLL_OUT;
            int rmask = WEPOLL_IN | WEPOLL_RDHUP | WEPOLL_HUP | WEPOLL_ERR;
            for(int i = 0; i < r; i++) {
                boolean writable = false;
                boolean readable = false;
                long base = i * SIZE;
                int event = NativeSegmentAccess.getInt(events, base + WEPOLL_EVENTS_OFFSET);
                int data = NativeSegmentAccess.getInt(events, base + WEPOLL_DATA_OFFSET + WEPOLL_FD_OFFSET);
                if((event & wmask) != 0) {
                    writable = true;
                    event &= ~wmask;
                }
                if((event & rmask) != 0) {
                    readable = true;
                    event &= ~rmask;
                }
                if(event != 0) {
                    throw new ForeignException("unexpected wepoll event mask : " + event);
                }
                multiplexerEvents[i] = new MultiplexerEvent(readable, writable, data);
            }
            return r;
        }

        @Override
        public void close() {
            int r = WIN_BINDINGS.wepollClose(handle);
            if (r < 0) {
                int err = -r;
                throw new ForeignException("failed to close wepoll multiplexer, err : " + err);
            }
        }
    }

    final class EpollMultiplexer implements Multiplexer {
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
        private static final long SIZE = EPOLL_EVENT_LAYOUT.byteSize();
        private static final long EPOLL_EVENTS_OFFSET = EPOLL_EVENT_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("events"));
        private static final long EPOLL_DATA_OFFSET = EPOLL_EVENT_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("data"));
        private static final long EPOLL_FD_OFFSET = EPOLL_DATA_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("fd"));
        private static final int EPOLL_ADD;
        private static final int EPOLL_MOD;
        private static final int EPOLL_DEL;
        private static final int EPOLL_IN;
        private static final int EPOLL_OUT;
        private static final int EPOLL_RDHUP;
        private static final int EPOLL_HUP;
        private static final int EPOLL_ERR;

        private final int epfd;

        static {
            if (LINUX_BINDINGS == null) {
                throw new ExceptionInInitializerError("cannot initialize linux system bindings");
            }
            if (POSIX_BINDINGS == null) {
                throw new ExceptionInInitializerError("cannot initialize posix system bindings");
            }
            EPOLL_ADD = LINUX_BINDINGS.epollAdd();
            EPOLL_MOD = LINUX_BINDINGS.epollMod();
            EPOLL_DEL = LINUX_BINDINGS.epollDel();
            EPOLL_IN = LINUX_BINDINGS.epollIn();
            EPOLL_OUT = LINUX_BINDINGS.epollOut();
            EPOLL_RDHUP = LINUX_BINDINGS.epollRdhup();
            EPOLL_HUP = LINUX_BINDINGS.epollHup();
            EPOLL_ERR = LINUX_BINDINGS.epollErr();
        }

        EpollMultiplexer() {
            int fd = LINUX_BINDINGS.epollCreate();
            if (fd < 0) {
                int err = -fd;
                throw new ForeignException("failed to create epoll multiplexer, err : " + err);
            }
            this.epfd = fd;
        }

        @Override
        public long size() {
            return SIZE;
        }

        private static int op(int from, int to) {
            if(to == 0) {
                return EPOLL_DEL;
            }
            if(from == 0) {
                return EPOLL_ADD;
            }
            return EPOLL_MOD;
        }

        private static int mask(int to) {
            int r = 0;
            if((to & READABLE) != 0) {
                r |= EPOLL_IN;
            }
            if((to & WRITABLE) != 0) {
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
                throw new ForeignException("failed to ctl epoll multiplexer, err : " + err);
            }
        }

        @Override
        public int poll(long events, int maxEvents, int timeout, MultiplexerEvent[] multiplexerEvents) {
            int r = LINUX_BINDINGS.epollWait(epfd, events, maxEvents, timeout);
            if(r < 0) {
                int err = -r;
                throw new ForeignException("failed to poll epoll multiplexer, err : " + err);
            }
            int wmask = EPOLL_OUT;
            int rmask = EPOLL_IN | EPOLL_RDHUP | EPOLL_HUP | EPOLL_ERR;
            for(int i = 0; i < r; i++) {
                boolean writable = false;
                boolean readable = false;
                long base = i * SIZE;
                int event = NativeSegmentAccess.getInt(events, base + EPOLL_EVENTS_OFFSET);
                int data = NativeSegmentAccess.getInt(events, base + EPOLL_DATA_OFFSET + EPOLL_FD_OFFSET);
                if((event & wmask) != 0) {
                    writable = true;
                    event &= ~wmask;
                }
                if((event & rmask) != 0) {
                    readable = true;
                    event &= ~rmask;
                }
                if(event != 0) {
                    throw new ForeignException("unexpected epoll event mask : " + event);
                }
                multiplexerEvents[i] = new MultiplexerEvent(readable, writable, data);
            }
            return r;
        }

        @Override
        public void close() {
            int r = POSIX_BINDINGS.posixClose(epfd);
            if (r < 0) {
                int err = -r;
                throw new ForeignException("failed to close epoll multiplexer, err : " + err);
            }
        }
    }

    final class KqueueMultiplexer implements Multiplexer {
        private static final MacosBindings MACOS_BINDINGS = Libs.impl(MacosBindings.class);
        private static final PosixBindings POSIX_BINDINGS = Libs.impl(PosixBindings.class);
        private static final MemoryLayout KEVENT_LAYOUT = MemoryLayout.structLayout(
                ValueLayout.JAVA_LONG_UNALIGNED.withName("ident"),
                ValueLayout.JAVA_SHORT_UNALIGNED.withName("filter"),
                ValueLayout.JAVA_SHORT_UNALIGNED.withName("flags"),
                ValueLayout.JAVA_INT_UNALIGNED.withName("fflags"),
                ValueLayout.JAVA_LONG_UNALIGNED.withName("data"),
                ValueLayout.ADDRESS_UNALIGNED.withName("udata")
        ).withByteAlignment(4L);
        private static final long SIZE = KEVENT_LAYOUT.byteSize();
        private static final long FILTER_OFFSET = KEVENT_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("filter"));
        private static final long UDATA_OFFSET = KEVENT_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("udata"));
        private static final int EVFILT_READ;
        private static final int EVFILT_WRITE;

        static {
            if (MACOS_BINDINGS == null) {
                throw new ExceptionInInitializerError("cannot initialize macos system bindings");
            }
            if (POSIX_BINDINGS == null) {
                throw new ExceptionInInitializerError("cannot initialize posix system bindings");
            }
            EVFILT_READ = MACOS_BINDINGS.evfiltRead();
            EVFILT_WRITE = MACOS_BINDINGS.evfiltWrite();
        }

        private final int kqfd;

        KqueueMultiplexer() {
            int fd = MACOS_BINDINGS.kqueue();
            if (fd < 0) {
                int err = -fd;
                throw new NetException("failed to create kqueue multiplexer, err : " + err);
            }
            kqfd = fd;
        }

        @Override
        public long size() {
            return SIZE;
        }

        @Override
        public void ctl(int socket, int from, int to, int data) {
            int mr = (to & READABLE) - (from & READABLE);
            int mw = (to & WRITABLE) - (from & WRITABLE);
            long udata = data;
            int r = MACOS_BINDINGS.keventCtl(kqfd, socket, mr, mw, udata);
            if (r < 0) {
                int err = -r;
                throw new NetException("failed to ctl kqueue multiplexer, err : " + err);
            }
        }

        @Override
        public int poll(long events, int maxEvents, int timeout, MultiplexerEvent[] multiplexerEvents) {
            int r = MACOS_BINDINGS.keventWait(kqfd, events, maxEvents, timeout);
            if (r < 0) {
                int err = -r;
                throw new NetException("failed to poll kqueue multiplexer, err : " + err);
            }
            for(int i = 0; i < r; i++) {
                long base = i * SIZE;
                short filter = NativeSegmentAccess.getShort(events, base + FILTER_OFFSET);
                int data = (int) NativeSegmentAccess.getLong(events, base + UDATA_OFFSET);
                if(filter == EVFILT_WRITE) {
                    multiplexerEvents[i] = new MultiplexerEvent(false, true, data);
                } else if(filter ==EVFILT_READ) {
                    multiplexerEvents[i] = new MultiplexerEvent(true, false, data);
                } else {
                    throw new NetException("unexpected kqueue filter : " + filter);
                }
            }
            return r;
        }

        @Override
        public void close() {
            int r = POSIX_BINDINGS.posixClose(kqfd);
            if (r < 0) {
                int err = -r;
                throw new NetException("failed to close kqueue multiplexer, err : " + err);
            }
        }
    }
}
