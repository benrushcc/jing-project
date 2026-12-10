package io.jingproject.net;

import io.jingproject.common.anno.Fragile;
import io.jingproject.ffm.NativeSegmentAccess;

import java.lang.foreign.MemoryLayout;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;

@Fragile
public record Loc(
        int domain,
        String ip,
        int port
) {
    // corresponding to sizeof(jing_addr), safe over-allocation for any IPv4/IPv6 ip structure on any platform.
    private static final long IP_LEN = 120L;
    public static final MemoryLayout ADDR_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("domain"),
            ValueLayout.JAVA_INT.withName("port"),
            MemoryLayout.sequenceLayout(IP_LEN, ValueLayout.JAVA_BYTE).withName("ip")
    );
    public static final long ADDR_LEN = ADDR_LAYOUT.byteSize();

    private static final int MIN_PORT = 0;
    private static final int MAX_PORT = 65535;

    public Loc {
        if (domain != NetOps.afInetCode() && domain != NetOps.afInet6Code()) {
            throw new NetException("illegal domain : " + domain);
        }
        if (ip == null) {
            throw new NetException("ip cannot be null");
        }
        if (port < MIN_PORT || port > MAX_PORT) {
            throw new NetException("illegal port : " + port);
        }
    }

    public static Loc from(long addr) {
        int domain = NativeSegmentAccess.getInt(addr, 0L);
        int port = NativeSegmentAccess.getInt(addr, 4L);
        String ip = NativeSegmentAccess.getStr(addr + 8L, IP_LEN, StandardCharsets.US_ASCII);
        return new Loc(domain, ip, port);
    }

    public void into(long addr) {
        NativeSegmentAccess.setInt(addr, 0L, domain);
        NativeSegmentAccess.setInt(addr, 4L, port);
        NativeSegmentAccess.setStr(addr + 8L, IP_LEN, ip, StandardCharsets.US_ASCII);
    }
}
