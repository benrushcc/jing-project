package io.jingproject.marshallcbortest.transformers;

import io.jingproject.marshall.MarshallTransformer;
import io.jingproject.marshall.Transformable;
import io.jingproject.marshallcbor.CborText;

import java.net.URI;

@Transformable
public final class UriTransformer implements MarshallTransformer<URI, CborText> {

    @Override
    public CborText toBuiltin(URI customValue) {
        return new CborText(customValue.toString());
    }

    @Override
    public URI toCustom(CborText builtinValue) {
        return URI.create(builtinValue.value());
    }
}
