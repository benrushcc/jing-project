package io.jingproject.marshallcbor;

import io.jingproject.common.ReadBuffer;
import io.jingproject.marshall.MarshallFacade;
import io.jingproject.marshall.Marshalls;

import java.util.Collection;
import java.util.Map;
import java.util.function.Supplier;

public final class CborDeserializer {
    public static final int INITIAL_SIZE = 4;
    public static final int MAX_SIZE = 4096;
    private final CborDeserializerOption option;

    public CborDeserializer(CborDeserializerOption option) {
        if (option == null) {
            throw new CborDeserializerException("option must not be null");
        }
        this.option = option;
    }

    public byte[] deserializeByteArray(ReadBuffer readBuffer) {
        CborDeserializerContext context = newContext(readBuffer);
        byte[] result = context.deserializeByteArray(context.getTopLevelByte());
        context.commit();
        return result;
    }

    public boolean[] deserializeBooleanArray(ReadBuffer readBuffer) {
        CborDeserializerContext context = newContext(readBuffer);
        boolean[] result = context.deserializeBooleanArray(context.getTopLevelByte());
        context.commit();
        return result;
    }

    public short[] deserializeShortArray(ReadBuffer readBuffer) {
        CborDeserializerContext context = newContext(readBuffer);
        short[] result = context.deserializeShortArray(context.getTopLevelByte());
        context.commit();
        return result;
    }

    public char[] deserializeCharArray(ReadBuffer readBuffer) {
        CborDeserializerContext context = newContext(readBuffer);
        char[] result = context.deserializeCharArray(context.getTopLevelByte());
        context.commit();
        return result;
    }

    public int[] deserializeIntArray(ReadBuffer readBuffer) {
        CborDeserializerContext context = newContext(readBuffer);
        int[] result = context.deserializeIntArray(context.getTopLevelByte());
        context.commit();
        return result;
    }

    public long[] deserializeLongArray(ReadBuffer readBuffer) {
        CborDeserializerContext context = newContext(readBuffer);
        long[] result = context.deserializeLongArray(context.getTopLevelByte());
        context.commit();
        return result;
    }

    public float[] deserializeFloatArray(ReadBuffer readBuffer) {
        CborDeserializerContext context = newContext(readBuffer);
        float[] result = context.deserializeFloatArray(context.getTopLevelByte());
        context.commit();
        return result;
    }

    public double[] deserializeDoubleArray(ReadBuffer readBuffer) {
        CborDeserializerContext context = newContext(readBuffer);
        double[] result = context.deserializeDoubleArray(context.getTopLevelByte());
        context.commit();
        return result;
    }

    @SuppressWarnings("unchecked")
    public <T> T deserializeMarshallableObject(Class<T> marshallableType, ReadBuffer readBuffer) {
        if (marshallableType == null) {
            throw new CborDeserializerException("marshallable type must not be null");
        }
        if (marshallableType.isEnum()) {
            throw new CborDeserializerException("enum cannot be directly deserialized");
        }
        MarshallFacade fc = Marshalls.beanMarshallFacade(marshallableType);
        if (fc == null) {
            throw new CborDeserializerException("type not marshallable : " + marshallableType.getName());
        }
        CborDeserializerContext context = newContext(readBuffer);
        context.checkObjStart(context.getTopLevelByte());
        CborDeserializerNode root = new CborDeserializerNode();
        root.initObj(fc, context.declaredCount());
        return (T) process(root, context);
    }

