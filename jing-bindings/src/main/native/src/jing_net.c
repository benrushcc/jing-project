#include "jing_net.h"
#if defined(JING_OS_WINDOWS) && JING_OS_WINDOWS
#include <WS2tcpip.h>
#include <afunix.h>
#else
#include <unistd.h>
#include <fcntl.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <arpa/inet.h>
#include <sys/un.h>
#endif

int jing_net_init(void) {
#if defined(JING_OS_WINDOWS) && JING_OS_WINDOWS
	WSADATA wsa_data;
	return WSAStartup(MAKEWORD(2, 2), &wsa_data);
#else
	return 0;
#endif
}

int jing_connect_block_code(void) {
	return JING_CONN_BLOCK_CODE;
}

int jing_send_block_code(void) {
	return JING_SEND_BLOCK_CODE;
}

int jing_af_inet_code(void) {
	return AF_INET;
}

int jing_af_inet6_code(void) {
	return AF_INET6;
}

int jing_af_unix_code(void) {
	return AF_UNIX;
}

int jing_sol_socket_code(void) {
	return SOL_SOCKET;
}

int jing_sock_stream_code(void) {
	return SOCK_STREAM;
}

int jing_sock_dgram_code(void) {
	return SOCK_DGRAM;
}

int jing_ipproto_tcp_code(void) {
	return IPPROTO_TCP;
}

int jing_ipproto_udp_code(void) {
	return IPPROTO_UDP;
}

int jing_ipproto_ipv6_code(void) {
	return IPPROTO_IPV6;
}

int jing_so_reuseaddr_code(void) {
	return SO_REUSEADDR;
}

int jing_tcp_nodelay_code(void) {
	return TCP_NODELAY;
}

int jing_ipv6_v6only_code(void) {
	return IPV6_V6ONLY;
}

int jing_so_rcvbuf_code(void) {
	return SO_RCVBUF;
}

int jing_so_sndbuf_code(void) {
	return SO_SNDBUF;
}

