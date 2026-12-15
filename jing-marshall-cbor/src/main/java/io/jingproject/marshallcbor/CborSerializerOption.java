package io.jingproject.marshallcbor;

import io.jingproject.marshall.MarshallTransformerFacade;
import io.jingproject.marshall.Marshalls;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class CborSerializerOption {
    private static final CborSerializerOption DEFAULT_OPTION = CborSerializerOption.builder().build();

    private final Map<Class<?>, CborSerializeFunc> customFuncMap;
    private final Map<Class<?>, CborSerializeFunc> customArrFuncMap;
    private final boolean serializeNull;
    private final int maxNestedSize;

    private CborSerializerOption(Map<Class<?>, CborSerializeFunc> customFuncMap,
                                 Map<Class<?>, CborSerializeFunc> customArrFuncMap,
                                 boolean serializeNull, int maxNestedSize) {
        this.customFuncMap = customFuncMap;
        this.customArrFuncMap = customArrFuncMap;
        this.serializeNull = serializeNull;
        this.maxNestedSize = maxNestedSize;
    }

    public static CborSerializerOption defaultOption() {
        return DEFAULT_OPTION;
    }

    public static Builder builder() {
        return new Builder();
    }

    public CborSerializeFunc customFunc(Class<?> type) {
        return customFuncMap.get(type);
    }

    public CborSerializeFunc customArrFunc(Class<?> arrType) {
        return customArrFuncMap.get(arrType);
    }

    public boolean serializeNull() {
        return serializeNull;
    }

    public int maxNestedSize() {
        return maxNestedSize;
    }

    public static class Builder {
        private final List<MarshallTransformerFacade> tfcs = new ArrayList<>();
        private boolean serializeNull = false;
        private int maxNestedSize = 64;

        public Builder setTransformerClasses(Class<?>... transformerClasses) {
            if (transformerClasses == null || transformerClasses.length == 0) {
                throw new CborSerializerException("transformers must not be null or empty");
            }
            for (Class<?> c : transformerClasses) {
                if (c == null) {
                    throw new CborSerializerException("transformer must not be null");
                }
                MarshallTransformerFacade tfc = Marshalls.marshallTransformerFacade(c);
                if (tfc == null) {
                    throw new CborSerializerException("transformer not found : " + c.getName());
                }
                Class<?> customType = tfc.customType();
                for (MarshallTransformerFacade m : tfcs) {
                    if (m.customType().equals(customType)) {
                        throw new CborSerializerException("custom type already exists : " + customType.getName());
                    }
                }
                // builtin mappings always win; a transformer may not override them
                if (CborSerializerContext.builtinSerializeObjFunc(customType) != null
                        || CborSerializerContext.builtinSerializeArrayFunc(customType) != null) {
                    throw new CborSerializerException("cannot override builtin type : " + customType.getName());
                }
                // custom types have value semantics, which is feasible for enums,
                // but not for marshallable beans
                if (Marshalls.beanMarshallFacade(customType) != null) {
                    throw new CborSerializerException("custom type can not be marshallable : " + customType.getName());
                }
                // a transformer must map to a cbor scalar or a tag wrapping a scalar
                Class<?> builtinType = tfc.builtinType();
                if (builtinType != CborTaggedType.class
                        && !CborPrimitiveType.class.isAssignableFrom(builtinType)) {
                    throw new CborSerializerException(
                            "builtinType must be CborPrimitiveType or CborTaggedType : "
                                    + builtinType.getName());
                }
                tfcs.add(tfc);
            }
            return this;
        }

        public Builder setSerializeNull(boolean serializeNull) {
            this.serializeNull = serializeNull;
            return this;
        }

        public Builder setMaxNestedSize(int maxNestedSize) {
            if (maxNestedSize < CborSerializer.INITIAL_SIZE || maxNestedSize > CborSerializer.MAX_SIZE) {
                throw new CborSerializerException("maxNestedSize out of range : " + maxNestedSize);
            }
            this.maxNestedSize = maxNestedSize;
            return this;
        }

        public CborSerializerOption build() {
            Map<Class<?>, CborSerializeFunc> customFuncMap = new HashMap<>();
            Map<Class<?>, CborSerializeFunc> customArrFuncMap = new HashMap<>();
            for (MarshallTransformerFacade tfc : tfcs) {
                if (tfc.builtinType() == CborTaggedType.class) {
                    customFuncMap.put(tfc.customType(), (o, c) -> {
                        c.serializeCborTaggedType((CborTaggedType) tfc.toBuiltin(o));
                        return CborSerializeResult.Continue;
                    });
                    customArrFuncMap.put(tfc.customType().arrayType(), (o, c) -> {
                        c.serializeCborTaggedTypeArray((CborTaggedType[]) tfc.toBuiltinArray((Object[]) o));
                        return CborSerializeResult.Continue;
                    });
                } else {
                    customFuncMap.put(tfc.customType(), (o, c) -> {
                        c.serializeCborPrimitiveType((CborPrimitiveType) tfc.toBuiltin(o));
                        return CborSerializeResult.Continue;
                    });
                    customArrFuncMap.put(tfc.customType().arrayType(), (o, c) -> {
                        c.serializeCborPrimitiveTypeArray((CborPrimitiveType[]) tfc.toBuiltinArray((Object[]) o));
                        return CborSerializeResult.Continue;
                    });
                }
            }
            return new CborSerializerOption(Map.copyOf(customFuncMap), Map.copyOf(customArrFuncMap),
                    serializeNull, maxNestedSize);
        }
    }
}
