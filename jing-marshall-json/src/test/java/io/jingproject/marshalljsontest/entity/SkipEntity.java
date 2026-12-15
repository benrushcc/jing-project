package io.jingproject.marshalljsontest.entity;

import io.jingproject.marshall.MarshallAttr;
import io.jingproject.marshall.Marshallable;

@Marshallable
public final class SkipEntity {
    private int intValue;

    @MarshallAttr(skipDeserializing = true)
    private BeanEntity child;

    public int intValue() {
        return intValue;
    }

    public void setIntValue(int intValue) {
        this.intValue = intValue;
    }

    public BeanEntity child() {
        return child;
    }

    public void setChild(BeanEntity child) {
        this.child = child;
    }
}