int jing_socket(int domain, int type, int protocol) {
	JING_SOCKET r = socket(domain, type, protocol);
	if (JING_UNLIKELY(r == JING_INVALID_SOCKET)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return JING_SOCKET_TO_INT(r);
}

int jing_closesocket(int socket) {
#if defined(JING_OS_WINDOWS) && JING_OS_WINDOWS
	int r = closesocket(INT_TO_JING_SOCKET(socket));
#else
	int r = close(INT_TO_JING_SOCKET(socket));
#endif
	if (JING_UNLIKELY(r == JING_SOCKET_ERROR)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return r;
}

// shuts down only the write side so the read side remains active until peer
// close or timeout.
int jing_shutdown(int socket) {
#if defined(JING_OS_WINDOWS) && JING_OS_WINDOWS
	int r = shutdown(INT_TO_JING_SOCKET(socket), SD_SEND);
#else
	int r = shutdown(INT_TO_JING_SOCKET(socket), SHUT_WR);
#endif
	if (JING_UNLIKELY(r == JING_SOCKET_ERROR)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return r;
}

int jing_set_sock_opt(int socket, int level, int opt, int val) {
	JING_SOCKLEN optlen = (JING_SOCKLEN) sizeof(int);
	int r               = setsockopt(INT_TO_JING_SOCKET(socket), level, opt,
	                                 JING_SETOPT_PTR(&val), optlen);
	if (JING_UNLIKELY(r == JING_SOCKET_ERROR)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return r;
}

int jing_get_err_opt(int socket) {
	int v               = 0;
	JING_SOCKLEN optlen = (JING_SOCKLEN) sizeof(v);
	int r = getsockopt(INT_TO_JING_SOCKET(socket), SOL_SOCKET, SO_ERROR,
	                   JING_GETOPT_PTR(&v), &optlen);
	if (JING_UNLIKELY(r == JING_SOCKET_ERROR)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return v;
}

int jing_set_nonblocking(int socket) {
#if defined(JING_OS_WINDOWS) && JING_OS_WINDOWS
	u_long yes = 1;
	int r      = ioctlsocket(INT_TO_JING_SOCKET(socket), FIONBIO, &yes);
	if (JING_UNLIKELY(r == JING_SOCKET_ERROR)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return r;
#else
	int flag = fcntl(INT_TO_JING_SOCKET(socket), F_GETFL, 0);
	if (JING_UNLIKELY(flag == -1)) {
		int err = JING_NET_ERR;
		return -err;
	}
	if (flag & O_NONBLOCK) {
		return 0;
	}
	int r = fcntl(INT_TO_JING_SOCKET(socket), F_SETFL, flag | O_NONBLOCK);
	if (JING_UNLIKELY(r == -1)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return r;
#endif
}

int jing_bind(int socket, const jing_addr* addr) {
	struct sockaddr_storage ss = {0};
	JING_SOCKLEN ss_len;
	if (addr->type == AF_INET) {
		struct sockaddr_in* ipv4 = (struct sockaddr_in*) &ss;
		ipv4->sin_family         = AF_INET;
		ipv4->sin_port           = htons((u_short) addr->port);
		if (addr->ip[0] == '\0') {
			ipv4->sin_addr.s_addr = htonl(INADDR_ANY);
		} else {
			int r = inet_pton(AF_INET, addr->ip, &ipv4->sin_addr);
			if (JING_UNLIKELY(r == -1)) {
				int err = JING_NET_ERR;
				return -err;
			}
			if (JING_UNLIKELY(r == 0)) {
				return -JING_ERR_INVAL;
			}
		}
		ss_len = (JING_SOCKLEN) sizeof(*ipv4);
	} else if (addr->type == AF_INET6) {
		struct sockaddr_in6* ipv6 = (struct sockaddr_in6*) &ss;
		ipv6->sin6_family         = AF_INET6;
		ipv6->sin6_port           = htons((u_short) addr->port);
		if (addr->ip[0] == '\0') {
			ipv6->sin6_addr = in6addr_any;
		} else {
			int r = inet_pton(AF_INET6, addr->ip, &ipv6->sin6_addr);
			if (JING_UNLIKELY(r == -1)) {
				int err = JING_NET_ERR;
				return -err;
			}
			if (JING_UNLIKELY(r == 0)) {
				return -JING_ERR_INVAL;
			}
		}
		ss_len = (JING_SOCKLEN) sizeof(*ipv6);
	} else {
		return -JING_ERR_AFNOSUPPORT;
	}
	int r =
	    bind(INT_TO_JING_SOCKET(socket), (const struct sockaddr*) &ss, ss_len);
	if (JING_UNLIKELY(r == JING_SOCKET_ERROR)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return r;
}

int jing_listen(int socket, int backlog) {
	if (backlog <= 0) {
		backlog = SOMAXCONN;
	}
	int r = listen(INT_TO_JING_SOCKET(socket), backlog);
	if (JING_UNLIKELY(r == JING_SOCKET_ERROR)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return r;
}

int jing_accept(int socket, jing_addr* addr) {
	struct sockaddr_storage ss = {0};
	JING_SOCKLEN ss_len        = (JING_SOCKLEN) sizeof(ss);
	JING_SOCKET conn =
	    accept(INT_TO_JING_SOCKET(socket), (struct sockaddr*) &ss, &ss_len);
	if (JING_UNLIKELY(conn == JING_INVALID_SOCKET)) {
		int err = JING_NET_ERR;
		return -err;
	}
	addr->type = AF_UNSPEC;
	addr->port = 0;
	memset(addr->ip, 0, sizeof(addr->ip));
	if (ss.ss_family == AF_INET) {
		const struct sockaddr_in* ipv4 = (const struct sockaddr_in*) &ss;
		if (inet_ntop(AF_INET, &ipv4->sin_addr, addr->ip, sizeof(addr->ip)) !=
		    NULL) {
			addr->port = (int) ntohs(ipv4->sin_port);
		}
		addr->type = AF_INET;
	} else if (ss.ss_family == AF_INET6) {
		const struct sockaddr_in6* ipv6 = (const struct sockaddr_in6*) &ss;
		if (IN6_IS_ADDR_V4MAPPED(&ipv6->sin6_addr)) {
			struct in_addr v4;
			memcpy(&v4, &ipv6->sin6_addr.s6_addr[12], 4);
			if (inet_ntop(AF_INET, &v4, addr->ip, sizeof(addr->ip)) != NULL) {
				addr->port = (int) ntohs(ipv6->sin6_port);
			}
			addr->type = AF_INET;
		} else {
			if (inet_ntop(AF_INET6, &ipv6->sin6_addr, addr->ip,
			              sizeof(addr->ip)) != NULL) {
				addr->port = (int) ntohs(ipv6->sin6_port);
			}
			addr->type = AF_INET6;
		}
	}
	return JING_SOCKET_TO_INT(conn);
}

int jing_connect(int socket, const jing_addr* addr) {
	struct sockaddr_storage ss = {0};
	JING_SOCKLEN ss_len;
	if (addr->type == AF_INET) {
		struct sockaddr_in* ipv4 = (struct sockaddr_in*) &ss;
		ipv4->sin_family         = AF_INET;
		ipv4->sin_port           = htons((u_short) addr->port);
		int r = inet_pton(AF_INET, addr->ip, &ipv4->sin_addr);
		if (JING_UNLIKELY(r == -1)) {
			int err = JING_NET_ERR;
			return -err;
		}
		if (JING_UNLIKELY(r == 0)) {
			return -JING_ERR_INVAL;
		}
		ss_len = (JING_SOCKLEN) sizeof(*ipv4);
	} else if (addr->type == AF_INET6) {
		struct sockaddr_in6* ipv6 = (struct sockaddr_in6*) &ss;
		ipv6->sin6_family         = AF_INET6;
		ipv6->sin6_port           = htons((uint16_t) addr->port);
		int r = inet_pton(AF_INET6, addr->ip, &ipv6->sin6_addr);
		if (JING_UNLIKELY(r == -1)) {
			int err = JING_NET_ERR;
			return -err;
		}
		if (JING_UNLIKELY(r == 0)) {
			return -JING_ERR_INVAL;
		}
		ss_len = (JING_SOCKLEN) sizeof(*ipv6);
	} else {
		return -JING_ERR_AFNOSUPPORT;
	}
	int r = connect(INT_TO_JING_SOCKET(socket), (const struct sockaddr*) &ss,
	                ss_len);
	if (JING_UNLIKELY(r == JING_SOCKET_ERROR)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return r;
}

int jing_recv(int socket, char* buf, int len) {
	int r = (int) recv(INT_TO_JING_SOCKET(socket), buf, (JING_SIZE) len, 0);
	if (JING_UNLIKELY(r == JING_SOCKET_ERROR)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return r;
}

int jing_send(int socket, const char* buf, int len) {
	int r = (int) send(INT_TO_JING_SOCKET(socket), buf, (JING_SIZE) len, 0);
	if (JING_UNLIKELY(r == JING_SOCKET_ERROR)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return r;
}

int jing_recvfrom(int socket, char* buf, int len, jing_addr* addr) {
	struct sockaddr_storage ss = {0};
	JING_SOCKLEN ss_len        = (JING_SOCKLEN) sizeof(ss);
	int r = (int) recvfrom(INT_TO_JING_SOCKET(socket), buf, (JING_SIZE) len, 0,
	                       (struct sockaddr*) &ss, &ss_len);
	if (JING_UNLIKELY(r == JING_SOCKET_ERROR)) {
		int err = JING_NET_ERR;
		return -err;
	}
	addr->type = AF_UNSPEC;
	addr->port = 0;
	memset(addr->ip, 0, sizeof(addr->ip));
	if (ss.ss_family == AF_INET) {
		const struct sockaddr_in* ipv4 = (const struct sockaddr_in*) &ss;
		if (inet_ntop(AF_INET, &ipv4->sin_addr, addr->ip, sizeof(addr->ip)) !=
		    NULL) {
			addr->port = (int) ntohs(ipv4->sin_port);
		}
		addr->type = AF_INET;
	} else if (ss.ss_family == AF_INET6) {
		const struct sockaddr_in6* ipv6 = (const struct sockaddr_in6*) &ss;
		if (IN6_IS_ADDR_V4MAPPED(&ipv6->sin6_addr)) {
			struct in_addr v4;
			memcpy(&v4, &ipv6->sin6_addr.s6_addr[12], 4);
			if (inet_ntop(AF_INET, &v4, addr->ip, sizeof(addr->ip)) != NULL) {
				addr->port = (int) ntohs(ipv6->sin6_port);
			}
			addr->type = AF_INET;
		} else {
			if (inet_ntop(AF_INET6, &ipv6->sin6_addr, addr->ip,
			              sizeof(addr->ip)) != NULL) {
				addr->port = (int) ntohs(ipv6->sin6_port);
			}
			addr->type = AF_INET6;
		}
	}
	return r;
}

int jing_sendto(int socket, const char* buf, int len, const jing_addr* addr) {
	struct sockaddr_storage ss = {0};
	JING_SOCKLEN ss_len;
	if (addr->type == AF_INET) {
		struct sockaddr_in* ipv4 = (struct sockaddr_in*) &ss;
		ipv4->sin_family         = AF_INET;
		ipv4->sin_port           = htons((uint16_t) addr->port);
		int r = inet_pton(AF_INET, addr->ip, &ipv4->sin_addr);
		if (JING_UNLIKELY(r == -1)) {
			int err = JING_NET_ERR;
			return -err;
		}
		if (JING_UNLIKELY(r == 0)) {
			return -JING_ERR_INVAL;
		}
		ss_len = (JING_SOCKLEN) sizeof(*ipv4);
	} else if (addr->type == AF_INET6) {
		struct sockaddr_in6* ipv6 = (struct sockaddr_in6*) &ss;
		ipv6->sin6_family         = AF_INET6;
		ipv6->sin6_port           = htons((uint16_t) addr->port);
		int r = inet_pton(AF_INET6, addr->ip, &ipv6->sin6_addr);
		if (JING_UNLIKELY(r == -1)) {
			int err = JING_NET_ERR;
			return -err;
		}
		if (JING_UNLIKELY(r == 0)) {
			return -JING_ERR_INVAL;
		}
		ss_len = (JING_SOCKLEN) sizeof(*ipv6);
	} else {
		return -JING_ERR_AFNOSUPPORT;
	}
	int r = (int) sendto(INT_TO_JING_SOCKET(socket), buf, (JING_SIZE) len, 0,
	                     (const struct sockaddr*) &ss, ss_len);
	if (JING_UNLIKELY(r == JING_SOCKET_ERROR)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return r;
}

int jing_uds_len(void) {
	return (sizeof(((struct sockaddr_un*) 0)->sun_path));
}

int jing_uds_bind(int socket, const char* addr) {
	struct sockaddr_un un = {0};
	un.sun_family         = AF_UNIX;
	memcpy(un.sun_path, addr, sizeof(un.sun_path));
	JING_SOCKLEN addr_len =
	    (JING_SOCKLEN) (offsetof(struct sockaddr_un, sun_path) +
	                    sizeof(un.sun_path));
	int r = bind(INT_TO_JING_SOCKET(socket), (const struct sockaddr*) &un,
	             addr_len);
	if (JING_UNLIKELY(r == JING_SOCKET_ERROR)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return r;
}

int jing_uds_connect(int socket, const char* addr) {
	struct sockaddr_un un = {0};
	un.sun_family         = AF_UNIX;
	memcpy(un.sun_path, addr, sizeof(un.sun_path));
	JING_SOCKLEN addr_len =
	    (JING_SOCKLEN) (offsetof(struct sockaddr_un, sun_path) +
	                    sizeof(un.sun_path));
	int r = connect(INT_TO_JING_SOCKET(socket), (const struct sockaddr*) &un,
	                addr_len);
	if (JING_UNLIKELY(r == JING_SOCKET_ERROR)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return r;
}

int jing_uds_accept(int socket) {
	JING_SOCKET r = accept(INT_TO_JING_SOCKET(socket), NULL, NULL);
	if (JING_UNLIKELY(r == JING_INVALID_SOCKET)) {
		int err = JING_NET_ERR;
		return -err;
	}
	return JING_SOCKET_TO_INT(r);
}
