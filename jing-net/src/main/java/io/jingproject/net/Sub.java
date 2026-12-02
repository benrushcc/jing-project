package io.jingproject.net;

import io.jingproject.bindings.LinuxBindings;
import io.jingproject.ffm.ForeignException;
import io.jingproject.ffm.Libs;

import java.util.Objects;

public sealed interface Sub permits Sub.SocketSub, Sub.EfdSub {

    int socket();

    int read();

    final class SocketSub implements Sub {
        private final int socket;

        SocketSub(int socket) {
            this.socket = socket;
        }

        @Override
        public int socket() {
            return socket;
        }

        @Override
        public int read() {
            int r = NetBindings.IMPL.readInt(socket);
            if(r < 0) {
                int err = -r;
                throw new ForeignException("failed to read int from socket, err : " + err);
            }
            return r;
        }
    }

    final class EfdSub implements Sub {
        private static final LinuxBindings LINUX_BINDINGS =
                Objects.requireNonNull(Libs.impl(LinuxBindings.class), "cannot initialize linux system bindings");

        private final int efd;

        EfdSub(int efd) {
            this.efd = efd;
        }

        @Override
        public int socket() {
            return efd;
        }

        @Override
        public int read() {
            int r = LINUX_BINDINGS.readEfd(efd);
            if(r < 0) {
                int err = -r;
                throw new ForeignException("failed to read from eventfd, err : " + err);
            }
            return r;
        }
    }
}
