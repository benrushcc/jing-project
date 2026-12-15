package io.jingproject.bindings;

import io.jingproject.ffm.Downcall;
import io.jingproject.ffm.FFM;

@FFM(libraryName = "jing_bindings", onLoad = "jing_net_init")
public interface NetBindings {
    @Downcall(methodName = "jing_connect_block_code", critical = true)
    int connectBlockCode();

    @Downcall(methodName = "jing_send_block_code", critical = true)
    int sendBlockCode();

    @Downcall(methodName = "jing_af_inet_code", critical = true)
    int afInetCode();

    @Downcall(methodName = "jing_af_inet6_code", critical = true)
    int afInet6Code();

    @Downcall(methodName = "jing_af_unix_code", critical = true)
    int afUnixCode();

    @Downcall(methodName = "jing_sol_socket_code", critical = true)
    int solSocketCode();

    @Downcall(methodName = "jing_sock_stream_code", critical = true)
    int sockStreamCode();

    @Downcall(methodName = "jing_sock_dgram_code", critical = true)
    int sockDgramCode();

    @Downcall(methodName = "jing_ipproto_tcp_code", critical = true)
    int ipprotoTcpCode();

    @Downcall(methodName = "jing_ipproto_udp_code", critical = true)
    int ipprotoUdpCode();

    @Downcall(methodName = "jing_ipproto_ipv6_code", critical = true)
    int ipprotoIpv6Code();

    @Downcall(methodName = "jing_so_reuseaddr_code", critical = true)
    int soReuseAddrCode();

    @Downcall(methodName = "jing_tcp_nodelay_code", critical = true)
    int tcpNoDelayCode();

    @Downcall(methodName = "jing_ipv6_v6only_code", critical = true)
    int ipv6OnlyCode();

    @Downcall(methodName = "jing_so_rcvbuf_code", critical = true)
    int soRcvbufCode();

    @Downcall(methodName = "jing_so_sndbuf_code", critical = true)
    int soSndbufCode();

    @Downcall(methodName = "jing_socket", critical = true)
    int socket(int domain, int type, int protocol);

    @Downcall(methodName = "jing_closesocket", critical = true)
    int closeSocket(int socket);

    @Downcall(methodName = "jing_set_sock_opt", critical = true)
    int setSockopt(int socket, int level, int opt, int val);

    @Downcall(methodName = "jing_get_err_opt", critical = true)
    int getErrOpt(int socket);

    @Downcall(methodName = "jing_set_nonblocking", critical = true)
    int setNonBlocking(int socket);

    @Downcall(methodName = "jing_bind", critical = true)
    int bind(int socket, long addr);

    @Downcall(methodName = "jing_listen", critical = true)
    int listen(int socket, int backlog);

    @Downcall(methodName = "jing_accept", critical = true)
    int accept(int socket, long addr);

    @Downcall(methodName = "jing_connect", critical = true)
    int connect(int socket, long addr);

    @Downcall(methodName = "jing_recv", critical = true)
    int recv(int socket, long buf, int len);

    @Downcall(methodName = "jing_send", critical = true)
    int send(int socket, long buf, int len);

    @Downcall(methodName = "jing_shutdown", critical = true)
    int shutdown(int socket);

    @Downcall(methodName = "jing_recvfrom", critical = true)
    int recvfrom(int socket, long buf, int len, long addr);

    @Downcall(methodName = "jing_sendto", critical = true)
    int sendto(int socket, long buf, int len, long addr);

    @Downcall(methodName = "jing_uds_len", critical = true)
    int udsLen();

    @Downcall(methodName = "jing_uds_bind", critical = true)
    int udsBind(int socket, long addr);

    @Downcall(methodName = "jing_uds_connect", critical = true)
    int udsConnect(int socket, long addr);

    @Downcall(methodName = "jing_uds_accept", critical = true)
    int udsAccept(int socket);
}
