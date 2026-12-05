#include "jing_common.h"

#if defined(JING_OS_WINDOWS) && JING_OS_WINDOWS
#include "jing_win.h"
#include <windows.h>
#include <winsock2.h>
#include <ws2tcpip.h>
#include <errno.h>
#include <malloc.h>
#include <afunix.h>

// alloc related

#define ALLOC_INITIAL_CAPACITY 8

HANDLE jing_win_process_heap(void) {
	HANDLE r = GetProcessHeap();
	if(JING_UNLIKELY(r == NULL)) {
		int err = GetLastError();
		return jing_make_error_ptr(err);
	}
	return r;
}

jing_win_alloc_ctx* jing_win_new_alloc_ctx(HANDLE heap) {
	jing_win_alloc_ctx* r = HeapAlloc(heap, 0, sizeof(jing_win_alloc_ctx));
	if(JING_UNLIKELY(r == NULL)) {
		return NULL;
	}
	void** p = HeapAlloc(heap, 0, ALLOC_INITIAL_CAPACITY * sizeof(void*));
	if(JING_UNLIKELY(p == NULL)) {
		return NULL;
	}
	r->ptrs = p;
	r->count = 0;
	r->capacity = ALLOC_INITIAL_CAPACITY;
	return r;
}

size_t jing_win_max_align(void) {
	return MEMORY_ALLOCATION_ALIGNMENT;
}

void* jing_win_alloc(HANDLE heap, jing_win_alloc_ctx* ctx, size_t size) {
	void* r = HeapAlloc(heap, 0, size);
	if(JING_UNLIKELY(r == NULL)) {
		return NULL;
	}
	void** ptrs   = ctx->ptrs;
	int  count    = ctx->count;
	int  capacity = ctx->capacity;
	if(count == capacity) {
		if(JING_UNLIKELY(capacity > INT_MAX / 2)) {
			return NULL;
		}
		capacity *= 2;   
		ptrs = HeapReAlloc(heap, 0, ptrs, capacity * sizeof(void*));
		if(JING_UNLIKELY(ptrs == NULL)) {
			return NULL;
		}
		ctx->ptrs     = ptrs;
		ctx->capacity = capacity;
	}
	ptrs[count] = r;
	ctx->count  = count + 1;
	return r;
}

void* jing_win_aligned_alloc(HANDLE heap, jing_win_alloc_ctx* ctx, size_t size, size_t alignment) {
	void* p = _aligned_malloc(size, alignment);
	if(JING_UNLIKELY(p == NULL)) {
		return NULL;
	}
	void**  ptrs  = ctx->ptrs;
	int  count    = ctx->count;
	int  capacity = ctx->capacity;
	if(count == capacity) {
		if(JING_UNLIKELY(capacity > INT_MAX / 2)) {
			return NULL;
		}
		capacity *= 2;   
		ptrs = HeapReAlloc(heap, 0, ptrs, capacity * sizeof(void*));
		if(JING_UNLIKELY(ptrs == NULL)) {
			return NULL;
		}
		ctx->ptrs     = ptrs;
		ctx->capacity = capacity;
	}
	ptrs[count] = (void*)((uintptr_t)p | (uintptr_t)1);
	ctx->count  = count + 1;
	return p;
}

void jing_win_dealloc(HANDLE heap, jing_win_alloc_ctx* ctx) {
	int count = ctx->count;
	for(int i = 0; i < count; i++) {
		void* p = ctx->ptrs[i];
		if (((uintptr_t)p & (uintptr_t)1) == (uintptr_t)0) {
			HeapFree(heap, 0, p);
		} else {
			_aligned_free((void*)((uintptr_t)p & ~(uintptr_t)1));
		}
	}
	HeapFree(heap, 0, ctx->ptrs);
	HeapFree(heap, 0, ctx);
}

// mmap related
size_t jing_win_page_size(void) {
	SYSTEM_INFO sys_info = {0};
	GetSystemInfo(&sys_info);
	return sys_info.dwPageSize;
}

size_t jing_win_allocate_granularity(void) {
	SYSTEM_INFO sys_info = {0};
	GetSystemInfo(&sys_info);
	return sys_info.dwAllocationGranularity;
}

