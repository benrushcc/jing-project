package io.jingproject.marshallcbortest;

import io.jingproject.common.HeapReadBuffer;
import io.jingproject.common.HeapWriteBuffer;
import io.jingproject.common.SegmentReadBuffer;
import io.jingproject.common.SegmentWriteBuffer;
import io.jingproject.marshallcbor.CborBool;
import io.jingproject.marshallcbor.CborBytesType;
import io.jingproject.marshallcbor.CborDeserializer;
import io.jingproject.marshallcbor.CborDeserializerOption;
import io.jingproject.marshallcbor.CborFloat;
import io.jingproject.marshallcbor.CborFloatWidth;
import io.jingproject.marshallcbor.CborInteger;
import io.jingproject.marshallcbor.CborPrimitiveType;
import io.jingproject.marshallcbor.CborSerializer;
import io.jingproject.marshallcbor.CborSerializerOption;
import io.jingproject.marshallcbor.CborText;
import io.jingproject.marshallcbortest.entity.BeanEntity;
import io.jingproject.marshallcbortest.entity.CustomArrayEntity;
import io.jingproject.marshallcbortest.entity.EnumEntity;
import io.jingproject.marshallcbortest.entity.RecordEntity;
import io.jingproject.marshallcbortest.entity.RecursiveEntity;
import io.jingproject.marshallcbortest.transformers.BigDecimalTransformer;
import io.jingproject.marshallcbortest.transformers.UriTransformer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.lang.foreign.Arena;
import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

public class CborTypeTest {
    private static final int SIZE = 1024;
    private static final CborSerializer SERIALIZER = new CborSerializer(CborSerializerOption.defaultOption());
    private static final CborDeserializer DESERIALIZER = new CborDeserializer(CborDeserializerOption.defaultOption());
    private static final CborSerializer ROUND_TRIP_SERIALIZER = new CborSerializer(
            CborSerializerOption.builder()
                    .setTransformerClasses(BigDecimalTransformer.class, UriTransformer.class).build());
    private static final CborDeserializer ROUND_TRIP_DESERIALIZER = new CborDeserializer(
            CborDeserializerOption.builder()
                    .setTransformerClasses(BigDecimalTransformer.class, UriTransformer.class).build());

    private static byte[] writeBytes(CborSerializer serializer, Object value) {
        HeapWriteBuffer writeBuffer = new HeapWriteBuffer(SIZE);
        if (value instanceof boolean[] v) {
            serializer.serializeBooleanArray(v, writeBuffer);
        } else if (value instanceof short[] v) {
            serializer.serializeShortArray(v, writeBuffer);
        } else if (value instanceof char[] v) {
            serializer.serializeCharArray(v, writeBuffer);
        } else if (value instanceof int[] v) {
            serializer.serializeIntArray(v, writeBuffer);
        } else if (value instanceof long[] v) {
            serializer.serializeLongArray(v, writeBuffer);
        } else if (value instanceof float[] v) {
            serializer.serializeFloatArray(v, writeBuffer);
        } else if (value instanceof double[] v) {
            serializer.serializeDoubleArray(v, writeBuffer);
        } else if (value instanceof String[] v) {
            serializer.serializeArray(v, writeBuffer);
        } else if (value instanceof Object[] v) {
            serializer.serializeArray(v, writeBuffer);
        } else {
            throw new IllegalArgumentException("unsupported test value");
        }
        return writeBuffer.toByteArray();
    }

