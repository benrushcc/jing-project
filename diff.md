# 变更说明

## jing-bindings

- 原因：新的网络语义要求 TCP 支持半关闭，只结束写端并保持读端继续接收数据，原有绑定只有完整关闭 socket 的能力。
- 变更：新增 `jing_shutdown(int socket)` 本机绑定，Windows 使用 `SD_SEND`，POSIX 使用 `SHUT_WR`；同步新增 `NetBindings.shutdown` 与 `NetOps.shutdownWrite`，供 `jing-net` 的引用半关闭、退出流程及后续核心处理器调用。
