package io.jingproject.net;

public interface NetHandlerFacade {
    Class<?> handlerType();

    Class<?> implType();

    int mask();

    NetHandler<?> newHandler(Ch ch);
}