DWORD
jing_win_mem_reserve(void) {
	return MEM_RESERVE;
}

DWORD
jing_win_mem_commit(void) {
	return MEM_COMMIT;
}

DWORD
jing_win_mem_decommit(void) {
	return MEM_DECOMMIT;
}

DWORD
jing_win_mem_release(void) {
	return MEM_RELEASE;
}

DWORD
jing_win_page_read_write(void) {
	return PAGE_READWRITE;
}

void* jing_win_virtual_alloc(void* addr, size_t size, DWORD type, DWORD prot) {
	void* r = VirtualAlloc(addr, size, type, prot);
	if (JING_UNLIKELY(r == NULL)) {
		int err = GetLastError();
		return jing_make_error_ptr(err);
	}
	return r;
}

int jing_win_virtual_free(void* addr, size_t size, DWORD type) {
	int v = VirtualFree(addr, size, type);
	if (JING_UNLIKELY(v == 0)) {
		int err = GetLastError();
		return -err;
	}
	return 0;
}

int jing_win_ansi_support(void) {
	HANDLE stdoutHandle = GetStdHandle(STD_OUTPUT_HANDLE);
	DWORD mode;
	if (JING_UNLIKELY(stdoutHandle == INVALID_HANDLE_VALUE)) {
		return -1;
	}
	if (JING_UNLIKELY(GetConsoleMode(stdoutHandle, &mode) == 0)) {
		return -1;
	}
	if ((mode & ENABLE_PROCESSED_OUTPUT) &&
	    (mode & ENABLE_VIRTUAL_TERMINAL_PROCESSING)) {
		return 0;
	}
	mode |= (ENABLE_PROCESSED_OUTPUT | ENABLE_VIRTUAL_TERMINAL_PROCESSING);
	if (JING_UNLIKELY(SetConsoleMode(stdoutHandle, mode) == 0)) {
		return -1;
	}
	return 0;
}

DWORD jing_std_output_dword(void) {
	return STD_OUTPUT_HANDLE;
}

DWORD jing_std_error_dword(void) {
	return STD_ERROR_HANDLE;
}

void jing_get_std_handle(DWORD d, jing_result* r) {
	HANDLE v = GetStdHandle(d);
	if (JING_UNLIKELY(v == INVALID_HANDLE_VALUE)) {
		int err = GetLastError();
		jing_err_result(r, err);
	} else {
		jing_ptr_result(r, v, SIZE_MAX);
	}
}

void jing_create_file(LPCWSTR filename, jing_result* r) {
	HANDLE v = CreateFileW(filename, GENERIC_WRITE, FILE_SHARE_READ, NULL,
	                       OPEN_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
	if (JING_UNLIKELY(v == INVALID_HANDLE_VALUE)) {
		int err = GetLastError();
		jing_err_result(r, err);
	} else {
		jing_ptr_result(r, v, SIZE_MAX);
	}
}

void jing_write_file(HANDLE h, char* buffer, int len, jing_result* r) {
	DWORD written = 0, total = 0, length = (DWORD) len;
	while (total < length) {
		if (JING_LIKELY(
		        WriteFile(h, buffer + total, length - total, &written, NULL))) {
			total += written;
		} else {
			int err = GetLastError();
			jing_err_result(r, err);
			return;
		}
	}
	jing_int_result(r, total);
}

void jing_flush_file(HANDLE h, jing_result* r) {
	if (JING_LIKELY(FlushFileBuffers(h))) {
		jing_int_result(r, 0);
	} else {
		int err = GetLastError();
		jing_err_result(r, err);
	}
}

// log io related
void* jing_log_win_stdout_handle(void) {
	HANDLE v = GetStdHandle(STD_OUTPUT_HANDLE);
	if (JING_UNLIKELY(v == INVALID_HANDLE_VALUE)) {
		int err = GetLastError();
		return jing_make_error_ptr(err);
	} else if (JING_UNLIKELY(v == NULL)) {
		int err = ERROR_INVALID_HANDLE;
		return jing_make_error_ptr(err);
	} else {
		return v;
	}
}

void* jing_log_win_stderr_handle(void) {
	HANDLE v = GetStdHandle(STD_ERROR_HANDLE);
	if (JING_UNLIKELY(v == INVALID_HANDLE_VALUE)) {
		int err = GetLastError();
		return jing_make_error_ptr(err);
	} else if (JING_UNLIKELY(v == NULL)) {
		int err = ERROR_INVALID_HANDLE;
		return jing_make_error_ptr(err);
	} else {
		return v;
	}
}

void* jing_log_win_open_append(const char* filename) {
	int len = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, filename, -1,
	                              NULL, 0);
	if (JING_UNLIKELY(len == 0)) {
		return jing_make_error_ptr(ERROR_INVALID_PARAMETER);
	}
	wchar_t* wide = (wchar_t*) malloc((size_t) len * sizeof(wchar_t));
	if (JING_UNLIKELY(wide == NULL)) {
		return jing_make_error_ptr(ERROR_NOT_ENOUGH_MEMORY);
	}
	if (JING_UNLIKELY(MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS,
	                                      filename, -1, wide, len) == 0)) {
		free(wide);
		return jing_make_error_ptr(ERROR_INVALID_PARAMETER);
	}
	HANDLE v = CreateFileW(wide, GENERIC_WRITE, FILE_SHARE_READ, NULL,
	                       OPEN_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
	free(wide);
	if (JING_UNLIKELY(v == INVALID_HANDLE_VALUE)) {
		int err = GetLastError();
		return jing_make_error_ptr(err);
	} else {
		return v;
	}
}

