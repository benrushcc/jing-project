package io.jingproject.net;

public final class Failure {
    private final int err;
    private final Op op;
    private final String desc;
    public Failure(int err, Op op, String desc) {
        this.err = err;
        this.op = op;
        this.desc = desc;
    }

    public Failure(int err, Op op) {
        this.err = err;
        this.op = op;
        this.desc = op.desc();
    }

    public int err() {
        return err;
    }

    public Op op() {
        return op;
    }

    public String desc() {
        return desc;
    }

    public enum Op {
        SOCKET("failed to create socket"),
        NON_BLOCK("failed to set socket as non-blocking"),
        SET_SOCKET_OPT("failed to set socket opt"),
        BIND("failed to bind"),
        LISTEN("failed to listen"),
        CONNECT("failed to connect"),
        CONNECT_TIMEOUT("failed to connect before timeout"),
        ACCEPT("failed to accept"),
        RECV("failed to recv"),
        SEND("failed to send"),
        RECVFROM("failed to recv from"),
        SENDTO("failed to send to"),
        CLOSE_SOCKET("failed to close socket"),
        EXIT("system is exiting");

        private final String desc;

        Op(String desc) {
            this.desc = desc;
        }

        public String desc() {
            return desc;
        }
    }
}
