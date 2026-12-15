package io.jingproject.marshallcbortest.entity;

import io.jingproject.marshall.MarshallAttr;
import io.jingproject.marshall.Marshallable;

@Marshallable
public final class SkipEntity {
    private int intValue;

    @MarshallAttr(skipDeserializing = true)
    private RecursiveEntity child;

    public int intValue() {
        return intValue;
    }

    public void setIntValue(int intValue) {
        this.intValue = intValue;
    }

    public RecursiveEntity child() {
        return child;
    }

    public void setChild(RecursiveEntity child) {
        this.child = child;
    }
}
