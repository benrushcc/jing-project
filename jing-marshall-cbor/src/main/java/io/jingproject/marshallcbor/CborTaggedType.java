package io.jingproject.marshallcbor;

// a CBOR tag (major type 6) and its scalar payload.
// this is the optional transformer builtin used to preserve a tag number.
// the tag is encoded as an unsigned 64-bit CBOR argument; java long is used
// as the bit container, so negative values represent tag numbers with the high bit set.
// this type is not a CborPrimitiveType; the payload must be one of the scalar
// implementations. containers and nested tags are not supported.
// the framework treats the tag number as opaque; the transformer is responsible
// for validating known tag numbers and payload shapes.
// tags whose content is not a scalar, for example tag 4, are not represented by this type.
// the top-level self-describe tag 55799 is handled by CborDeserializer separately.
public value record CborTaggedType(long tag, CborPrimitiveType value) {

    public CborTaggedType {
        if (value == null) {
            throw new IllegalArgumentException("value must not be null");
        }
    }
}
