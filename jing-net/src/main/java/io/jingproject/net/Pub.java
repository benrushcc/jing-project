package io.jingproject.net;

import io.jingproject.bindings.LinuxBindings;
import io.jingproject.ffm.ForeignException;
import io.jingproject.ffm.Libs;

import java.util.Objects;

public sealed interface Pub permits Pub.SocketPub, Pub.EfdPub {
    void write(int value);

    final class SocketPub implements Pub {

        private final int socket;

        SocketPub(int socket) {
            this.socket = socket;
        }

        @Override
        public void write(int value) {
            int r = NetBindings.IMPL.writeInt(socket, value);
            if(r < 0) {
                int err = -r;
                throw new ForeignException("failed to write int to socket, err : " + err);
            }
        }
    }

    final class EfdPub implements Pub {
        private static final LinuxBindings LINUX_BINDINGS =
                Objects.requireNonNull(Libs.impl(LinuxBindings.class), "cannot initialize linux system bindings");

        private final int efd;

        EfdPub(int efd) {
            this.efd = efd;
        }

        @Override
        public void write(int value) {
            int r = LINUX_BINDINGS.writeEfd(efd, value);
            if(r < 0) {
                int err = -r;
                throw new ForeignException("failed to write to eventfd, err : " + err);
            }
        }
    }
}
