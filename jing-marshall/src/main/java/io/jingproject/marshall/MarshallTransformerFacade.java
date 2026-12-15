package io.jingproject.marshall;

import io.jingproject.common.anno.ProcessorApi;

import java.lang.reflect.Array;

@ProcessorApi
public interface MarshallTransformerFacade {

    Class<?> transformerType();

    Class<?> customType();

    Class<?> builtinType();

    Object toCustom(Object o);

    Object toBuiltin(Object o);

    default Object[] toBuiltinArray(Object[] o) {
        if(o == null) {
            throw new IllegalArgumentException("custom array must not be null");
        }
        Object[] r = (Object[]) Array.newInstance(builtinType(), o.length);
        for(int i = 0; i < o.length; i++) {
            Object value = o[i];
            if(value != null) {
                r[i] = toBuiltin(value);
            }
        }
        return r;
    }

    default Object[] toCustomArray(Object[] o) {
        if(o == null) {
            throw new IllegalArgumentException("builtin array must not be null");
        }
        Object[] r = (Object[]) Array.newInstance(customType(), o.length);
        for(int i = 0; i < o.length; i++) {
            Object value = o[i];
            if(value != null) {
                r[i] = toCustom(value);
            }
        }
        return r;
    }
}