    @Test
    public void testPrimitiveArrays() {
        Assertions.assertArrayEquals(new boolean[]{true, false, true},
                DESERIALIZER.deserializeBooleanArray(
                        new HeapReadBuffer(writeBytes(SERIALIZER, new boolean[]{true, false, true}))));

        Assertions.assertArrayEquals(new short[]{1, -1, Short.MAX_VALUE},
                DESERIALIZER.deserializeShortArray(
                        new HeapReadBuffer(writeBytes(SERIALIZER, new short[]{1, -1, Short.MAX_VALUE}))));

        Assertions.assertArrayEquals(new char[]{'a', '中', '€'},
                DESERIALIZER.deserializeCharArray(
                        new HeapReadBuffer(writeBytes(SERIALIZER, new char[]{'a', '中', '€'}))));

        Assertions.assertArrayEquals(new int[]{0, -1, Integer.MIN_VALUE},
                DESERIALIZER.deserializeIntArray(
                        new HeapReadBuffer(writeBytes(SERIALIZER, new int[]{0, -1, Integer.MIN_VALUE}))));

        Assertions.assertArrayEquals(new long[]{0L, -1L, Long.MIN_VALUE},
                DESERIALIZER.deserializeLongArray(
                        new HeapReadBuffer(writeBytes(SERIALIZER, new long[]{0L, -1L, Long.MIN_VALUE}))));

        Assertions.assertArrayEquals(new float[]{1.5f, -0.0f, Float.NaN},
                DESERIALIZER.deserializeFloatArray(
                        new HeapReadBuffer(writeBytes(SERIALIZER, new float[]{1.5f, -0.0f, Float.NaN}))));

        Assertions.assertArrayEquals(new double[]{1.5, -0.0, Double.NaN},
                DESERIALIZER.deserializeDoubleArray(
                        new HeapReadBuffer(writeBytes(SERIALIZER, new double[]{1.5, -0.0, Double.NaN}))));

        byte[] bytes = {0, -1, 127, -128};
        HeapWriteBuffer writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeByteArray(bytes, writeBuffer);
        Assertions.assertArrayEquals(bytes,
                DESERIALIZER.deserializeByteArray(new HeapReadBuffer(writeBuffer.toByteArray())));
    }

    @Test
    public void testWrapperArrays() {
        Byte[] bytes = {1, -1};
        Assertions.assertArrayEquals(bytes, DESERIALIZER.deserializeArray(Byte.class,
                new HeapReadBuffer(writeBytes(SERIALIZER, new Byte[]{1, -1}))));

        Boolean[] booleans = {true, false};
        Assertions.assertArrayEquals(booleans, DESERIALIZER.deserializeArray(Boolean.class,
                new HeapReadBuffer(writeBytes(SERIALIZER, new Boolean[]{true, false}))));

        Short[] shorts = {1, -1};
        Assertions.assertArrayEquals(shorts, DESERIALIZER.deserializeArray(Short.class,
                new HeapReadBuffer(writeBytes(SERIALIZER, new Short[]{1, -1}))));

        Character[] chars = {'a', '中'};
        Assertions.assertArrayEquals(chars, DESERIALIZER.deserializeArray(Character.class,
                new HeapReadBuffer(writeBytes(SERIALIZER, new Character[]{'a', '中'}))));

        Integer[] ints = {1, -1};
        Assertions.assertArrayEquals(ints, DESERIALIZER.deserializeArray(Integer.class,
                new HeapReadBuffer(writeBytes(SERIALIZER, new Integer[]{1, -1}))));

        Long[] longs = {1L, -1L};
        Assertions.assertArrayEquals(longs, DESERIALIZER.deserializeArray(Long.class,
                new HeapReadBuffer(writeBytes(SERIALIZER, new Long[]{1L, -1L}))));

        Float[] floats = {1.5f, -0.0f};
        Assertions.assertArrayEquals(floats, DESERIALIZER.deserializeArray(Float.class,
                new HeapReadBuffer(writeBytes(SERIALIZER, new Float[]{1.5f, -0.0f}))));

        Double[] doubles = {1.5, -0.0};
        Assertions.assertArrayEquals(doubles, DESERIALIZER.deserializeArray(Double.class,
                new HeapReadBuffer(writeBytes(SERIALIZER, new Double[]{1.5, -0.0}))));
    }

    @Test
    public void testStringAndCharSequenceArrays() {
        String[] strings = {"abc", "中文", "😀", ""};
        Assertions.assertArrayEquals(strings, DESERIALIZER.deserializeArray(String.class,
                new HeapReadBuffer(writeBytes(SERIALIZER, strings))));

        CharSequence[] sequences = {"abc", "中文"};
        HeapWriteBuffer writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeArray(sequences, writeBuffer);
        Assertions.assertArrayEquals(new String[]{"abc", "中文"}, DESERIALIZER.deserializeArray(String.class,
                new HeapReadBuffer(writeBuffer.toByteArray())));
    }

