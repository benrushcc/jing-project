package io.jingproject.marshallcbortest;

import io.jingproject.common.HeapReadBuffer;
import io.jingproject.common.HeapWriteBuffer;
import io.jingproject.marshallcbor.CborDeserializer;
import io.jingproject.marshallcbor.CborDeserializerException;
import io.jingproject.marshallcbor.CborDeserializerOption;
import io.jingproject.marshallcbor.CborSerializer;
import io.jingproject.marshallcbor.CborSerializerOption;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class CborEncodingTest {
    private static final int SIZE = 1024;
    private static final CborSerializer SERIALIZER = new CborSerializer(CborSerializerOption.defaultOption());
    private static final CborDeserializer DESERIALIZER = new CborDeserializer(CborDeserializerOption.defaultOption());

    private static byte[] hex(String expected) {
        int length = expected.length() / 2;
        byte[] r = new byte[length];
        for (int i = 0; i < length; i++) {
            int hi = Character.digit(expected.charAt(i * 2), 16);
            int lo = Character.digit(expected.charAt(i * 2 + 1), 16);
            r[i] = (byte) ((hi << 4) | lo);
        }
        return r;
    }

    @Test
    public void testIntegerEncoding() {
        int[] values = {0, 23, 24, 255, 256, 65535, 65536, Integer.MAX_VALUE,
                -1, -24, -25, Integer.MIN_VALUE};
        HeapWriteBuffer writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeIntArray(values, writeBuffer);
        Assertions.assertArrayEquals(hex(
                "8c0017181818ff19010019ffff1a000100001a7fffffff203738183a7fffffff"),
                writeBuffer.toByteArray());

        long[] longs = {0L, 24L, 4294967296L, Long.MAX_VALUE, Long.MIN_VALUE};
        writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeLongArray(longs, writeBuffer);
        Assertions.assertArrayEquals(hex(
                "850018181b00000001000000001b7fffffffffffffff3b7fffffffffffffff"),
                writeBuffer.toByteArray());
    }

    @Test
    public void testFloatEncoding() {
        float[] floats = {1.0f, -0.0f, Float.NaN, Float.POSITIVE_INFINITY};
        HeapWriteBuffer writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeFloatArray(floats, writeBuffer);
        Assertions.assertArrayEquals(
                hex("84fa3f800000fa80000000fa7fc00000fa7f800000"), writeBuffer.toByteArray());

        double[] doubles = {1.5, -0.0, Double.NaN, Double.NEGATIVE_INFINITY};
        writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeDoubleArray(doubles, writeBuffer);
        Assertions.assertArrayEquals(
                hex("84fb3ff8000000000000fb8000000000000000fb7ff8000000000000fbfff0000000000000"),
                writeBuffer.toByteArray());

        float[] half = DESERIALIZER.deserializeFloatArray(new HeapReadBuffer(hex("81f93e00")));
        Assertions.assertArrayEquals(new float[]{1.5f}, half);
    }

    @Test
    public void testStringEncoding() {
        String[] values = {"abc", "中", "", "😀"};
        HeapWriteBuffer writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeArray(values, writeBuffer);
        Assertions.assertArrayEquals(hex("846361626363e4b8ad6064f09f9880"), writeBuffer.toByteArray());

        String[] growth = {"a".repeat(22) + "中"};
        writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeArray(growth, writeBuffer);
        Assertions.assertArrayEquals(hex("817819" + "61".repeat(22) + "e4b8ad"), writeBuffer.toByteArray());
    }

    @Test
    public void testIndefiniteInput() {
        String[] text = DESERIALIZER.deserializeArray(String.class,
                new HeapReadBuffer(hex("817f6361626363646566ff")));
        Assertions.assertArrayEquals(new String[]{"abcdef"}, text);

        byte[] bytes = DESERIALIZER.deserializeByteArray(new HeapReadBuffer(hex("5f420102420304ff")));
        Assertions.assertArrayEquals(new byte[]{1, 2, 3, 4}, bytes);

        int[] ints = DESERIALIZER.deserializeIntArray(new HeapReadBuffer(hex("9f010203ff")));
        Assertions.assertArrayEquals(new int[]{1, 2, 3}, ints);

        int[] selfDescribed = DESERIALIZER.deserializeIntArray(new HeapReadBuffer(hex("d9d9f783010203")));
        Assertions.assertArrayEquals(new int[]{1, 2, 3}, selfDescribed);
    }

    @Test
    public void testInvalidUtf8Text() {
        CborDeserializerException ex = Assertions.assertThrows(CborDeserializerException.class,
                () -> DESERIALIZER.deserializeArray(String.class,
                        new HeapReadBuffer(hex("8162c080"))));
        Assertions.assertEquals("not valid utf-8 content", ex.getMessage());
    }
}
