package io.jingproject.net;

public value record MultiplexerEvent(
        boolean readable,
        boolean writable,
        int data
) {
}
