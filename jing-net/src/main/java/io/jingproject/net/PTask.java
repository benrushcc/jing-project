package io.jingproject.net;

public sealed interface PTask {

    record TsConf(int socket, int slot) implements PTask {

    }

    record TcConf(int socket, int slot) implements PTask {

    }

    record UConf(int socket, int slot) implements PTask {

    }

}
