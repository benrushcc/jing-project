package io.jingproject.net;

public sealed interface NetOption {
    String REUSE_ADDR = "REUSE_ADDR";
    String TCP_NODELAY = "TCP_NODELAY";
    String IPV6_ONLY = "IPV6_ONLY";
    String SO_RCVBUF = "SO_RCVBUF";
    String SO_SNDBUF = "SO_SNDBUF";

    record BoolOption(boolean value) implements NetOption {

    }

    record IntOption(int value) implements NetOption {

    }

    record LongOption(long value) implements NetOption {

    }

    record StrOption(String value) implements NetOption {

    }
}