    @Test
    public void testEnumArray() {
        EnumEntity[] expected = {EnumEntity.ENUM_ENTITY1, EnumEntity.ENUM_ENTITY3};
        HeapWriteBuffer writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeArray(expected, writeBuffer);
        EnumEntity[] actual = DESERIALIZER.deserializeArray(EnumEntity.class,
                new HeapReadBuffer(writeBuffer.toByteArray()));
        Assertions.assertArrayEquals(expected, actual);
    }

    @Test
    public void testBeanEntity() {
        BeanEntity expected = createBeanEntity();
        HeapWriteBuffer writeBuffer = new HeapWriteBuffer(SIZE);
        ROUND_TRIP_SERIALIZER.serializeMarshallableObject(expected, writeBuffer);
        BeanEntity actual = ROUND_TRIP_DESERIALIZER.deserializeMarshallableObject(BeanEntity.class,
                new HeapReadBuffer(writeBuffer.toByteArray()));
        Assertions.assertEquals(expected, actual);
    }

    @Test
    public void testCustomTypeArrays() {
        BigDecimal[] decimals = {new BigDecimal("1.50"), null, new BigDecimal("2.25")};
        HeapWriteBuffer writeBuffer = new HeapWriteBuffer(SIZE);
        ROUND_TRIP_SERIALIZER.serializeArray(decimals, writeBuffer);
        BigDecimal[] actualDecimals = ROUND_TRIP_DESERIALIZER.deserializeArray(BigDecimal.class,
                new HeapReadBuffer(writeBuffer.toByteArray()));
        Assertions.assertArrayEquals(decimals, actualDecimals);

        URI[] uris = {URI.create("https://example.com/a"), null, URI.create("https://example.com/b")};
        writeBuffer = new HeapWriteBuffer(SIZE);
        ROUND_TRIP_SERIALIZER.serializeArray(uris, writeBuffer);
        URI[] actualUris = ROUND_TRIP_DESERIALIZER.deserializeArray(URI.class,
                new HeapReadBuffer(writeBuffer.toByteArray()));
        Assertions.assertArrayEquals(uris, actualUris);

        CustomArrayEntity expected = new CustomArrayEntity();
        expected.setDecimalValues(decimals);
        expected.setUriValues(uris);
        writeBuffer = new HeapWriteBuffer(SIZE);
        ROUND_TRIP_SERIALIZER.serializeMarshallableObject(expected, writeBuffer);
        CustomArrayEntity actual = ROUND_TRIP_DESERIALIZER.deserializeMarshallableObject(CustomArrayEntity.class,
                new HeapReadBuffer(writeBuffer.toByteArray()));
        Assertions.assertArrayEquals(decimals, actual.decimalValues());
        Assertions.assertArrayEquals(uris, actual.uriValues());
    }

    @Test
    public void testCustomTypeArraysInCollectionAndMap() {
        BigDecimal[] decimals = {new BigDecimal("1.50"), null, new BigDecimal("2.25")};
        List<BigDecimal[]> expectedList = List.of(decimals, new BigDecimal[]{new BigDecimal("3.00")});
        HeapWriteBuffer writeBuffer = new HeapWriteBuffer(SIZE);
        ROUND_TRIP_SERIALIZER.serializeCollection(expectedList, BigDecimal[].class, writeBuffer);
        List<BigDecimal[]> actualList = new ArrayList<>(ROUND_TRIP_DESERIALIZER.deserializeCol(BigDecimal[].class,
                new HeapReadBuffer(writeBuffer.toByteArray()), ArrayList::new));
        Assertions.assertEquals(2, actualList.size());
        Assertions.assertArrayEquals(decimals, actualList.get(0));
        Assertions.assertArrayEquals(new BigDecimal[]{new BigDecimal("3.00")}, actualList.get(1));

        URI[] uris = {URI.create("https://example.com/a"), null, URI.create("https://example.com/b")};
        Map<String, URI[]> expectedMap = new LinkedHashMap<>();
        expectedMap.put("uris", uris);
        writeBuffer = new HeapWriteBuffer(SIZE);
        ROUND_TRIP_SERIALIZER.serializeMap(expectedMap, String.class, URI[].class, writeBuffer);
        Map<String, URI[]> actualMap = ROUND_TRIP_DESERIALIZER.deserializeMap(String.class, URI[].class,
                new HeapReadBuffer(writeBuffer.toByteArray()), LinkedHashMap::new);
        Assertions.assertArrayEquals(uris, actualMap.get("uris"));
    }

