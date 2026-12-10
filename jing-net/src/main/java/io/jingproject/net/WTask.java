package io.jingproject.net;

import java.time.Duration;
import java.util.List;
import java.util.Map;

public sealed interface WTask {

    WTask READY = new IoReady();

    record IoReady() implements WTask {

    }

    record IoErr(int slot, Failure failure) implements WTask {

    }

    record IoAccept(int slot, int socket) implements WTask {

    }

    record IoRecv(int slot, byte[] data) implements WTask {

    }

    record IoRecvfrom(int slot, byte[] data, Loc remote) implements WTask {

    }

    record IoWritable(int slot) implements WTask {

    }

    record TsConf(
            ChRef.TsRef ref,
            Loc local,
            Map<String, NetOption> options,
            Object[] resources,
            int backlog,
            Class<? extends NetHandler.TsiHandler> inboundHandler,
            Class<? extends NetHandler.TsoHandler> outboundHandler
    ) implements WTask {
        public TsConf {
            if(ref == null) {
                throw new IllegalArgumentException("ref cannot be null");
            }
            if(local == null) {
                throw new IllegalArgumentException("local cannot be null");
            }
            if(options == null) {
                throw new IllegalArgumentException("options cannot be null");
            }
            if(resources == null) {
                throw new IllegalArgumentException("resources cannot be null");
            }
            if(backlog <= 0) {
                throw new IllegalArgumentException("backlog cannot be less than zero");
            }
            if(inboundHandler == null) {
                throw new IllegalArgumentException("inboundHandler cannot be null");
            }
            if(outboundHandler == null) {
                throw new IllegalArgumentException("outboundHandler cannot be null");
            }
        }
    }

    record TcConf(
            ChRef.TcRef ref,
            Loc local,
            Map<String, NetOption> options,
            Object[] resources,
            Loc remote,
            List<Class<? extends NetHandler.TiHandler>> inboundHandlers,
            List<Class<? extends NetHandler.ToHandler>> outboundHandlers
    ) implements WTask {
        public TcConf {
            if(ref == null) {
                throw new IllegalArgumentException("ref cannot be null");
            }
            if(local == null) {
                throw new IllegalArgumentException("local cannot be null");
            }
            if(options == null) {
                throw new IllegalArgumentException("options cannot be null");
            }
            if(resources == null) {
                throw new IllegalArgumentException("resources cannot be null");
            }
            if(remote == null) {
                throw new IllegalArgumentException("remote cannot be null");
            }
            if(inboundHandlers == null || inboundHandlers.isEmpty()) {
                throw new IllegalArgumentException("inboundHandlers cannot be null or empty");
            }
            if(outboundHandlers == null || outboundHandlers.isEmpty()) {
                throw new IllegalArgumentException("outboundHandlers cannot be null or empty");
            }
        }
    }

    record UConf(
            ChRef.URef ref,
            Loc local,
            Map<String, NetOption> options,
            Object[] resources,
            Loc remote,
            List<Class<? extends NetHandler.UiHandler>> inboundHandlers,
            List<Class<? extends NetHandler.UoHandler>> outboundHandlers
    ) implements WTask {
        public UConf {
            if(ref == null) {
                throw new IllegalArgumentException("ref cannot be null");
            }
            if(local == null) {
                throw new IllegalArgumentException("local cannot be null");
            }
            if(options == null) {
                throw new IllegalArgumentException("options cannot be null");
            }
            if(resources == null) {
                throw new IllegalArgumentException("resources cannot be null");
            }
            if(remote == null) {
                throw new IllegalArgumentException("remote cannot be null");
            }
            if(inboundHandlers == null || inboundHandlers.isEmpty()) {
                throw new IllegalArgumentException("inboundHandlers cannot be null or empty");
            }
            if(outboundHandlers == null || outboundHandlers.isEmpty()) {
                throw new IllegalArgumentException("outboundHandlers cannot be null or empty");
            }
        }
    }

    record Update(ChRef ref, Object oldData, Object newData) implements WTask {

    }

    record Timeout(ChRef ref, Object data, Duration timeout) implements WTask {

    }

    record Write(ChRef ref, Object data) implements WTask {

    }

    record Shutdown(ChRef ref, Duration timeout) implements WTask {

    }

    record Close(ChRef ref) implements WTask {

    }

    record Exit(Duration duration) implements WTask {

    }
}
