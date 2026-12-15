package io.jingproject.marshalljsontest.entity;

import io.jingproject.marshall.Marshallable;

import java.math.BigDecimal;

@Marshallable
public final class CustomArrayEntity {
    private BigDecimal[] values;

    public BigDecimal[] values() {
        return values;
    }

    public void setValues(BigDecimal[] values) {
        this.values = values;
    }
}