    @Test
    public void testRecordEntity() {
        Map<String, RecordEntity> map = new LinkedHashMap<>();
        RecordEntity child = new RecordEntity(1, null, null, null, null, null, null);
        map.put("child", child);
        RecordEntity expected = new RecordEntity(42, 100L, "jing", EnumEntity.ENUM_ENTITY3,
                new String[]{"hello", "world"},
                new ArrayList<>(List.of(new CborBool(true), new CborText("中文"), new CborInteger(42L))),
                map);
        HeapWriteBuffer writeBuffer = new HeapWriteBuffer(SIZE);
        ROUND_TRIP_SERIALIZER.serializeMarshallableObject(expected, writeBuffer);
        RecordEntity actual = ROUND_TRIP_DESERIALIZER.deserializeMarshallableObject(RecordEntity.class,
                new HeapReadBuffer(writeBuffer.toByteArray()));
        Assertions.assertEquals(expected, actual);
    }

    @Test
    public void testCollectionAndMap() {
        List<Integer> list = List.of(1, 2, 3);
        HeapWriteBuffer writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeCollection(list, Integer.class, writeBuffer);
        Assertions.assertEquals(list, DESERIALIZER.deserializeCol(Integer.class,
                new HeapReadBuffer(writeBuffer.toByteArray()), ArrayList::new));

        LinkedHashSet<Integer> set = new LinkedHashSet<>(List.of(1, 2, 3));
        writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeCollection(set, Integer.class, writeBuffer);
        Assertions.assertEquals(set, DESERIALIZER.deserializeCol(Integer.class,
                new HeapReadBuffer(writeBuffer.toByteArray()), LinkedHashSet::new));

        Map<String, Integer> map = new LinkedHashMap<>();
        map.put("k1", 1);
        map.put("k2", 2);
        writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeMap(map, String.class, Integer.class, writeBuffer);
        Assertions.assertEquals(map, DESERIALIZER.deserializeMap(String.class, Integer.class,
                new HeapReadBuffer(writeBuffer.toByteArray()), HashMap::new));
    }

    @Test
    public void testRecursiveEntity() {
        RecursiveEntity expected = RecursiveEntity.createRecursiveEntity(3);
        HeapWriteBuffer writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeMarshallableObject(expected, writeBuffer);
        RecursiveEntity actual = DESERIALIZER.deserializeMarshallableObject(RecursiveEntity.class,
                new HeapReadBuffer(writeBuffer.toByteArray()));
        Assertions.assertEquals(expected, actual);
    }

    @Test
    public void testSegment() {
        String[] expected = {"a".repeat(65), "中", "b"};
        try (Arena arena = Arena.ofConfined()) {
            SegmentWriteBuffer writeBuffer = new SegmentWriteBuffer(arena, SIZE);
            SERIALIZER.serializeArray(expected, writeBuffer);
            SegmentReadBuffer readBuffer = new SegmentReadBuffer(writeBuffer.toSegment());
            Assertions.assertArrayEquals(expected, DESERIALIZER.deserializeArray(String.class, readBuffer));
        }
    }

    private static BeanEntity createBeanEntity() {
        BeanEntity entity = new BeanEntity();
        entity.setIntValue(42);
        entity.setLongValue(100L);
        entity.setStringValue("jing");
        entity.setEnumValue(EnumEntity.ENUM_ENTITY3);
        entity.setStringArray(new String[]{"hello", "中文"});
        List<CborPrimitiveType> values = new ArrayList<>();
        values.add(new CborBool(true));
        values.add(new CborText("中文"));
        values.add(new CborInteger(42L));
        values.add(CborFloat.ofDouble(1.5, CborFloatWidth.DOUBLE));
        values.add(new CborBytesType(new byte[]{1, 2, 3}));
        values.add(null);
        entity.setCborPrimitiveList(values);
        Map<String, BeanEntity> map = new LinkedHashMap<>();
        BeanEntity child = new BeanEntity();
        child.setIntValue(1);
        map.put("child", child);
        entity.setBeanEntityMap(map);
        entity.setDecimalValue(new BigDecimal("12345678901234567890.12345678901234567890"));
        entity.setUriValue(URI.create("https://example.com/a"));
        return entity;
    }
}