long long jing_log_win_write(void* handle, const char* buffer, size_t len) {
	size_t total = 0;
	while (total < len) {
		size_t remain = len - total;
		DWORD chunk =
		    remain > (size_t) UINT32_MAX ? UINT32_MAX : (DWORD) remain;
		DWORD written = 0;
		if (JING_UNLIKELY(!WriteFile((HANDLE) handle, buffer + total, chunk,
		                             &written, NULL))) {
			int err = GetLastError();
			return -(long long) err;
		}
		total += written;
	}
	return (long long) total;
}

int jing_log_win_flush(void* handle) {
	if (JING_LIKELY(FlushFileBuffers((HANDLE) handle))) {
		return 0;
	} else {
		int err = GetLastError();
		return -err;
	}
}

long long jing_log_win_file_size(void* handle) {
	LARGE_INTEGER size;
	if (JING_LIKELY(GetFileSizeEx((HANDLE) handle, &size))) {
		return (long long) size.QuadPart;
	} else {
		int err = GetLastError();
		return -(long long) err;
	}
}

int jing_log_win_close(void* handle) {
	if (JING_LIKELY(CloseHandle((HANDLE) handle))) {
		return 0;
	} else {
		int err = GetLastError();
		return -err;
	}
}

// network related
int jing_win_wsa_startup(void) {
	WSADATA wsa_data;
	int r = WSAStartup(MAKEWORD(2, 2), &wsa_data);
	if (r > 0) {
		return -r;
	}
	return r;
}

int jing_win_connect_block_code(void) {
	return WSAEWOULDBLOCK;
}

int jing_win_send_block_code(void) {
	return WSAEWOULDBLOCK;
}

int jing_win_af_inet_code(void) {
	return AF_INET;
}

int jing_win_af_inet6_code(void) {
	return AF_INET6;
}

int jing_win_af_unix_code(void) {
	return AF_UNIX;
}

int jing_win_sol_socket_code(void) {
	return SOL_SOCKET;
}

int jing_win_sock_stream_code(void) {
	return SOCK_STREAM;
}

int jing_win_sock_dgram_code(void) {
	return SOCK_DGRAM;
}

int jing_win_ipproto_tcp_code(void) {
	return IPPROTO_TCP;
}

int jing_win_ipproto_udp_code(void) {
	return IPPROTO_UDP;
}

int jing_win_ipproto_ipv6_code(void) {
	return IPPROTO_IPV6;
}

int jing_win_so_reuseaddr_code(void) {
	return SO_REUSEADDR;
}

int jing_win_tcp_nodelay_code(void) {
	return TCP_NODELAY;
}

int jing_win_ipv6_v6only_code(void) {
	return IPV6_V6ONLY;
}

int jing_win_so_rcvbuf_code(void) {
	return SO_RCVBUF;
}

