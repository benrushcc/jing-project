#ifndef JING_NET_H
#define JING_NET_H

#include "jing_common.h"
#if defined(JING_OS_WINDOWS) && JING_OS_WINDOWS

#include <winsock2.h>

typedef SOCKET JING_SOCKET;
typedef int JING_SOCKLEN;
typedef int JING_SIZE;
#define JING_SETOPT_PTR(ptr) ((const char*) (ptr))
#define JING_GETOPT_PTR(ptr) ((char*) (ptr))
#define JING_INVALID_SOCKET INVALID_SOCKET
#define JING_SOCKET_ERROR SOCKET_ERROR
#define JING_SOCKET_TO_INT(s) ((int) (intptr_t) (s))
#define INT_TO_JING_SOCKET(s) ((JING_SOCKET) (intptr_t) (s))
#define JING_NET_ERR WSAGetLastError()
#define JING_CONN_BLOCK_CODE WSAEWOULDBLOCK
#define JING_SEND_BLOCK_CODE WSAEWOULDBLOCK
#define JING_ERR_INVAL WSAEINVAL
#define JING_ERR_AFNOSUPPORT WSAEAFNOSUPPORT

#else
#include <errno.h>
#include <sys/socket.h>

typedef int JING_SOCKET;
typedef socklen_t JING_SOCKLEN;
typedef size_t JING_SIZE;
#define JING_SETOPT_PTR(ptr) (ptr)
#define JING_GETOPT_PTR(ptr) (ptr)
#define JING_INVALID_SOCKET (-1)
#define JING_SOCKET_ERROR (-1)
#define JING_SOCKET_TO_INT(s) (s)
#define INT_TO_JING_SOCKET(s) (s)
#define JING_NET_ERR errno
#define JING_CONN_BLOCK_CODE EINPROGRESS
#define JING_SEND_BLOCK_CODE EAGAIN
#define JING_ERR_INVAL EINVAL
#define JING_ERR_AFNOSUPPORT EAFNOSUPPORT

#endif

typedef struct {
	int type;
	int port;
	char ip[120];
} jing_addr;

static_assert(sizeof(jing_addr) == 128, "jing_addr size mismatch");

JING_EXPORT_SYMBOL int jing_net_init(void);

JING_EXPORT_SYMBOL int jing_connect_block_code(void);

JING_EXPORT_SYMBOL int jing_send_block_code(void);

JING_EXPORT_SYMBOL int jing_af_inet_code(void);

JING_EXPORT_SYMBOL int jing_af_inet6_code(void);

JING_EXPORT_SYMBOL int jing_af_unix_code(void);

JING_EXPORT_SYMBOL int jing_sol_socket_code(void);

JING_EXPORT_SYMBOL int jing_sock_stream_code(void);

JING_EXPORT_SYMBOL int jing_sock_dgram_code(void);

JING_EXPORT_SYMBOL int jing_ipproto_tcp_code(void);

JING_EXPORT_SYMBOL int jing_ipproto_udp_code(void);

JING_EXPORT_SYMBOL int jing_ipproto_ipv6_code(void);

JING_EXPORT_SYMBOL int jing_so_reuseaddr_code(void);

JING_EXPORT_SYMBOL int jing_tcp_nodelay_code(void);

JING_EXPORT_SYMBOL int jing_ipv6_v6only_code(void);

JING_EXPORT_SYMBOL int jing_so_rcvbuf_code(void);

JING_EXPORT_SYMBOL int jing_so_sndbuf_code(void);

JING_EXPORT_SYMBOL int jing_socket(int domain, int type, int protocol);

JING_EXPORT_SYMBOL int jing_closesocket(int socket);

JING_EXPORT_SYMBOL int jing_set_sock_opt(int socket, int level, int opt,
                                         int val);

JING_EXPORT_SYMBOL int jing_get_err_opt(int socket);

JING_EXPORT_SYMBOL int jing_set_nonblocking(int socket);

JING_EXPORT_SYMBOL int jing_bind(int socket, const jing_addr* addr);

JING_EXPORT_SYMBOL int jing_listen(int socket, int backlog);

JING_EXPORT_SYMBOL int jing_accept(int socket, jing_addr* addr);

JING_EXPORT_SYMBOL int jing_connect(int socket, const jing_addr* addr);

JING_EXPORT_SYMBOL int jing_recv(int socket, char* buf, int len);

JING_EXPORT_SYMBOL int jing_send(int socket, const char* buf, int len);

JING_EXPORT_SYMBOL int jing_shutdown(int socket);

JING_EXPORT_SYMBOL int jing_recvfrom(int socket, char* buf, int len,
                                     jing_addr* addr);

JING_EXPORT_SYMBOL int jing_sendto(int socket, const char* buf, int len,
                                   const jing_addr* addr);

JING_EXPORT_SYMBOL int jing_uds_len(void);

JING_EXPORT_SYMBOL int jing_uds_bind(int socket, const char* addr);

JING_EXPORT_SYMBOL int jing_uds_connect(int socket, const char* addr);

JING_EXPORT_SYMBOL int jing_uds_accept(int socket);

#endif
