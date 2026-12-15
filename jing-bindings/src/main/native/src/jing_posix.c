#include "jing_common.h"

#if (defined(JING_OS_LINUX) && JING_OS_LINUX) ||                               \
    (defined(JING_OS_MACOS) && JING_OS_MACOS)
#include "jing_posix.h"
#include <stdlib.h>
#include <stdalign.h>
#include <sys/socket.h>
#include <sys/mman.h>
#include <sys/un.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <arpa/inet.h>
#include <errno.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <limits.h>

// alloc related

#define ALLOC_INITIAL_CAPACITY 8

jing_posix_alloc_ctx* jing_posix_new_alloc_ctx(void) {
	jing_posix_alloc_ctx* r = malloc(sizeof(jing_posix_alloc_ctx));
	if (JING_UNLIKELY(r == NULL)) {
		return NULL;
	}
	void** p = malloc(ALLOC_INITIAL_CAPACITY * sizeof(void*));
	if (JING_UNLIKELY(p == NULL)) {
		return NULL;
	}
	r->ptrs     = p;
	r->count    = 0;
	r->capacity = ALLOC_INITIAL_CAPACITY;
	return r;
}

size_t jing_posix_max_align(void) {
	return alignof(max_align_t);
}

void* jing_posix_alloc(jing_posix_alloc_ctx* ctx, size_t size) {
	void* r = malloc(size);
	if (JING_UNLIKELY(r == NULL)) {
		return NULL;
	}
	void** ptrs  = ctx->ptrs;
	int count    = ctx->count;
	int capacity = ctx->capacity;
	if (count == capacity) {
		if (JING_UNLIKELY(capacity > INT_MAX / 2)) {
			return NULL;
		}
		capacity *= 2;
		ptrs = realloc(ptrs, capacity * sizeof(void*));
		if (JING_UNLIKELY(ptrs == NULL)) {
			return NULL;
		}
		ctx->ptrs     = ptrs;
		ctx->capacity = capacity;
	}
	ptrs[count] = r;
	ctx->count  = count + 1;
	return r;
}

void* jing_posix_memalign(jing_posix_alloc_ctx* ctx, size_t size,
                          size_t alignment) {
	void* p = NULL;
	if (JING_UNLIKELY(posix_memalign(&p, alignment, size) != 0)) {
		return NULL;
	}
	void** ptrs  = ctx->ptrs;
	int count    = ctx->count;
	int capacity = ctx->capacity;
	if (count == capacity) {
		if (JING_UNLIKELY(capacity > INT_MAX / 2)) {
			return NULL;
		}
		capacity *= 2;
		ptrs = realloc(ptrs, capacity * sizeof(void*));
		if (JING_UNLIKELY(ptrs == NULL)) {
			return NULL;
		}
		ctx->ptrs     = ptrs;
		ctx->capacity = capacity;
	}
	ptrs[count] = p;
	ctx->count  = count + 1;
	return p;
}

void jing_posix_dealloc(jing_posix_alloc_ctx* ctx) {
	int count = ctx->count;
	for (int i = 0; i < count; i++) {
		free(ctx->ptrs[i]);
	}
	free(ctx->ptrs);
	free(ctx);
}

// mmap related
#define JING_DEFAULT_PAGE_SIZE 4096
long jing_posix_page_size(void) {
	long v = sysconf(_SC_PAGESIZE);
	if (JING_UNLIKELY(v == -1)) {
		return JING_DEFAULT_PAGE_SIZE;
	} else {
		return v;
	}
}

int jing_posix_prot_read(void) {
	return PROT_READ;
}

int jing_posix_prot_write(void) {
	return PROT_WRITE;
}

int jing_posix_madv_free(void) {
	return MADV_FREE;
}

int jing_posix_map_private(void) {
	return MAP_PRIVATE;
}

int jing_posix_map_anonymous(void) {
	return MAP_ANONYMOUS;
}

void* jing_posix_mmap(void* addr, size_t size, int prot, int flags, int fd,
                      off_t offset) {
	void* ptr = mmap(addr, size, prot, flags, fd, offset);
	if (JING_UNLIKELY(ptr == MAP_FAILED)) {
		int err = errno;
		return jing_make_error_ptr(err);
	} else {
		return ptr;
	}
}

int jing_posix_mprotect(void* addr, size_t size, int prot) {
	int v = mprotect(addr, size, prot);
	if (JING_UNLIKELY(v == -1)) {
		int err = errno;
		return -err;
	} else {
		return 0;
	}
}

int jing_posix_madvise(void* addr, size_t size, int advice) {
	int v = madvise(addr, size, advice);
	if (JING_UNLIKELY(v == -1)) {
		int err = errno;
		return -err;
	} else {
		return 0;
	}
}

int jing_posix_munmap(void* addr, size_t size) {
	int v = munmap(addr, size);
	if (JING_UNLIKELY(v == -1)) {
		int err = errno;
		return -err;
	} else {
		return 0;
	}
}

int jing_posix_close(int fd) {
	int v = close(fd);
	if (JING_UNLIKELY(v == -1)) {
		int err = errno;
		return -err;
	}
	return 0;
}

// fs related
int jing_stdout_fileno(void) {
	return STDOUT_FILENO;
}

int jing_stderr_fileno(void) {
	return STDERR_FILENO;
}

