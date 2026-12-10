#ifndef JING_LINUX_H
#define JING_LINUX_H

#include "jing_common.h"
#if defined(JING_OS_LINUX) && JING_OS_LINUX
#include <sys/epoll.h>
JING_EXPORT_SYMBOL int jing_linux_eintr(void);

JING_EXPORT_SYMBOL int jing_linux_epoll_in(void);

JING_EXPORT_SYMBOL int jing_linux_epoll_out(void);

JING_EXPORT_SYMBOL int jing_linux_epoll_default(void);

JING_EXPORT_SYMBOL int jing_linux_epoll_ctl_add(void);

JING_EXPORT_SYMBOL int jing_linux_epoll_ctl_mod(void);

JING_EXPORT_SYMBOL int jing_linux_epoll_ctl_del(void);

JING_EXPORT_SYMBOL int jing_linux_epoll_cloexec(void);

JING_EXPORT_SYMBOL int jing_linux_epoll_create(void);

JING_EXPORT_SYMBOL int jing_linux_epoll_ctl(int epfd, int socket, int op,
                                            uint32_t events, int data);

JING_EXPORT_SYMBOL int jing_linux_epoll_wait(int epfd,
                                             struct epoll_event* events,
                                             int maxevents, int timeout);
#endif

#endif