    @SuppressWarnings("unchecked")
    public <T> T[] deserializeArray(Class<T> componentType, ReadBuffer readBuffer) {
        if (componentType == null) {
            throw new CborDeserializerException("component type must not be null");
        }
        if (componentType.isPrimitive()) {
            throw new CborDeserializerException(
                    "primitive array shouldn't be used as parameters : " + componentType.getName());
        }
        if (componentType.isArray()) {
            throw new CborDeserializerException("multi dimensional array not supported : " + componentType.getName());
        }
        if (componentType.getTypeParameters().length > 0) {
            throw new CborDeserializerException("generic component type not supported : " + componentType.getName());
        }
        CborDeserializerContext context = newContext(readBuffer);
        byte firstByte = context.getTopLevelByte();
        Class<?> arrayType = componentType.arrayType();
        CborDeserializeFunc builtinDeserializeArrayFunc =
                CborDeserializerContext.builtinDeserializeArrayFunc(arrayType);
        if (builtinDeserializeArrayFunc != null) {
            CborDeserializeResult _ = builtinDeserializeArrayFunc.deserialize(firstByte, context);
            context.commit();
            return (T[]) context.obj();
        }
        CborDeserializeFunc customArrFunc = context.option().customArrFunc(arrayType);
        if (customArrFunc != null) {
            customArrFunc.deserialize(firstByte, context);
            context.commit();
            return (T[]) context.obj();
        }
        context.checkArrayStart(firstByte);
        CborDeserializerNode root = new CborDeserializerNode();
        CborDeserializeFunc func = context.valueDeserializeFunc(componentType);
        root.initArr(componentType, func, context.declaredCount());
        return (T[]) process(root, context);
    }

    @SuppressWarnings("unchecked")
    public <T> Collection<T> deserializeCol(Class<T> elementType, ReadBuffer readBuffer,
                                            Supplier<Collection<T>> supplier) {
        if (elementType == null) {
            throw new CborDeserializerException("element type must not be null");
        }
        if (supplier == null) {
            throw new CborDeserializerException("supplier must not be null");
        }
        if (elementType.isPrimitive()) {
            throw new CborDeserializerException(
                    "primitive type shouldn't be used as parameters : " + elementType.getName());
        }
        if (elementType.isArray() && elementType.getComponentType().isArray()) {
            throw new CborDeserializerException("multi dimensional array not supported : " + elementType.getName());
        }
        if (elementType.getTypeParameters().length > 0) {
            throw new CborDeserializerException("generic element type not supported : " + elementType.getName());
        }
        Collection<T> col = supplier.get();
        if (col == null) {
            throw new CborDeserializerException("supplied collection must not be null");
        }
        CborDeserializerContext context = newContext(readBuffer);
        context.checkArrayStart(context.getTopLevelByte());
        CborDeserializeFunc func = context.valueDeserializeFunc(elementType);
        CborDeserializerNode root = new CborDeserializerNode();
        root.initCol(col, elementType, func, context.declaredCount());
        return (Collection<T>) process(root, context);
    }

    @SuppressWarnings("unchecked")
    public <K, V> Map<K, V> deserializeMap(Class<K> keyType, Class<V> valueType, ReadBuffer readBuffer,
                                           Supplier<Map<K, V>> supplier) {
        if (keyType == null) {
            throw new CborDeserializerException("key type must not be null");
        }
        if (valueType == null) {
            throw new CborDeserializerException("value type must not be null");
        }
        if (supplier == null) {
            throw new CborDeserializerException("supplier must not be null");
        }
        if (keyType != CharSequence.class && keyType != String.class) {
            throw new CborDeserializerException("key type not supported : " + keyType.getName());
        }
        if (valueType.isPrimitive()) {
            throw new CborDeserializerException(
                    "primitive type shouldn't be used as parameters : " + valueType.getName());
        }
        if (valueType.isArray() && valueType.getComponentType().isArray()) {
            throw new CborDeserializerException("multi dimensional array not supported : " + valueType.getName());
        }
        if (valueType.getTypeParameters().length > 0) {
            throw new CborDeserializerException("generic value type are not supported : " + valueType.getName());
        }
        Map<K, V> map = supplier.get();
        if (map == null) {
            throw new CborDeserializerException("supplied map must not be null");
        }
        CborDeserializerContext context = newContext(readBuffer);
        context.checkObjStart(context.getTopLevelByte());
        CborDeserializeFunc func = context.valueDeserializeFunc(valueType);
        CborDeserializerNode root = new CborDeserializerNode();
        root.initMap(map, valueType, func, context.declaredCount());
        return (Map<K, V>) process(root, context);
    }

