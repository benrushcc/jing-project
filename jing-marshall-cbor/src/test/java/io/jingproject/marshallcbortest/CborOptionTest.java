package io.jingproject.marshallcbortest;

import io.jingproject.common.HeapReadBuffer;
import io.jingproject.common.HeapWriteBuffer;
import io.jingproject.marshallcbor.CborDeserializer;
import io.jingproject.marshallcbor.CborDeserializerException;
import io.jingproject.marshallcbor.CborDeserializerOption;
import io.jingproject.marshallcbor.CborSerializer;
import io.jingproject.marshallcbor.CborSerializerException;
import io.jingproject.marshallcbor.CborSerializerOption;
import io.jingproject.marshallcbortest.entity.BeanEntity;
import io.jingproject.marshallcbortest.entity.RecursiveEntity;
import io.jingproject.marshallcbortest.entity.SkipEntity;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public class CborOptionTest {
    private static final int SIZE = 1024;
    private static final CborSerializer SERIALIZER = new CborSerializer(CborSerializerOption.defaultOption());
    private static final CborDeserializer DESERIALIZER = new CborDeserializer(CborDeserializerOption.defaultOption());
    private static final CborSerializer NULL_SERIALIZER = new CborSerializer(
            CborSerializerOption.builder().setSerializeNull(true).build());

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
    public void testObjectNullPolicy() {
        RecursiveEntity entity = new RecursiveEntity();
        entity.setValue(1);
        HeapWriteBuffer writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeMarshallableObject(entity, writeBuffer);
        Assertions.assertArrayEquals(hex("bf6576616c756501ff"), writeBuffer.toByteArray());

        writeBuffer = new HeapWriteBuffer(SIZE);
        NULL_SERIALIZER.serializeMarshallableObject(entity, writeBuffer);
        Assertions.assertArrayEquals(hex("a36576616c756501646c656674f6657269676874f6"),
                writeBuffer.toByteArray());
    }

    @Test
    public void testMapConstraints() {
        Map<String, Integer> map = new LinkedHashMap<>();
        map.put("a", 1);
        map.put("b", null);
        CborSerializerException ex = Assertions.assertThrows(CborSerializerException.class,
                () -> SERIALIZER.serializeMap(map, String.class, Integer.class, new HeapWriteBuffer(SIZE)));
        Assertions.assertEquals("map value must not be null", ex.getMessage());

        ex = Assertions.assertThrows(CborSerializerException.class,
                () -> NULL_SERIALIZER.serializeMap(map, String.class, Integer.class, new HeapWriteBuffer(SIZE)));
        Assertions.assertEquals("map value must not be null", ex.getMessage());

        map.clear();
        map.put(null, 1);
        ex = Assertions.assertThrows(CborSerializerException.class,
                () -> SERIALIZER.serializeMap(map, String.class, Integer.class, new HeapWriteBuffer(SIZE)));
        Assertions.assertEquals("map key must not be null", ex.getMessage());

        CborDeserializerException dex = Assertions.assertThrows(CborDeserializerException.class,
                () -> DESERIALIZER.deserializeMap(String.class, Integer.class,
                        new HeapReadBuffer(hex("a16162f6")), HashMap::new));
        Assertions.assertEquals("map value must not be null", dex.getMessage());

        dex = Assertions.assertThrows(CborDeserializerException.class,
                () -> DESERIALIZER.deserializeMap(String.class, Integer.class,
                        new HeapReadBuffer(hex("a2616101616102")), HashMap::new));
        Assertions.assertEquals("duplicate key : a", dex.getMessage());
    }

    @Test
    public void testEnsureAllFieldsPresent() {
        BeanEntity actual = DESERIALIZER.deserializeMarshallableObject(BeanEntity.class,
                new HeapReadBuffer(hex("a168696e7456616c756501")));
        Assertions.assertEquals(1, actual.intValue());

        CborDeserializer strict = new CborDeserializer(
                CborDeserializerOption.builder().setEnsureAllFieldsPresent(true).build());
        CborDeserializerException ex = Assertions.assertThrows(CborDeserializerException.class,
                () -> strict.deserializeMarshallableObject(BeanEntity.class,
                        new HeapReadBuffer(hex("a168696e7456616c756501"))));
        Assertions.assertEquals("missing field : longValue", ex.getMessage());
    }

    @Test
    public void testLimits() {
        CborDeserializerException ex = Assertions.assertThrows(CborDeserializerException.class,
                () -> DESERIALIZER.deserializeIntArray(new HeapReadBuffer(hex("9907d0"))));
        Assertions.assertEquals("too many array elements, exceeded limit : 2000", ex.getMessage());

        ex = Assertions.assertThrows(CborDeserializerException.class,
                () -> DESERIALIZER.deserializeMap(String.class, Integer.class,
                        new HeapReadBuffer(hex("b900c9")), HashMap::new));
        Assertions.assertEquals("too many map elements, exceeded limit : 201", ex.getMessage());

        ex = Assertions.assertThrows(CborDeserializerException.class,
                () -> DESERIALIZER.deserializeArray(String.class,
                        new HeapReadBuffer(hex("817a00010000"))));
        Assertions.assertEquals("string length exceeds limit : 65536", ex.getMessage());
    }

    @Test
    public void testSkipDeserializing() {
        SkipEntity entity = new SkipEntity();
        entity.setIntValue(1);
        entity.setChild(RecursiveEntity.createRecursiveEntity(2));
        HeapWriteBuffer writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeMarshallableObject(entity, writeBuffer);
        SkipEntity actual = DESERIALIZER.deserializeMarshallableObject(SkipEntity.class,
                new HeapReadBuffer(writeBuffer.toByteArray()));
        Assertions.assertEquals(1, actual.intValue());
        Assertions.assertNull(actual.child());

        CborDeserializer strict = new CborDeserializer(
                CborDeserializerOption.builder().setEnsureAllFieldsPresent(true).build());
        SkipEntity withoutChild = new SkipEntity();
        withoutChild.setIntValue(1);
        writeBuffer = new HeapWriteBuffer(SIZE);
        SERIALIZER.serializeMarshallableObject(withoutChild, writeBuffer);
        actual = strict.deserializeMarshallableObject(SkipEntity.class,
                new HeapReadBuffer(writeBuffer.toByteArray()));
        Assertions.assertEquals(1, actual.intValue());
        Assertions.assertNull(actual.child());
    }
}
