package io.jingproject.marshallcbor;

// the scalar value types natively supported by the cbor serializer
public sealed interface CborPrimitiveType
        permits CborBool, CborInteger, CborFloat, CborText, CborBytesType {

}