    private CborDeserializerContext newContext(ReadBuffer readBuffer) {
        if (readBuffer == null) {
            throw new CborDeserializerException("readBuffer must not be null");
        }
        return CborDeserializerContext.newContext(option, readBuffer);
    }

    private Object process(CborDeserializerNode root, CborDeserializerContext context) {
        CborDeserializerNode probed = nextNode(root, null, false, context);
        if (probed == null) {
            context.commit();
            return context.obj();
        }
        final int maxNestedSize = option.maxNestedSize();
        boolean hasValue = false;
        CborDeserializerNode[] nodes = new CborDeserializerNode[INITIAL_SIZE];
        nodes[0] = root;
        nodes[1] = probed;
        for(int p = 1; ; ) {
            if(p + 1 == nodes.length) {
                CborDeserializerNode[] newNodes = new CborDeserializerNode[Math.multiplyExact(nodes.length, 2)];
                System.arraycopy(nodes, 0, newNodes, 0, nodes.length);
                nodes = newNodes;
            }
            CborDeserializerNode next = nextNode(nodes[p], nodes[p + 1], hasValue, context);
            hasValue = (next == null);
            if(hasValue) {
                if(p-- == 0) {
                    context.commit();
                    return context.obj();
                }
            } else {
                if (++p == maxNestedSize) {
                    throw new CborDeserializerException("exceeded maximum nested size : " + maxNestedSize);
                }
                nodes[p] = next;
            }
        }
    }

    private static CborDeserializerNode nextNode(CborDeserializerNode current, CborDeserializerNode given,
                                                 boolean hasValue, CborDeserializerContext context) {
        return switch(current.process(hasValue, context)) {
            case Finish -> null;
            case NewMarshallable -> {
                Class<?> marshallableType = context.type();
                MarshallFacade fc = Marshalls.beanMarshallFacade(marshallableType);
                if(fc == null) {
                    throw new CborDeserializerException("type not marshallable : " + marshallableType.getName());
                }
                CborDeserializerNode r = given == null ? new CborDeserializerNode() : given;
                r.initObj(fc, context.declaredCount());
                yield r;
            }
            case NewArr -> {
                Class<?> componentType = context.type();
                CborDeserializeFunc func = context.valueDeserializeFunc(componentType);
                CborDeserializerNode r = given == null ? new CborDeserializerNode() : given;
                r.initArr(componentType, func, context.declaredCount());
                yield r;
            }
            case NewCol -> {
                Collection<?> col = (Collection<?>) context.obj();
                Class<?> elementType = context.type();
                CborDeserializeFunc func = context.valueDeserializeFunc(elementType);
                CborDeserializerNode r = given == null ? new CborDeserializerNode() : given;
                r.initCol(col, elementType, func, context.declaredCount());
                yield r;
            }
            case NewMap -> {
                Map<?, ?> map = (Map<?, ?>) context.obj();
                Class<?> valueType = context.type();
                CborDeserializeFunc func = context.valueDeserializeFunc(valueType);
                CborDeserializerNode r = given == null ? new CborDeserializerNode() : given;
                r.initMap(map, valueType, func, context.declaredCount());
                yield r;
            }
            case NewDummyObj -> {
                CborDeserializerNode r = given == null ? new CborDeserializerNode() : given;
                r.initDummyObj(context.declaredCount());
                yield r;
            }
            case NewDummyCol -> {
                CborDeserializerNode r = given == null ? new CborDeserializerNode() : given;
                r.initDummyCol(context.declaredCount());
                yield r;
            }
            default -> throw new CborDeserializerException("unexpected result");
        };
    }
}
