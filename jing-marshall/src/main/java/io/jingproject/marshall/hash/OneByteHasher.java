package io.jingproject.marshall.hash;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Objects;

/**
 * takes the first byte of the input as the hash value.
 */
public final class OneByteHasher implements Hasher {

    @Override
    public int hash(byte[] bytes, int from, int to) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.checkFromToIndex(from, to, bytes.length);
        if (from == to) {
            return 0;
        }
        return bytes[from];
    }

    @Override
    public int hash(MemorySegment segment, long from, long to) {
        Objects.requireNonNull(segment, "segment");
        Objects.checkFromToIndex(from, to, segment.byteSize());
        if (from == to) {
            return 0;
        }
        return segment.get(ValueLayout.JAVA_BYTE, from);
    }

}