void jing_open_fd(char* filename, jing_result* r) {
	int v = open(filename, O_WRONLY | O_CREAT | O_APPEND, 0644);
	if (JING_UNLIKELY(v == -1)) {
		int err = errno;
		jing_err_result(r, err);
	} else {
		jing_int_result(r, v);
	}
}

void jing_write_fd(int fd, char* buf, size_t len, jing_result* r) {
	ssize_t total = 0;
	while (total < len) {
		int v = write(fd, buf + total, len - total);
		if (JING_UNLIKELY(v == -1)) {
			int err = errno;
			jing_err_result(r, err);
			return;
		} else {
			total += v;
		}
	}
	jing_long_result(r, total);
}

void jing_sync_fd(int fd, jing_result* r) {
	int v = fsync(fd);
	if (JING_UNLIKELY(v == -1)) {
		int err = errno;
		jing_err_result(r, err);
	} else {
		jing_int_result(r, 0);
	}
}

// log io related
int jing_log_posix_open_append(const char* filename) {
	int v = open(filename, O_WRONLY | O_CREAT | O_APPEND, 0644);
	if (JING_UNLIKELY(v == -1)) {
		int err = errno;
		return -err;
	} else {
		return v;
	}
}

long long jing_log_posix_write(int fd, const char* buffer, size_t len) {
	ssize_t total = 0;
	while (total < (ssize_t) len) {
		ssize_t v = write(fd, buffer + total, len - (size_t) total);
		if (JING_UNLIKELY(v == -1)) {
			int err = errno;
			if (err == EINTR) {
				continue;
			}
			return -(long long) err;
		}
		total += v;
	}
	return (long long) total;
}

int jing_log_posix_flush(int fd) {
	int v = fsync(fd);
	if (JING_UNLIKELY(v == -1)) {
		int err = errno;
		return -err;
	} else {
		return 0;
	}
}

long long jing_log_posix_file_size(int fd) {
	struct stat st;
	if (JING_UNLIKELY(fstat(fd, &st) == -1)) {
		int err = errno;
		return -(long long) err;
	} else {
		return (long long) st.st_size;
	}
}

int jing_log_posix_close(int fd) {
	int v = close(fd);
	if (JING_UNLIKELY(v == -1)) {
		int err = errno;
		return -err;
	} else {
		return 0;
	}
}

int jing_posix_read(int fd, char* buf, int len) {
	ssize_t r = read(fd, buf, (size_t) len);
	if (JING_UNLIKELY(r == -1)) {
		int err = errno;
		return -err;
	}
	return (int) r;
}

int jing_posix_write(int fd, const char* buf, int len) {
	ssize_t r = write(fd, buf, (size_t) len);
	if (JING_UNLIKELY(r == -1)) {
		int err = errno;
		return -err;
	}
	return (int) r;
}

int jing_posix_socketpair(int domain, int type, jing_fd_pair* p) {
	int sv[2];
	int r = socketpair(domain, type, 0, sv);
	if (JING_UNLIKELY(r == -1)) {
		int err = -errno;
		return err;
	}
	p->fd0 = sv[0];
	p->fd1 = sv[1];
	return 0;
}

int jing_posix_read_int(int socket) {
	int v;
	ssize_t r = read(socket, &v, sizeof(int));
	if (JING_UNLIKELY(r == -1)) {
		int err = errno;
		return -err;
	}
	if (JING_UNLIKELY(r != (ssize_t) sizeof(int))) {
		int err = EIO;
		return -err;
	}
	return v;
}

int jing_posix_write_int(int socket, int value) {
	ssize_t r = write(socket, (const char*) &value, sizeof(value));
	if (JING_UNLIKELY(r == -1)) {
		int err = errno;
		return -err;
	}
	if (JING_UNLIKELY(r != (ssize_t) sizeof(int))) {
		int err = EIO;
		return -err;
	}
	return 0;
}

int jing_posix_uds_bind(int socket, const char* addr, size_t len) {
	struct sockaddr_un un = {0};
	if (JING_UNLIKELY(len > sizeof(un.sun_path))) {
		int err = ENAMETOOLONG;
		return -err;
	}
	un.sun_family = AF_UNIX;
	memcpy(un.sun_path, addr, len);
	socklen_t addr_len =
	    (socklen_t) (offsetof(struct sockaddr_un, sun_path) + len);
	int r = bind(socket, (const struct sockaddr*) &un, addr_len);
	if (JING_UNLIKELY(r == -1)) {
		int err = errno;
		return -err;
	}
	return r;
}

int jing_posix_uds_connect(int socket, const char* addr, size_t len) {
	struct sockaddr_un un = {0};
	if (JING_UNLIKELY(len > sizeof(un.sun_path))) {
		int err = ENAMETOOLONG;
		return -err;
	}
	un.sun_family = AF_UNIX;
	memcpy(un.sun_path, addr, len);
	socklen_t addr_len =
	    (socklen_t) (offsetof(struct sockaddr_un, sun_path) + len);
	int r = connect(socket, (const struct sockaddr*) &un, addr_len);
	if (JING_UNLIKELY(r == -1)) {
		int err = errno;
		return -err;
	}
	return r;
}

int jing_posix_uds_accept(int socket) {
	int r = accept(socket, NULL, NULL);
	if (JING_UNLIKELY(r == -1)) {
		int err = errno;
		return -err;
	}
	return r;
}

#endif