int jing_win_so_sndbuf_code(void) {
	return SO_SNDBUF;
}

int jing_win_socket(int domain, int type, int protocol) {
	SOCKET r = socket(domain, type, protocol);
	if (JING_UNLIKELY(r == INVALID_SOCKET)) {
		int err = WSAGetLastError();
		return -err;
	}
	return (int) r;
}

int jing_win_closesocket(int socket) {
	int r = closesocket((SOCKET) socket);
	if (JING_UNLIKELY(r == SOCKET_ERROR)) {
		int err = WSAGetLastError();
		return -err;
	}
	return r;
}

int jing_win_set_sock_opt(int socket, int level, int opt, int val) {
	int r = setsockopt((SOCKET) socket, level, opt, (const char*) &val, sizeof(int));
	if (JING_UNLIKELY(r == SOCKET_ERROR)) {
		int err = WSAGetLastError();
		return -err;
	}
	return r;
}

int jing_win_get_err_opt(int socket) {
	int v   = 0;
	int len = sizeof(int);
	int r = getsockopt((SOCKET) socket, SOL_SOCKET, SO_ERROR, (char*) &v, &len);
	if (JING_UNLIKELY(r == SOCKET_ERROR)) {
		int err = WSAGetLastError();
		return -err;
	}
	return v;
}

int jing_win_set_nonblocking(int socket) {
	u_long yes = 1;
	int r      = ioctlsocket((SOCKET) socket, FIONBIO, &yes);
	if (JING_UNLIKELY(r == SOCKET_ERROR)) {
		int err = WSAGetLastError();
		return -err;
	}
	return r;
}

int jing_win_bind(int socket, int type, const char* addr, int port) {
	struct sockaddr_storage ss = {0};
	int ss_len;
	if (type == AF_INET) {
		struct sockaddr_in* ipv4 = (struct sockaddr_in*) &ss;
		ipv4->sin_family         = AF_INET;
		ipv4->sin_port           = htons((u_short) port);
		if (addr == NULL) {
			ipv4->sin_addr.s_addr = htonl(INADDR_ANY);
		} else {
			int r = inet_pton(AF_INET, addr, &ipv4->sin_addr);
			if (JING_UNLIKELY(r == -1)) {
				int err = WSAGetLastError();
				return -err;
			}
			if (JING_UNLIKELY(r == 0)) {
				return -WSAEINVAL;
			}
		}
		ss_len = sizeof(*ipv4);
	} else if (type == AF_INET6) {
		struct sockaddr_in6* ipv6 = (struct sockaddr_in6*) &ss;
		ipv6->sin6_family         = AF_INET6;
		ipv6->sin6_port           = htons((u_short) port);
		if (addr == NULL) {
			ipv6->sin6_addr = in6addr_any;
		} else {
			int r = inet_pton(AF_INET6, addr, &ipv6->sin6_addr);
			if (JING_UNLIKELY(r == -1)) {
				int err = WSAGetLastError();
				return -err;
			}
			if (JING_UNLIKELY(r == 0)) {
				return -WSAEINVAL;
			}
		}
		ss_len = sizeof(*ipv6);
	} else {
		return -WSAEAFNOSUPPORT;
	}
	int r = bind((SOCKET) socket, (const struct sockaddr*) &ss, ss_len);
	if (JING_UNLIKELY(r == SOCKET_ERROR)) {
		int err = WSAGetLastError();
		return -err;
	}
	return r;
}

int jing_win_listen(int socket, int backlog) {
	if(backlog <= 0) {
		backlog = SOMAXCONN;
	}
	int r = listen((SOCKET) socket, backlog);
	if (JING_UNLIKELY(r == SOCKET_ERROR)) {
		int err = WSAGetLastError();
		return -err;
	}
	return r;
}

