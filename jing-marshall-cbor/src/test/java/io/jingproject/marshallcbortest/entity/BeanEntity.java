package io.jingproject.marshallcbortest.entity;

import io.jingproject.marshall.Marshallable;
import io.jingproject.marshallcbor.CborPrimitiveType;

import java.math.BigDecimal;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Marshallable
public final class BeanEntity {
    private int intValue;
    private Long longValue;
    private String stringValue;
    private EnumEntity enumValue;
    private String[] stringArray;
    private List<CborPrimitiveType> cborPrimitiveList;
    private Map<String, BeanEntity> beanEntityMap;
    private BigDecimal decimalValue;
    private URI uriValue;

    public int intValue() {
        return intValue;
    }

    public void setIntValue(int intValue) {
        this.intValue = intValue;
    }

    public Long longValue() {
        return longValue;
    }

    public void setLongValue(Long longValue) {
        this.longValue = longValue;
    }

    public String stringValue() {
        return stringValue;
    }

    public void setStringValue(String stringValue) {
        this.stringValue = stringValue;
    }

    public EnumEntity enumValue() {
        return enumValue;
    }

    public void setEnumValue(EnumEntity enumValue) {
        this.enumValue = enumValue;
    }

    public String[] stringArray() {
        return stringArray;
    }

    public void setStringArray(String[] stringArray) {
        this.stringArray = stringArray;
    }

    public List<CborPrimitiveType> cborPrimitiveList() {
        return cborPrimitiveList;
    }

    public void setCborPrimitiveList(List<CborPrimitiveType> cborPrimitiveList) {
        this.cborPrimitiveList = cborPrimitiveList;
    }

    public Map<String, BeanEntity> beanEntityMap() {
        return beanEntityMap;
    }

    public void setBeanEntityMap(Map<String, BeanEntity> beanEntityMap) {
        this.beanEntityMap = beanEntityMap;
    }

    public BigDecimal decimalValue() {
        return decimalValue;
    }

    public void setDecimalValue(BigDecimal decimalValue) {
        this.decimalValue = decimalValue;
    }

    public URI uriValue() {
        return uriValue;
    }

    public void setUriValue(URI uriValue) {
        this.uriValue = uriValue;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof BeanEntity that &&
                intValue == that.intValue &&
                Objects.equals(longValue, that.longValue) &&
                Objects.equals(stringValue, that.stringValue) &&
                enumValue == that.enumValue &&
                Arrays.equals(stringArray, that.stringArray) &&
                Objects.equals(cborPrimitiveList, that.cborPrimitiveList) &&
                Objects.equals(beanEntityMap, that.beanEntityMap) &&
                Objects.equals(decimalValue, that.decimalValue) &&
                Objects.equals(uriValue, that.uriValue);
    }

    @Override
    public int hashCode() {
        return Objects.hash(intValue, longValue, stringValue, enumValue,
                Arrays.hashCode(stringArray), cborPrimitiveList, beanEntityMap, decimalValue, uriValue);
    }
}
