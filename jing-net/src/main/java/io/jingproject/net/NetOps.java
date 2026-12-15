package io.jingproject.net;

import io.jingproject.bindings.NetBindings;
import io.jingproject.ffm.Libs;

import java.util.Objects;

public final class NetOps {
    private static final NetBindings NET_BINDINGS =
            Objects.requireNonNull(Libs.impl(NetBindings.class), "cannot initialize net bindings");
    private static final int CONNECT_BLOCK_CODE = NET_BINDINGS.connectBlockCode();
    private static final int SEND_BLOCK_CODE = NET_BINDINGS.sendBlockCode();
    private static final int AF_INET_CODE = NET_BINDINGS.afInetCode();
    private static final int AF_INET6_CODE = NET_BINDINGS.afInet6Code();
    private static final int AF_UNIX_CODE = NET_BINDINGS.afUnixCode();
    private static final int SOL_SOCKET_CODE = NET_BINDINGS.solSocketCode();
    private static final int SOCK_STREAM_CODE = NET_BINDINGS.sockStreamCode();
    private static final int SOCK_DGRAM_CODE = NET_BINDINGS.sockDgramCode();
    private static final int IPPROTO_TCP_CODE = NET_BINDINGS.ipprotoTcpCode();
    private static final int IPPROTO_UDP_CODE = NET_BINDINGS.ipprotoUdpCode();
    private static final int IPPROTO_IPV6_CODE = NET_BINDINGS.ipprotoIpv6Code();
    private static final int SO_REUSEADDR_CODE = NET_BINDINGS.soReuseAddrCode();
    private static final int TCP_NODELAY_CODE = NET_BINDINGS.tcpNoDelayCode();
    private static final int IPV6_V6ONLY_CODE = NET_BINDINGS.ipv6OnlyCode();
    private static final int SO_RCVBUF_CODE = NET_BINDINGS.soRcvbufCode();
    private static final int SO_SNDBUF_CODE = NET_BINDINGS.soSndbufCode();
    private static final int UDS_LEN = NET_BINDINGS.udsLen();

    private NetOps() {
        throw new UnsupportedOperationException("utility class");
    }

    public static int connectBlockCode() {
        return CONNECT_BLOCK_CODE;
    }

    public static int sendBlockCode() {
        return SEND_BLOCK_CODE;
    }

    public static int afInetCode() {
        return AF_INET_CODE;
    }

    public static int afInet6Code() {
        return AF_INET6_CODE;
    }

    public static int afUnixCode() {
        return AF_UNIX_CODE;
    }

    public static int solSocketCode() {
        return SOL_SOCKET_CODE;
    }

    public static int sockStreamCode() {
        return SOCK_STREAM_CODE;
    }

    public static int sockDgramCode() {
        return SOCK_DGRAM_CODE;
    }

    public static int ipprotoTcpCode() {
        return IPPROTO_TCP_CODE;
    }

    public static int ipprotoUdpCode() {
        return IPPROTO_UDP_CODE;
    }

    public static int ipprotoIpv6Code() {
        return IPPROTO_IPV6_CODE;
    }

    public static int soReuseAddrCode() {
        return SO_REUSEADDR_CODE;
    }

    public static int tcpNoDelayCode() {
        return TCP_NODELAY_CODE;
    }

    public static int ipv6OnlyCode() {
        return IPV6_V6ONLY_CODE;
    }

    public static int soRcvbufCode() {
        return SO_RCVBUF_CODE;
    }

    public static int soSndbufCode() {
        return SO_SNDBUF_CODE;
    }

    public static int socket(int domain, int type, int protocol) {
        return NET_BINDINGS.socket(domain, type, protocol);
    }

    public static int closeSocket(int socket) {
        return NET_BINDINGS.closeSocket(socket);
    }

    public static int setSockopt(int socket, int level, int opt, int val) {
        return NET_BINDINGS.setSockopt(socket, level, opt, val);
    }

    public static int getErrOpt(int socket) {
        return NET_BINDINGS.getErrOpt(socket);
    }

    public static int setNonBlocking(int socket) {
        return NET_BINDINGS.setNonBlocking(socket);
    }

    public static int bind(int socket, long addr) {
        return NET_BINDINGS.bind(socket, addr);
    }

    public static int listen(int socket, int backlog) {
        return NET_BINDINGS.listen(socket, backlog);
    }

    public static int accept(int socket, long addr) {
        return NET_BINDINGS.accept(socket, addr);
    }

    public static int connect(int socket, long addr) {
        return NET_BINDINGS.connect(socket, addr);
    }

    public static int recv(int socket, long buf, int len) {
        return NET_BINDINGS.recv(socket, buf, len);
    }

    public static int send(int socket, long buf, int len) {
        return NET_BINDINGS.send(socket, buf, len);
    }

    // shuts down only the tcp write side and leaves the read side active until peer close or timeout.
    public static int shutdownWrite(int socket) {
        return NET_BINDINGS.shutdown(socket);
    }

    public static int recvfrom(int socket, long buf, int len, long addr) {
        return NET_BINDINGS.recvfrom(socket, buf, len, addr);
    }

    public static int sendto(int socket, long buf, int len, long addr) {
        return NET_BINDINGS.sendto(socket, buf, len, addr);
    }

    public static int udsLen() {
        return UDS_LEN;
    }

    public static int udsBind(int socket, long addr) {
        return NET_BINDINGS.udsBind(socket, addr);
    }

    public static int udsConnect(int socket, long addr) {
        return NET_BINDINGS.udsConnect(socket, addr);
    }

    public static int udsAccept(int socket) {
        return NET_BINDINGS.udsAccept(socket);
    }
}