int jing_win_accept(int socket, char* buf) {
	struct sockaddr_storage ss = {0};
	int ss_len                 = sizeof(ss);
	SOCKET conn = accept(socket, (struct sockaddr*) &ss, &ss_len);
	if (JING_UNLIKELY(conn == INVALID_SOCKET)) {
		int err = WSAGetLastError();
		return -err;
	}
	int type = AF_UNSPEC;
	if (ss.ss_family == AF_INET) {
		const struct sockaddr_in* ipv4 = (const struct sockaddr_in*) &ss;
		memset(buf, 0, INET_ADDRSTRLEN + 2 * sizeof(int));
		if (inet_ntop(AF_INET, &ipv4->sin_addr, buf + 2 * sizeof(int),
		              INET_ADDRSTRLEN) != NULL) {
			int port = (int) ntohs(ipv4->sin_port);
			memcpy(buf + sizeof(int), &port, sizeof(int));
		}
		type = AF_INET;
	} else if (ss.ss_family == AF_INET6) {
		const struct sockaddr_in6* ipv6 = (const struct sockaddr_in6*) &ss;
		if (IN6_IS_ADDR_V4MAPPED(&ipv6->sin6_addr)) {
			memset(buf, 0, INET_ADDRSTRLEN + 2 * sizeof(int));
			struct in_addr v4;
			memcpy(&v4, &ipv6->sin6_addr.s6_addr[12], 4);
			if (inet_ntop(AF_INET, &v4, buf + 2 * sizeof(int),
			              INET_ADDRSTRLEN) != NULL) {
				int port = (int) ntohs(ipv6->sin6_port);
				memcpy(buf + sizeof(int), &port, sizeof(int));
			}
			type = AF_INET;
		} else {
			memset(buf, 0, INET6_ADDRSTRLEN + 2 * sizeof(int));
			if (inet_ntop(AF_INET6, &ipv6->sin6_addr, buf + 2 * sizeof(int),
			              INET6_ADDRSTRLEN) != NULL) {
				int port = (int) ntohs(ipv6->sin6_port);
				memcpy(buf + sizeof(int), &port, sizeof(int));
			}
			type = AF_INET6;
		}
	}
	memcpy(buf, &type, sizeof(int));
	return (int) conn;
}

int jing_win_connect(int socket, int type, const char* addr, int port) {
	struct sockaddr_storage ss = {0};
	int ss_len;
	if (type == AF_INET) {
		struct sockaddr_in* ipv4 = (struct sockaddr_in*) &ss;
		ipv4->sin_family         = AF_INET;
		ipv4->sin_port           = htons((u_short) port);
		int r                    = inet_pton(AF_INET, addr, &(ipv4->sin_addr));
		if (JING_UNLIKELY(r == -1)) {
			int err = WSAGetLastError();
			return -err;
		}
		if (JING_UNLIKELY(r == 0)) {
			return -WSAEINVAL;
		}
		ss_len = sizeof(*ipv4);
	} else if (type == AF_INET6) {
		struct sockaddr_in6* ipv6 = (struct sockaddr_in6*) &ss;
		ipv6->sin6_family         = AF_INET6;
		ipv6->sin6_port           = htons((uint16_t) port);
		int r                     = inet_pton(AF_INET6, addr, &ipv6->sin6_addr);
		if (JING_UNLIKELY(r == -1)) {
			return -WSAGetLastError();
		}
		if (JING_UNLIKELY(r == 0)) {
			return -WSAEINVAL;
		}
		ss_len = sizeof(*ipv6);
	} else {
		return -WSAEAFNOSUPPORT;
	}
	int r = connect((SOCKET) socket, (const struct sockaddr*) &ss, ss_len);
	if (r == SOCKET_ERROR) {
		int err = WSAGetLastError();
		return -err;
	}
	return r;
}

int jing_win_recv(int socket, char* buf, int len) {
	int r = recv((SOCKET) socket, buf, len, 0);
	if (JING_UNLIKELY(r == SOCKET_ERROR)) {
		int err = WSAGetLastError();
		return -err;
	}
	return r;
}

int jing_win_send(int socket, const char* buf, int len) {
	int r = send((SOCKET) socket, buf, len, 0);
	if (JING_UNLIKELY(r == SOCKET_ERROR)) {
		int err = WSAGetLastError();
		return -err;
	}
	return r;
}

