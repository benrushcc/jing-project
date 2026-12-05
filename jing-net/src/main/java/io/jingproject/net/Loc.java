package io.jingproject.net;

import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;

public record Loc(
        int ipType,
        MemorySegment ipAddress,
        int port
) {
    // safe over-allocation for any IPv4/IPv6 address structure on any platform.
    public static final long ADDR_LEN = 128;
    public static final int IPV4 = 0;
    public static final int IPV6 = 1;

    private static final int MIN_PORT = 0;
    private static final int MAX_PORT = 65535;

    public Loc(int ipType, String ipAddressStr, int port) {
        this(ipType, MemorySegment.ofArray(ipAddressStr.getBytes(StandardCharsets.US_ASCII)), port);
    }

    public Loc {
        if(ipType != IPV4 && ipType != IPV6) {
            throw new NetException("unsupported ip type : " + ipType + ", expected IPV4(" + IPV4 + ") or IPV6(" + IPV6 + ")");
        }
        if (ipAddress != null) {
            if (ipAddress.byteSize() >= ADDR_LEN - 1L) {
                throw new NetException("ip address size overflow");
            }
            if (ipAddress.isNative()) {
                throw new NetException("ip address must be heap-backed (e.g. created via MemorySegment.ofArray), " + "but a native segment was provided");
            }
        }
        if (port < MIN_PORT || port > MAX_PORT) {
            throw new NetException("illegal port: " + port + ", expected range [" + MIN_PORT + ", " + MAX_PORT + "]");
        }
    }
}
