package io.jingproject.marshalljson;

/**
 * A JSON string value.
 *
 * @param data the string content
 */
public value record JsonStrType(String data) implements JsonPrimitiveType {

    public JsonStrType {
        if (data == null) {
            throw new IllegalArgumentException("data must not be null");
        }
    }

}