int jing_win_recvfrom(int socket, char* data, int len, char* buf) {
	struct sockaddr_storage ss = {0};
	int ss_len                 = sizeof(ss);
	int r = recvfrom((SOCKET) socket, data, len, 0, (struct sockaddr*) &ss,
	                 &ss_len);
	if (JING_UNLIKELY(r == SOCKET_ERROR)) {
		int err = WSAGetLastError();
		return -err;
	}
	int type = AF_UNSPEC;
	if (ss.ss_family == AF_INET) {
		const struct sockaddr_in* ipv4 = (const struct sockaddr_in*) &ss;
		memset(buf, 0, INET_ADDRSTRLEN + 2 * sizeof(int));
		if (inet_ntop(AF_INET, &ipv4->sin_addr, buf + 2 * sizeof(int),
		              INET_ADDRSTRLEN) != NULL) {
			int port = (int) ntohs(ipv4->sin_port);
			memcpy(buf + sizeof(int), &port, sizeof(int));
		}
		type = AF_INET;
	} else if (ss.ss_family == AF_INET6) {
		const struct sockaddr_in6* ipv6 = (const struct sockaddr_in6*) &ss;
		if (IN6_IS_ADDR_V4MAPPED(&ipv6->sin6_addr)) {
			memset(buf, 0, INET_ADDRSTRLEN + 2 * sizeof(int));
			struct in_addr v4;
			memcpy(&v4, &ipv6->sin6_addr.s6_addr[12], 4);
			if (inet_ntop(AF_INET, &v4, buf + 2 * sizeof(int),
			              INET_ADDRSTRLEN) != NULL) {
				int port = (int) ntohs(ipv6->sin6_port);
				memcpy(buf + sizeof(int), &port, sizeof(int));
			}
			type = AF_INET;
		} else {
			memset(buf, 0, INET6_ADDRSTRLEN + 2 * sizeof(int));
			if (inet_ntop(AF_INET6, &ipv6->sin6_addr, buf + 2 * sizeof(int),
			              INET6_ADDRSTRLEN) != NULL) {
				int port = (int) ntohs(ipv6->sin6_port);
				memcpy(buf + sizeof(int), &port, sizeof(int));
			}
			type = AF_INET6;
		}
	}
	memcpy(buf, &type, sizeof(int));
	return r;
}

int jing_win_sendto(int socket, int type, const char* addr, int port,
                    const char* buf, int len) {
	struct sockaddr_storage ss = {0};
	int ss_len;
	if (type == AF_INET) {
		struct sockaddr_in* ipv4 = (struct sockaddr_in*) &ss;
		ipv4->sin_family         = AF_INET;
		ipv4->sin_port           = htons((u_short) port);
		int r                    = inet_pton(AF_INET, addr, &(ipv4->sin_addr));
		if (JING_UNLIKELY(r == -1)) {
			int err = WSAGetLastError();
			return -err;
		}
		if (JING_UNLIKELY(r == 0)) {
			return -WSAEINVAL;
		}
		ss_len = sizeof(*ipv4);
	} else if (type == AF_INET6) {
		struct sockaddr_in6* ipv6 = (struct sockaddr_in6*) &ss;
		ipv6->sin6_family         = AF_INET6;
		ipv6->sin6_port           = htons((uint16_t) port);
		int r                     = inet_pton(AF_INET6, addr, &ipv6->sin6_addr);
		if (JING_UNLIKELY(r == -1)) {
			int err = WSAGetLastError();
			return -err;
		}
		if (JING_UNLIKELY(r == 0)) {
			return -WSAEINVAL;
		}
		ss_len = sizeof(*ipv6);
	} else {
		return -WSAEAFNOSUPPORT;
	}
	int r = sendto((SOCKET) socket, buf, len, 0, (const struct sockaddr*) &ss,
	               ss_len);
	if (r == SOCKET_ERROR) {
		int err = WSAGetLastError();
		return -err;
	}
	return r;
}

int jing_win_read_int(int socket) {
	int v;
	int r = recv((SOCKET) socket, (char*) &v, (int) sizeof(int), 0);
	if (JING_UNLIKELY(r == SOCKET_ERROR)) {
		int err = WSAGetLastError();
		return -err;
	}
	if (JING_UNLIKELY(r != (int) sizeof(int))) {
		int err = EIO;
		return -err;
	}
	return v;
}

