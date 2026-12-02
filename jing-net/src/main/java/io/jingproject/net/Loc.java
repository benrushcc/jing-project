package io.jingproject.net;

import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;

public record Loc(
        int ipType,
        MemorySegment ipAddress,
        int port
) {
    public Loc(int ipType, String ipAddressStr, int port) {
        this(ipType, MemorySegment.ofArray(ipAddressStr.getBytes(StandardCharsets.US_ASCII)), port);
    }
}
