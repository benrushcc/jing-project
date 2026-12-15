package io.jingproject.net;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// marks a concrete NetHandler implementation for facade generation.
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.SOURCE)
public @interface NetHandlerable {
}
