#ifndef JING_POSIX_H
#define JING_POSIX_H

#include "jing_common.h"
#if (defined(JING_OS_LINUX) && JING_OS_LINUX) ||                               \
    (defined(JING_OS_MACOS) && JING_OS_MACOS)
#include <stdint.h>
#include <sys/types.h>
static_assert(sizeof(off_t) == 8, "off_t size mismatch");

typedef struct {
	void** ptrs;
	int count;
	int capacity;
} jing_posix_alloc_ctx;

typedef struct {
	int fd0;
	int fd1;
} jing_fd_pair;

JING_EXPORT_SYMBOL jing_posix_alloc_ctx* jing_posix_new_alloc_ctx(void);

JING_EXPORT_SYMBOL size_t jing_posix_max_align(void);

JING_EXPORT_SYMBOL void* jing_posix_alloc(jing_posix_alloc_ctx* ctx,
                                          size_t size);

JING_EXPORT_SYMBOL void* jing_posix_memalign(jing_posix_alloc_ctx* ctx,
                                             size_t size, size_t alignment);

JING_EXPORT_SYMBOL void jing_posix_dealloc(jing_posix_alloc_ctx* ctx);

// mmap related
JING_EXPORT_SYMBOL long jing_posix_page_size(void);

JING_EXPORT_SYMBOL int jing_posix_prot_read(void);

JING_EXPORT_SYMBOL int jing_posix_prot_write(void);

JING_EXPORT_SYMBOL int jing_posix_madv_free(void);

JING_EXPORT_SYMBOL int jing_posix_map_private(void);

JING_EXPORT_SYMBOL int jing_posix_map_anonymous(void);

JING_EXPORT_SYMBOL void* jing_posix_mmap(void* addr, size_t size, int prot,
                                         int flags, int fd, off_t offset);

JING_EXPORT_SYMBOL int jing_posix_mprotect(void* addr, size_t size, int prot);

JING_EXPORT_SYMBOL int jing_posix_madvise(void* addr, size_t size, int advice);

JING_EXPORT_SYMBOL int jing_posix_munmap(void* addr, size_t size);

JING_EXPORT_SYMBOL int jing_posix_close(int fd);

// fs related
JING_EXPORT_SYMBOL int jing_stdout_fileno(void);

JING_EXPORT_SYMBOL int jing_stderr_fileno(void);

JING_EXPORT_SYMBOL void jing_open_fd(char* filename, jing_result* r);

JING_EXPORT_SYMBOL void jing_write_fd(int fd, char* buf, size_t len,
                                      jing_result* r);

JING_EXPORT_SYMBOL void jing_sync_fd(int fd, jing_result* r);

// log io related
JING_EXPORT_SYMBOL int jing_log_posix_open_append(const char* filename);

JING_EXPORT_SYMBOL long long jing_log_posix_write(int fd, const char* buffer,
                                                  size_t len);

JING_EXPORT_SYMBOL int jing_log_posix_flush(int fd);

JING_EXPORT_SYMBOL long long jing_log_posix_file_size(int fd);

JING_EXPORT_SYMBOL int jing_log_posix_close(int fd);

#endif

#endif