int jing_win_write_int(int socket, int value) {
	int r = send((SOCKET) socket, (const char*) &value, (int) sizeof(int), 0);
	if (JING_UNLIKELY(r == SOCKET_ERROR)) {
		int err = WSAGetLastError();
		return -err;
	}
	if (JING_UNLIKELY(r != (int) sizeof(int))) {
		int err = EIO;
		return -err;
	}
	return 0;
}

int jing_win_uds_bind(int socket, const char* addr, size_t len) {
	struct sockaddr_un un = {0};
	if (JING_UNLIKELY(len > sizeof(un.sun_path))) {
		int err = WSAENAMETOOLONG;
		return -err;
	}
	un.sun_family = AF_UNIX;
	memcpy(un.sun_path, addr, len);
	int addr_len = (int) (offsetof(struct sockaddr_un, sun_path) + len);
	int r = bind((SOCKET) socket, (const struct sockaddr*) &un, addr_len);
	if (JING_UNLIKELY(r == SOCKET_ERROR)) {
		int err = WSAGetLastError();
		return -err;
	}
	return r;
}

int jing_win_uds_connect(int socket, const char* addr, size_t len) {
	struct sockaddr_un un = {0};
	if (JING_UNLIKELY(len > sizeof(un.sun_path))) {
		int err = WSAENAMETOOLONG;
		return -err;
	}
	un.sun_family = AF_UNIX;
	memcpy(un.sun_path, addr, len);
	int addr_len = (int) (offsetof(struct sockaddr_un, sun_path) + len);
	int r = connect((SOCKET) socket, (const struct sockaddr*) &un, addr_len);
	if (JING_UNLIKELY(r == SOCKET_ERROR)) {
		int err = WSAGetLastError();
		return -err;
	}
	return r;
}

int jing_win_uds_accept(int socket) {
	SOCKET r = accept((SOCKET) socket, NULL, NULL);
	if (JING_UNLIKELY(r == SOCKET_ERROR)) {
		int err = WSAGetLastError();
		return -err;
	}
	return (int) r;
}

#if defined(JING_USE_WEPOLL) && JING_USE_WEPOLL
#include "wepoll.h"
int jing_win_wepoll_in(void) {
	return EPOLLIN;
}

int jing_win_wepoll_out(void) {
	return EPOLLOUT;
}

int jing_win_wepoll_rdhup(void) {
	return EPOLLRDHUP;
}

int jing_win_wepoll_err(void) {
	return EPOLLERR;
}

int jing_win_wepoll_hup(void) {
	return EPOLLHUP;
}

int jing_win_wepoll_ctl_add(void) {
	return EPOLL_CTL_ADD;
}

int jing_win_wepoll_ctl_mod(void) {
	return EPOLL_CTL_MOD;
}

int jing_win_wepoll_ctl_del(void) {
	return EPOLL_CTL_DEL;
}

HANDLE
jing_win_wepoll_create() {
	HANDLE ptr = epoll_create1(0);
	if (JING_UNLIKELY(ptr == NULL)) {
		int err = GetLastError();
		return (HANDLE) jing_make_error_ptr(err);
	}
	return ptr;
}

int jing_win_wepoll_ctl(HANDLE epfd, int socket, int op, uint32_t event_types,
                        int data) {
	int r;
	if (op == EPOLL_CTL_DEL) {
		r = epoll_ctl(epfd, op, (SOCKET) socket, NULL);
	} else {
		struct epoll_event event = {0};
		event.events             = event_types;
		event.data.fd           = data;
		r                        = epoll_ctl(epfd, op, (SOCKET) socket, &event);
	}
	if (JING_UNLIKELY(r)) {
		int err = GetLastError();
		return -err;
	}
	return r;
}

int jing_win_wepoll_wait(HANDLE epfd, struct epoll_event* events, int maxevents,
                         int timeout) {
	int r = epoll_wait(epfd, events, maxevents, timeout);
	if (JING_UNLIKELY(r == -1)) {
		int err = GetLastError();
		return -err;
	}
	return r;
}

int jing_win_wepoll_close(HANDLE epfd) {
	int r = epoll_close(epfd);
	if (JING_UNLIKELY(r)) {
		int err = GetLastError();
		return -err;
	}
	return r;
}
#endif

#endif