package io.jingproject.marshallcbortest.entity;

import io.jingproject.marshall.Marshallable;

import java.math.BigDecimal;
import java.net.URI;

@Marshallable
public final class CustomArrayEntity {
    private BigDecimal[] decimalValues;
    private URI[] uriValues;

    public BigDecimal[] decimalValues() {
        return decimalValues;
    }

    public void setDecimalValues(BigDecimal[] decimalValues) {
        this.decimalValues = decimalValues;
    }

    public URI[] uriValues() {
        return uriValues;
    }

    public void setUriValues(URI[] uriValues) {
        this.uriValues = uriValues;
    }
}
