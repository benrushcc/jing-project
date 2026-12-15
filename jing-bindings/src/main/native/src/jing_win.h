#ifndef JING_WIN_H
#define JING_WIN_H

#include "jing_common.h"
#if defined(JING_OS_WINDOWS) && JING_OS_WINDOWS

#include <windows.h>
#include <winsock2.h>
#include <ws2tcpip.h>

static_assert(sizeof(DWORD) == 4, "DWORD size mismatch");
static_assert(sizeof(SOCKET) == 8, "SOCKET size mismatch");

typedef struct {
	void** ptrs;
	int count;
	int capacity;
} jing_win_alloc_ctx;

JING_EXPORT_SYMBOL HANDLE jing_win_process_heap(void);

JING_EXPORT_SYMBOL jing_win_alloc_ctx* jing_win_new_alloc_ctx(HANDLE heap);

JING_EXPORT_SYMBOL size_t jing_win_max_align(void);

JING_EXPORT_SYMBOL void* jing_win_alloc(HANDLE heap, jing_win_alloc_ctx* ctx,
                                        size_t size);

JING_EXPORT_SYMBOL void* jing_win_aligned_alloc(HANDLE heap,
                                                jing_win_alloc_ctx* ctx,
                                                size_t size, size_t alignment);

JING_EXPORT_SYMBOL void jing_win_dealloc(HANDLE heap, jing_win_alloc_ctx* ctx);

JING_EXPORT_SYMBOL size_t jing_win_page_size(void);

JING_EXPORT_SYMBOL size_t jing_win_allocate_granularity(void);

JING_EXPORT_SYMBOL DWORD jing_win_mem_reserve(void);

JING_EXPORT_SYMBOL DWORD jing_win_mem_commit(void);

JING_EXPORT_SYMBOL DWORD jing_win_mem_decommit(void);

JING_EXPORT_SYMBOL DWORD jing_win_mem_release(void);

JING_EXPORT_SYMBOL DWORD jing_win_page_read_write(void);

JING_EXPORT_SYMBOL void* jing_win_virtual_alloc(void* addr, size_t size,
                                                DWORD type, DWORD prot);

JING_EXPORT_SYMBOL int jing_win_virtual_free(void* addr, size_t size,
                                             DWORD type);

JING_EXPORT_SYMBOL int jing_win_ansi_support(void);

JING_EXPORT_SYMBOL DWORD jing_std_output_dword(void);

JING_EXPORT_SYMBOL DWORD jing_std_error_dword(void);

JING_EXPORT_SYMBOL void jing_get_std_handle(DWORD d, jing_result* r);

JING_EXPORT_SYMBOL void jing_create_file(LPCWSTR filename, jing_result* r);

JING_EXPORT_SYMBOL void jing_write_file(HANDLE h, char* buffer, int len,
                                        jing_result* r);

JING_EXPORT_SYMBOL void jing_flush_file(HANDLE h, jing_result* r);

// log io related
JING_EXPORT_SYMBOL void* jing_log_win_stdout_handle(void);

JING_EXPORT_SYMBOL void* jing_log_win_stderr_handle(void);

JING_EXPORT_SYMBOL void* jing_log_win_open_append(const char* filename);

JING_EXPORT_SYMBOL long long jing_log_win_write(void* handle,
                                                const char* buffer, size_t len);

JING_EXPORT_SYMBOL int jing_log_win_flush(void* handle);

JING_EXPORT_SYMBOL long long jing_log_win_file_size(void* handle);

JING_EXPORT_SYMBOL int jing_log_win_close(void* handle);

#if defined(JING_USE_WEPOLL) && JING_USE_WEPOLL
#include "wepoll.h"
JING_EXPORT_SYMBOL int jing_win_wepoll_in(void);

JING_EXPORT_SYMBOL int jing_win_wepoll_out(void);

JING_EXPORT_SYMBOL int jing_win_wepoll_rdhup(void);

JING_EXPORT_SYMBOL int jing_win_wepoll_err(void);

JING_EXPORT_SYMBOL int jing_win_wepoll_hup(void);

JING_EXPORT_SYMBOL int jing_win_wepoll_ctl_add(void);

JING_EXPORT_SYMBOL int jing_win_wepoll_ctl_mod(void);

JING_EXPORT_SYMBOL int jing_win_wepoll_ctl_del(void);

JING_EXPORT_SYMBOL HANDLE jing_win_wepoll_create(void);

JING_EXPORT_SYMBOL int jing_win_wepoll_ctl(HANDLE epfd, int socket, int op,
                                           uint32_t event_types, int data);

JING_EXPORT_SYMBOL int jing_win_wepoll_wait(HANDLE epfd,
                                            struct epoll_event* events,
                                            int maxevents, int timeout);

JING_EXPORT_SYMBOL int jing_win_wepoll_close(HANDLE epfd);
#endif

#endif

#endif