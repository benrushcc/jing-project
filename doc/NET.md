# jing-net 设计

## 定位与准则

jing-net 是操作系统网络 API 之上的一层薄封装。TCP server、TCP client 和 UDP 最终使用的都是 native 层提供的能力，网络开发中 socket、连接、缓冲区等资源的生命周期仍然需要由使用者显式管理。框架不试图把这些资源隐藏起来，也不试图把网络编程的全部复杂度转移到框架内部。

因此 jing-net 不追求让错误用法变得安全。它通过减少入口、明确所有权和提高使用前提，让正确的代码获得确定的行为。错误使用导致的阻塞、资源泄漏、线程崩溃和未知状态不由框架兜底。handler 不允许抛出异常，框架不捕获 handler 或核心设施抛出的异常；核心设施若抛出异常，表示进程已经不再适合继续运行。

`NetOps` 是 native 网络能力的统一封装，负责抹平不同操作系统网络 API 的差异。它只提供网络原语，不承担连接管理、事件分发和生命周期管理。

## 线程模型

网络 IO 由三种角色组成：

- `Coor`：协调所有 worker，是 worker 生命周期和启动、停止的管理者。
- `Worker`：拥有连接和资源，通过队列接收消息并处理事件，负责 slot 分配、accept 和管理结构的创建。
- `Poller`：调用 `Mux` 获得就绪事件，执行框架固定的 inbound 接收操作，并把事件交给对应的 worker。

worker 与 poller 严格一对一，二者各自是事件循环。一个 worker 和 poller 构成固定的线程对。任意一条 TCP 连接或一个 UDP 端点只归属于一个线程对，初始挂载成功后不会在线程对之间转移。

worker 通过队列接收来自 coor、本线程对 poller 以及外部线程的消息。poller 不直接执行业务回调，只负责多路复用、超时、事件注册和框架固定的 inbound 接收。带 slot 的管理结构由 worker 先创建，再同步给 poller；poller 没有 slot 分配权，只在 worker 指定的 slot 上建立自己的监听视图。

### inbound 与 outbound 的 IO 边界

inbound 的 native 接收是框架固定行为：

- TCP、UDP 可读时由 poller 执行 recv/recvfrom。
- 数据从堆外缓冲区复制成堆内 `byte[]`，作为消息对象投递给 worker 的 inbound 链。
- TCP recv 返回 0 是特殊的接收结果，代表对端关闭读端，进入清理流程。
- poller 处理事件时先处理可写，再处理可读。
- TCP server 的 accept 固定由 worker 执行，poller 只报告可接受事件；worker accept 后创建子连接 Ch、ref、handler 和 slot，再同步给 poller。

outbound 不定义发送行为：

- ref 发来的 write 只作为 outbound 事件交给 handler 链，框架不做 native send、不维护用户态写缓冲、不维护可写水位。
- 框架内部没有任何默认发送实现；没有 handler 处理时就是空处理。
- handler 通过 Ch 暴露的裸 socket 自行调用 native send/recv 等接口。实际发送和可写状态由用户编写的 outbound 核心 handler 负责。
- Ch.write 不存在，handler 若要走 outbound 链，可以取得自己的 ref 提交；若直接操作 socket，则使用裸 socket 和 NetOps。

### 唤醒、批次与内存可见性

worker 每次从队列取出一批事件处理。需要交给 poller 的命令先放入 pending，不立即写 waker。整批处理完成后 worker 才通过 waker 的 pub 一侧唤醒 poller。poller 消费完命令并完成处理后，向 worker 回送 ready。worker 只有在收到 ready 之后，才会把 pending 中的下一批命令交给 poller。任意时刻只有一批尚未确认的命令。

worker 与 poller 通过共享的 handoff 批次数组交换 PTask。waker 只负责通知，不能建立 Java 内存模型上的 happens-before。因此 worker 在写入本批 PTask 之后、调用 `pub` 之前必须执行 `VarHandle.releaseFence()`；poller 在从 `sub` 获得唤醒之后、读取本批 PTask 之前必须执行 `VarHandle.acquireFence()`。worker 对 Ch、handler 和其他随 PTask 传出的引用也通过这一个 release/acquire 边界发布。

poller 到 worker 的事件通过 MPSC 队列传递，由队列自身的锁建立发布语义。ready 只表示上一批命令已被 poller 处理，不表示连接建立成功，也不用于完成 configure。

waker 与 mux 的超时等待共同保证等待不会被遗漏：新的任务通过 waker 唤醒，超时通过 mux 的超时参数唤醒，两者都参与每一轮等待时间的计算。

### 线程状态与 volatile

jing-net 中不出现 `volatile` 字段。每个可变状态都有唯一的拥有线程或明确的同步边界：

- worker、poller 的内部状态分别由各自线程拥有。
- worker 到 poller 的交接通过 handoff 批次和 release/acquire fence 发布。
- poller 到 worker、coor 到 worker、外部到 worker 的消息通过 MPSC 队列发布。
- configure 结果通过 `AtomicReference` 的 release/acquire 方式发布。
- handler 只运行在所属 Ch 的 worker 线程，访问同一 Ch 的普通字段。
- poller 停止不能靠共享 boolean 标志，worker 在退出流程最后通过显式 PTask 命令让 poller 停止，再等待线程结束。
- Coor 只负责向 worker 队列投递 configure 和 Exit；worker 按照自己队列中消息的先后顺序处理，不额外设置跨线程的 configure 准入状态。
- 整个 net 的正常清理发生在进程退出时，Coor 作为 LifeCycle 由 Anchor 挂到 JVM shutdown hook；Coor.stop 是进程终点，停止完成后不定义任何 configure 行为，也不在 Coor 上保存额外的停机状态。

## Ch 与 ChRef

一条连接在 worker 和 poller 内部由 `Ch` 表示身份。Ch 是事件循环侧的对象，handler 回调在 worker 线程中通过它访问连接。外部线程使用 `ChRef`，不直接通过 Ch 提交操作。

同一个 Ch 与同一个 ChRef 一一对应，创建之后不会更换。一个 Ch 只能属于固定的 worker/poller 线程对。slot 只是数组下标，不是连接身份。

任何 handler 都可以通过自己的 Ch 取得与它绑定的 ref，即 `ch.ref()`。每个具体 Ch 子类提供返回自身对应类型 ref 的公共方法；accept 得到的 TCP client Ch 通过 `ch.serverCh()` 取得创建它的 TCP server Ch，再通过该 Ch 取得 server ref。该关系在连接创建时确定，之后不变。connect 发起的 TCP client 和 UDP 端点没有 server Ch。

Ch 向 handler 暴露裸 socket，方法必须是公共的，socket 值本身不可变。handler 用这个 socket 调用 NetOps 的 send、recv 等接口。框架自己也会使用 socket 完成 inbound 接收和状态管理，handler 必须遵守同一 socket 的使用约定。

Ch 父类只提取三者共有的状态和契约：data/setData、socket、close，以及仅供 handler timeout 桥接的包内方法。ref 不再由父类提供，各子类按照自身类型返回 ref。父类不再持有 handler 数组、mask、read/write 兴趣、broadcast 状态、serverCh 或 shutdown 状态。具体能力由子类承担：

- TsCh：只有 TsiHandler/TsoHandler 两个单独 handler 字段和对应 mask；没有 handler 可操作的读写兴趣、broadcast、message、isShutdown 和 serverCh。accept 的读关注由 worker 内部维护。
- TcCh：持有 serverCh、shutdown 状态、TiHandler/ToHandler 链及 mask、读写兴趣提示和 broadcast/message 状态。
- UCh：持有 UiHandler/UoHandler 链及 mask、读写兴趣提示和 broadcast/message 状态；没有 serverCh 和 shutdown 状态。UDP 的读写兴趣语义与 TCP client 一致。

Ch.Ops 接口删除。handler timeout 的 worker 桥接不再抽象成接口：Ch 直接持有 worker 传入的具体运行对象，并通过包内方法转发 handler timeout。handler 的公共 timeout 入口仍然是 NetHandler.timeout。

各子类的 handler 与 mask 表示不同：

- TsCh：`TsiHandler inboundHandler` / `int inboundMask`，`TsoHandler outboundHandler` / `int outboundMask`
- TcCh：`TiHandler[]` / `int[]`，`ToHandler[]` / `int[]`
- UCh：`UiHandler[]` / `int[]`，`UoHandler[]` / `int[]`

`HandlerEntry` record 不再存在。Ch 父类不再保存 handler 或 mask；TsCh 不使用数组，TcCh/UCh 在构造时按已知 handler 数量分配数组，之后由 worker 填入 handler 和 mask 元素。TsCh 的单 handler 与 mask 字段因 handler 构造器需要 Ch，必须由 worker 在 Ch 构造后填入，因此不是 final；TcCh/UCh 的数组引用保持 final。遍历链时先检查 mask 数组，只在需要执行 handler 时读取 handler 数组，避免为跳过判断创建额外对象或访问 handler 数组。

能 final 的字段尽量为 final。Ch 的 engine、socket、slot、options、resources 是 final；TsCh/TcCh/UCh 的 ref 是 final，TcCh 另外有 final serverCh，TcCh/UCh 的 handler 数组和 mask 数组是 final。剩余字段只是 data 根节点、close 提示、shutdown 状态、传播控制 mask、当前消息、兴趣提示、TsCh 的单 handler 与 mask 等运行期可变状态。所有类的字段排列遵循“static final 常量、实例 final 字段、可变字段”，final 在前，可变在后。

handler 和 handler 结构的创建存在依赖：handler 的构造器需要 Ch，而 Ch 需要先存在。worker 先从 handler 类得到 facade 和 mask；TcCh/UCh 按数量创建 Ch 子类并分配 final 数组，TsCh 直接创建 Ch 子类。随后 worker 构造 handler，TsCh 填入单 handler 和 mask 字段，TcCh/UCh 填入数组。数组本身不变，元素在初始化阶段填满。

## slot 与生命周期

slot 是 worker 和 poller 数组中共用的索引。slot 的分配和回收只由 worker 完成，poller 只接收 worker 给出的 slot，不分配、不回收，也不持有分配器。分配器没有独立类型，由 Worker.Engine 内部管理。

worker 创建所有连接，也负责最终销毁。销毁必须保持两侧顺序：

1. poller 移除自己的节点和 mux 关注点。
2. poller 通知 worker，确认自己没有该连接的结构。
3. worker 执行 handler 移除、移除自己的结构、关闭 socket，并回收 slot。

一旦 close 开始，当前连接对应的 ref 即视为失效，之后到达或已经排队的 ref 请求全部丢弃。slot 只有在两侧结构都移除后才能复用。

Ch 不再提供 alive 字段。句柄有效性由 worker 的节点状态、ref 同一性以及 poller 的节点身份判断。poller 的 handler 超时和 shutdown 定时器都绑定节点身份，slot 复用后旧定时器不能作用到新节点。worker 侧同样使用节点状态判断，而不是读取 Ch.isAlive。

## Worker 节点状态

worker 侧每个连接状态由 worker 内部的 sealed abstract Node 表示，Node 携带 slot、configure 线程、初始化计数、兴趣状态、生命周期状态等公共数据。Node 只允许 TsNode、TcNode、UNode 三个子类：

- 公共语义通过 Node 的抽象方法分发，包括 configure 成功完成、错误处理、handler 初始化与移除、closure 分发、兴趣解析与变化通知、handler 查找与 mask 查找、exit 触发处理。
- TsNode、TcNode、UNode 各自持有对应类型的 Ch，并按自身 handler 类型实现上述方法。
- 参数或语义完全不同的操作只定义在对应子类上，例如 TsNode 的 accept、TcNode 的 write/shutdown、UNode 的 write 和带 remote 的接收。
- 不存在泛型 PollerNode。Poller 自己的 Node 只表示 poller 侧 mux 视图，与 worker 侧 Node 不是同一层级对象。

## configure 与初始化

`TsConf`、`TcConf`、`UConf` 通过 `configure` 向 worker 提交一次建立请求。`configure` 是阻塞方法。请求消息携带发起线程和 `AtomicReference<Result<具体 Ref>>`，不预先生成 slot、Ch 或 ChRef。

发起线程循环读取 `getAcquire`，结果为空时 `LockSupport.park`。worker 在 socket、地址、slot、Ch、ref、handler 结构完成，并且 poller 完成初始只读注册后，写入成功结果。失败时返回本次请求自己的 `Failure[]`。worker 用 release 写发布结果，再 unpark 发起线程。configure 的结果在 onInit 之前发布；能进入 onInit 就说明连接已经建立、ref 已经有效，调用方可能已经拿到成功结果。

结果容器只是 `AtomicReference`，不新增完成句柄类。成功结果与失败结果互斥。失败数组发布后不再被 worker 修改。初始化和配置失败不调用 handler 生命周期；连接从未可用，handler 不会收到 onInit 或 onRemove。

`configure` 本身不提供取消、超时或中断处理。TCP client 的连接超时属于连接初始化流程，结果仍通过 configure 返回。

handler 类重复和资源重复在 Conf 的赋值阶段检查，不在 configure 调用时才发现。同一方向链中发现重复 handler 类，或发现重复资源，受影响的赋值方法直接抛出异常，不创建请求、不提交 worker。handler 列表按类本身判重；resources 和 TsiHandler.onChildResources 都是 Object[]，每个元素先经过 `Objects.requireIdentity`，值类型不允许作为资源，重复只按 `==` 判断，不调用 equals。Tsi 返回的子 handler 列表和子资源数组在取得时也执行相同检查。

jing-net 自己主动做的校验统一抛出 NetException，NetError 删除。JDK 方法自己抛出的异常保持原类型，不捕获也不包装；`Objects.requireIdentity` 对非 identity 对象抛出的 IdentityException、对 null 抛出的 NPE 都按原异常向上传播。现有 net 中由代码主动抛出的 IllegalArgumentException 也统一改为 NetException。异常的目标是让当前线程直接崩溃，强制用户写出正确的调用。

Conf 和 handler 传入的列表、resources 数组不复制成不可变副本。校验发生在赋值或取得数据的那一刻，之后调用方修改原集合属于错误使用，框架不为此加保护。

### 初始状态与 onInit

任何 Ch 在调用 onInit 时，必须已经拥有一个确定且对 handler 不可见的初始状态：poller 上只注册了可读事件。

TCP client 发起 connect 后先监听可写，connect 建立后由 poller 检查错误选项再切换为只读关注，这一过程全部发生在 onInit 之前，handler 不观察中间状态。TCP server、UDP 和 accept 得到的子连接同样必须先由 poller 完成只读挂载，再进入 onInit。

worker 在 poller 完成初始注册之前只能构造 Ch 和 handler，不能调用 handler 回调，也不能发布 configure 成功结果。poller 完成只读注册后，worker 先发布 configure 成功结果，再进入 onInit。onInit 是“连接已经可用、初始状态已经固定”的分界点；onInit 期间 TCP client 和 UDP handler 调用 subscribeRead、subscribeWrite 等兴趣提示所产生的注册修改，发生在初始只读状态建立之后，再通过后续的兴趣更新流程生效。

onInit 和 onRemove 是固定链式传播的生命周期回调，不依赖 broadcast。inbound 链先按顺序初始化，再按顺序初始化 outbound 链；移除时 inbound 链先逆序执行，再 outbound 链逆序执行。没有实现某个生命周期回调的 handler 不参与该回调，但不阻断其他 handler。onInit 和 onRemove 对同一个 handler 生命周期成对成立：进入过初始化阶段的 handler 在移除时必定进入 onRemove 流程，没有完成 onInit 的 handler 不会收到 onRemove。这里的“执行”指生命周期阶段；handler 可以只实现其中一个回调。

如果 onInit 链中某个 handler 调用了 `ch.close()`，worker 必须检测到 close 提示并提前终止剩余的 onInit 链。此时 configure 已经返回成功，没有等待中的 configure 结果需要完成。已经成功完成 onInit 的 handler（包括调用 close 的这个 handler）按移除顺序收到 onRemove，然后执行正常关闭流程。尚未进入 onInit 的 handler 不接收 onInit，也不接收 onRemove。

建立连接时发生普通 native 错误时，关闭 socket，并返回 configure 失败结果。connect 立即返回 0 和返回等待码但随后由 poller 判定成功都属于成功建立；后者必须经过 poller 的可写监听和 err opt 检查。connect 返回其他错误时，该连接不会进入 poller 初始化流程。

### TCP server

worker 创建监听 socket、设置选项、绑定、监听并分配 slot 和 Ch。poller 完成只读注册后，worker 初始化该 server Ch 的 handler。configure 在初始只读注册完成后才返回成功。

poller 在服务端 socket 可读时通知 worker，poller 不执行 accept，也不分配 slot。worker 执行 accept，创建子连接结构、Ch、ref 和 handler。子连接必须同样先由 poller 完成只读注册，再进入 onInit。accept 得到的子连接没有 configure 调用方，连接建立阶段的普通 native 失败只销毁子连接，不触发 handler 生命周期，也不影响父 server Ch。

### TCP client

`TcConf` 负责 TCP client 的连接参数，包含连接初始化超时。worker 创建 socket 并完成选项和 connect。

connect 直接返回 0 时，连接已经在 native 层建立，但仍必须先由 poller 完成只读注册，再执行 onInit。connect 返回阻塞码时，worker 建立 Ch 和 node，通知 poller 在相同 slot 建立等待初始化结构、监听可写并提交连接初始化超时。此时 configure 不完成，handler 也不执行 onInit。

poller 在初始化阶段检查可写事件并读取错误选项。错误为 0 时，把关注点切换为可读并通知 worker，worker 再执行 onInit。错误非 0 或连接初始化超时时，poller 先移除自己的节点和 mux 关注点，再通知 worker；worker 移除本侧结构、关闭 socket、返回 configure 失败结果并回收 slot，不调用 handler 回调。

连接建立前的可写关注和 err opt 检查属于框架内部流程，不属于 handler 的读写兴趣，也不向 handler 触发可读性、可写性变化回调。

### UDP

UDP 没有 server 和 client 之分。`UConf` 创建的 UDP 端点可以选择 bind 和 connect。worker 完成 socket 设置后，poller 必须先建立只读关注，然后 worker 执行 onInit。UDP 端点同样有 inbound 和 outbound handler 链。

UDP 没有连接初始化确认阶段和连接初始化专用超时。UDP 端点没有 server Ch 关系。

UDP 的读写兴趣与 TCP client 使用同一套语义：handler 可以暂停/恢复可读注册，也可以请求或取消可写注册；`UiHandler` 提供 `onReadabilityChanged` 和 `onWritabilityChanged` 回调，传播和通知顺序与 TCP client 一致。

### 退出期间的 configure

worker 对 configure 的处理遵循消息时间线：排在 Exit 消息之前的 configure 命令按正常建立流程处理，不会因为后面有 Exit 而被追溯失败；即使它的异步建立结果在 Exit 消息之后才完成，也按正常流程继续完成。worker 收到 Exit 消息之后，后续提交到该 worker 的 configure 命令立即以包含 `Failure.Op.EXIT` 的失败结果拒绝，不再创建 socket 或 Ch。若 Exit 的全局截止时间早于 Exit 前异步 configure 的完成时间，则让该 configure 一直阻塞在结果等待中，不再为它发布任何结果；随进程退出结束。

这个时间线由 worker 收到消息的顺序确定，Coor 不为 configure 另设停止准入状态。worker 对 Exit 前已处理的异步 configure 保持正常推进；如果它最终成功，产生的连接随后进入 exit 的连接关闭流程。worker 完全结束之后进程已处于退出阶段，不再定义 configure 行为。

## Failure 收集与 configure 结果

Worker.Engine 在单次建立请求的处理路径中持有固定的错误收集槽位：

- 一个固定长度 16 的 `Failure[]`。
- 一个当前失败条数。
- 一个当前 socket 槽位，初始值为 -1。

socket 创建、设置选项、bind、listen 等内部操作统一返回 boolean，并在失败时把 `Failure` 写入 Engine 当前槽位，然后返回 false。调用方把操作按 `&&` 串联，任何一步失败就提前终止后续 native 调用。socket 值直接保存在 Engine 的当前 socket 字段中，不通过局部变量在 Helper 之间传递。

一次请求的同步建立结束后，如果错误条数大于 0，则：

1. 如果 socket 槽位不是 -1，关闭该 socket；关闭失败产生的错误也追加到同一 Failure 数组。
2. 用 `Arrays.copyOfRange` 把有效失败复制成结果数组。
3. 通过 configure 结果发布失败结果。
4. 重置错误条数和 socket 槽位。

如果建立成功，socket 的所有权移交给 Ch/节点，Engine 的 socket 槽位复位为 -1，错误数组清零。资源获取与失败清理走同一套槽位和 helper，避免每一步单独构造 Failure 对象。

这个 socket/Failure 槽位只代表当前 worker 正在执行的一次同步建立步骤，不能跨越事件循环长期占用。

- 非阻塞 connect 的最终结果由 poller 异步判定。等待期间 socket 已交给 Ch 和 poller，configure 结果容器保存在节点上，Engine 的 socket 槽位已经复位。
- poller 后续报告 connect 错误或超时时，worker 在当时的处理步骤中使用同一组槽位记录失败、关闭节点 socket 并追加关闭错误，再完成该节点对应的 configure 结果。
- Engine 的 Failure 数组和 socket 字段不会同时保存多个在途连接的持久状态；这种情况需要节点保存的 Ch、socket、结果容器和错误来源。

poller 对 connect、recv 等 native 错误需要提供足够的信息，由 worker 在完成结果时统一填入 Engine 槽位，保证关闭 socket 的错误也能进入同一结果数组。超出 16 条错误视为框架内部错误，不能静默截断。

## handler 链与回调传播

handler 与 Ch 在构造时绑定，Ch 是 final 字段。回调方法不接收 Ch 参数，handler 通过自身取得 Ch，通过具体 Ch 类型取得 ref、data、裸 socket，以及该类型适用的兴趣、broadcast、shutdown 或 serverCh 能力。每个 handler 的具体实现由 APT 计算 mask，只有实现了的回调才能被调用；默认实现继续抛出异常，用于暴露调度错误。`onFailure` 不存在。

每个 handler 类通过标记注解交给 APT。处理器验证该类存在接收对应 Ch 类型的构造器，计算它实际覆写的回调掩码，并生成负责创建 handler 的 facade。handler 实例只属于一个 Ch，不能在不同连接之间复用。facade 和 handler 类通过 SPI 机制提供给运行时。

`TsiHandler.onChildResources()` 返回 `Object[]`，不再返回 Map。子资源数组与根 Conf 的 resources 使用同一套规则：每个元素经过 `Objects.requireIdentity`，按对象身份判重，值类型和重复实例不允许出现。

TCP server 的 inbound 和 outbound 各自只有一个 handler，所有回调直接调用该 handler，没有链式传播。

同一方向的 handler 链不允许出现相同类型的 handler。这个约束在 Conf 的赋值阶段检查并直接抛出异常，而不是在 configure 提交或 worker 中才发现。这样 ChRef 按 handler 类型提交 update、timeout 等操作时，目标 handler 才能被唯一定位。

TCP client 和 UDP 端点的 handler 分为以下传播方式：

- onInit、onRemove：生命周期回调，固定全链传播，不依赖 broadcast。onInit 先 inbound 顺序、再 outbound 顺序；onRemove 先 inbound 逆序、再 outbound 逆序。没有实现的 handler 跳过，不阻断后续 handler。允许只实现其中一个回调。
- onClosure：只在 worker 收到来自 ref 的主动 close 消息时触发；只沿 outbound 链顺序传播，固定传播，handler 不能改变传播行为。它同样按 mask 跳过没有实现的 handler。只有 ref 主动 close 触发 onClosure；Ch.close 提示、对端 FIN、初始化失败、shutdown、exit 强制清理都不触发 onClosure。
- onReadabilityChanged、onWritabilityChanged：TCP client 的 TiHandler 和 UDP 的 UiHandler 都提供这两个回调；属于 inbound 层的可选链式传播，需要 handler 调用 broadcast 才继续。
- onMsg：inbound/outbound 的可选链式传播，允许替换传播中的消息对象。
- onUpdate、onTimeout：只针对被指定的单个 handler 触发，不沿链传播。

由于 onClosure 只走 outbound 链，inbound handler 不再定义 onClosure；TCP server 只有 TsoHandler 一侧具备该回调。outbound 的 Tso/To/Uo 保留 onClosure，并由 ref.close 触发。

### 可选链式传播与 broadcast

可选传播的事件由 worker 按链顺序调用实现了对应回调的 handler。每次调用 handler 之前，worker 重置本次传播的 broadcast 标记。handler 调用 `ch.broadcast()` 就设置该标记；worker 调用返回后发现标记被设置，就把事件传给下一个实现了该回调的 handler；没有设置则传播到此结束。没有实现该回调的 handler 直接被跳过，不需要也不能阻断传播。每次是否继续都由当前 handler 自己决定，而不是只看链上第一次 broadcast 的结果。

`onClosure` 不使用这个标记，不能被提前终止。`onInit`、`onRemove` 也不依赖 handler 调用 broadcast 来完成全链生命周期。onClosure 先于随后的清理流程执行，handler 的移除在清理流程中通过 onRemove 完成。

### onMsg 与消息变换

inbound 和 outbound 的 onMsg 使用同一套可选传播机制。`ch.broadcast()` 表示继续传播并保持当前消息不变；`ch.broadcast(Object msg)` 表示继续传播并把后续 handler 收到的消息替换为 msg，传 null 表示把消息显式替换为 null。若不调用 broadcast，当前 handler 处理完之后传播终止，后续 handler 不再执行。每次调用下一个 handler 前，消息替换标记和 broadcast 标记都会重置，当前消息继续沿用上一个 handler 产生的结果。

inbound 消息从 poller 的 recv/recvfrom 开始：poller 把数据从堆外复制成堆内 byte[] 后交给 worker，由 worker 交给 inbound onMsg 链。outbound 消息从外部 ref 的 write 请求开始，由 worker 发送给 inbound 之外的另一条 outbound handler 链。框架不负责 outbound send；core outbound handler 才决定如何把消息写到裸 socket。

onInit 期间不能发生消息传播。shutdown 期间 inbound 链仍然工作，已 shutdown 的连接继续接收对端数据；outbound 的 ref write 被过滤。

### onUpdate 与 onTimeout

onUpdate 和 onTimeout 只触发指定的单个 handler，不形成链。由于同一方向的 handler 链禁止重复类型，ChRef 的 update 和 timeout 通过 handler 类型选择目标 handler 时可以唯一定位。onTimeout 由 handler 自己注册的超时任务直接绑定目标 handler，不做类型查找。

onUpdate 的 oldData/newData 只属于目标 handler 的资源更新，不传播给其他 handler。其他 handler 如果需要共享更新后的状态，通过 Ch.data 的共享对象或各自的显式更新处理。

## 可读可写兴趣

onInit 完成后，任何 Ch 在 poller 上的初始关注点都是只读。TCP client 和 UDP 的 handler 通过具体 Ch 的 subscribeRead、unsubscribeRead、subscribeWrite、unsubscribeWrite 操纵本类型的兴趣提示 mask；TCP server 不向 handler 暴露兴趣修改能力。每个 handler 链或单 handler 回调结束后，worker 检查对应子类的提示状态：

1. 解析出本次最终期望的读、写关注状态；同一回调中对同一方向多次操作以最后一次为准。
2. 与该 Ch 当前实际注册的读、写关注状态比较。
3. 只在最终状态发生变化时，向 poller 提交修改事件注册的命令。
4. poller 按 worker 指令完成 `mux.ctl` 后，通知 worker 已经实际完成的读写状态。
5. worker 收到确认后，触发 TCP client 的 TiHandler 或 UDP 的 UiHandler 的 onReadabilityChanged 和 onWritabilityChanged。两个方向都发生变化时，必须先通知可写能力的变化，再通知可读能力的变化。

读写关注变化的通知本身也是可选链式传播，handler 需要调用 broadcast 才会继续到下一个 handler。TCP server 不产生这两个回调；初始只读挂载属于 onInit 之前的框架内部状态，也不产生 onReadabilityChanged 或 onWritabilityChanged 回调。

onWritabilityChanged 用于告诉 handler 注册状态，不代表用户态写缓冲的可写水位。写缓冲和用户态可写状态由后续核心 handler 管理；框架只维护 mux 注册状态并转发变化。框架不再因为内部写队列而自动设置写关注。

poller 处理同一批事件时也遵循相同优先级：先处理可写事件，再处理可读事件；一个事件同时带有可写和可读标记时，也先处理可写部分。

handler 的读写兴趣修改不能绕过 worker 直接操作 poller。poller 的注册状态变化必须经过 worker 发出的命令，并最终由 worker 通知 handler。

## close、shutdown 与 exit

### close

`ch.close()` 是设置 close 提示位的操作，不是立即关闭。worker 在以下位置检测 close：

- onInit 期间，每个 onInit handler 返回后检测；一旦置位，终止剩余 onInit，已成功 onInit 的 handler 收到 onRemove，然后进入关闭清理。
- 初始化完成后，每次可选事件传播结束、或单 handler 回调结束后检测；一旦置位，ref 立即失效，后续所有 ref 请求丢弃，并触发链式 onRemove 和关闭清理。

close 一旦开始，执行正常的关闭清理：poller 先移除结构并确认，worker 再执行 handler 移除、关闭 socket、回收 slot。close 是提示，不打断当前正在执行的单个 handler 回调；它决定当前事件传播完成后是否进入关闭。onInit 期间 close 会提前终止初始化链。Ch.close 提示不触发 onClosure。

外部线程通过 ref 提交的 close 是主动关闭请求。worker 校验 ref 有效后，开始关闭并将 ref 置为失效；随后固定传播 outbound 链的 onClosure，再执行 onRemove 和完整清理流程。onClosure 的传播顺序是 outbound 链顺序，只调用实现了 onClosure 的 handler。对端 FIN、native 错误、shutdown、exit 强制清理、Ch.close 提示都不产生 onClosure。

### shutdown

shutdown 只针对 TCP 连接，表示关闭写端（Windows 使用 SD_SEND，POSIX 使用 SHUT_WR）。worker 收到 shutdown 请求后把对应的 Ch 标记为已 shutdown，并调用 native shutdown 关闭写端。之后 ref 发来的写请求一律忽略；Ch 必须提供查询该状态的方法，后续实际执行 send 的核心 handler 在发送前需要检查该状态。

shutdown 不结束读端。poller 继续监测可读事件并执行固定的 recv；对端在收到本端写关闭后仍可以发送数据，本端 handler 仍应收到这些数据。直到 poller 的 recv 返回 0，说明对端的写端也已经关闭，此时才执行最终关闭清理。shutdown 本身不触发 onRemove 和 onClosure。

shutdown 的 Duration 是从写端关闭后开始计算的单连接等待上限。shutdown 开始后 poller 为对应节点建立定时任务；到期时如果读端仍未通过 recv 返回 0 关闭，poller 移除自己的节点和 mux 关注点，并通知 worker 该连接已到时间。worker 随后执行完整关闭清理。若 recv 先返回 0，节点已经被移除，后续发送到期的 shutdown 定时器不再产生动作。shutdown 超时不是 configure 失败，configure 已经成功；handler 的移除通过 onRemove 完成，不触发 onClosure。

由 ref 发起的 shutdown 使用调用方提供的 Duration 建立单连接 poller 定时器。由 exit 发起的 shutdown 不为每条连接分别计时，只使用 exit 的全局截止时间统一强制清理；仍先进入 shutdown 半关闭，保留读端，直到全局时间到达或连接自行完成。

native 层增加 `jing_shutdown`，各平台统一关闭写端，不处理读端；Java 层通过 NetOps 暴露给 worker 调用。

### exit

exit 是整个网络的优雅停机，Duration 是停机截止时间。worker 收到 Exit 消息后，后续提交到该 worker 的 configure 命令以 `Failure.Op.EXIT` 失败拒绝；在它之前提交的 configure 按正常流程处理。这个时间线由 worker 队列中消息的先后决定。Exit 前已经进入异步建立阶段的连接继续正常完成，不会因为 Exit 后到达的结果被追溯取消；完成后成功建立的连接进入 exit 的 shutdown 集合。

worker 收到 exit 后执行：

1. 停止 TCP server 接受新连接，即取消服务端 socket 的可读关注；已经到达 worker 的 accept 事件也不再处理。
2. 对已有的所有 TCP 连接统一发起 shutdown，关闭写端，保留读端；UDP 没有连接，直接进入完整关闭流程。
3. 等待所有连接结构被移除。Exit 前已经进入异步建立阶段的连接先按正常流程完成；成功的连接进入 shutdown 等待，失败的按正常失败结果结束。TCP 连接在对端 FIN 到达、recv 返回 0 后完成清理；UDP 直接完成清理；server 监听结构完成清理。
4. 所有结构移除后，先停止 poller，再停止 worker。

如果到达 exit 截止时间仍有连接没有完成清理，不能直接丢弃状态停止线程。worker 必须通知 poller 移除仍然存在的结构，等待 poller 确认；之后 worker 执行该走的 handler 移除、关闭 socket、回收 slot 等清理流程。强制清理完成后才能停止 poller，再停止 worker。

Exit 前进入异步建立阶段、但在截止时间到达时仍未完成的 configure，不会得到 Failure，也不会被 unpark。worker 只清理该节点在 poller 和 worker 两侧的结构、socket 和 slot，不改写结果容器；等待 configure 的线程继续阻塞在原有的结果等待循环中，随着进程退出而结束。这是 Exit 强制截止时间下唯一不发布 configure 结果的路径。

exit 不是 close。exit 对已有连接首先执行 shutdown 而不是 close，让可读侧继续工作；只有读侧关闭、剩余结构清理或截止时间到达时，才完成完整关闭。exit 不触发 onClosure；handler 的移除通过 onRemove 完成。退出期间发送到已有连接的数据仍按正常 inbound 路径处理。worker 收到 Exit 之后提交的 configure 失败数组需要包含 EXIT。

poller 的停止不使用共享的 stopped 布尔值。worker 在所有节点清理完成后，通过最后的显式 PTask 停止命令通知 poller 退出事件循环；poller 在自身线程处理该命令并在 finally 中关闭 mux 和 allocator，worker 等待其线程结束。顺序固定为先 poller、后 worker。

## 超时

poller 使用一个优先队列管理所有超时事件，按到期时间计算 mux 的阻塞时间。超时包含以下来源：

1. poller 内部超时，例如 TCP client 的连接初始化超时。由 poller 自己提交和处理。
2. worker 内部超时，例如 exit 的截止时间。worker 提交给 poller，到期后通知 worker，由 worker 执行内部动作，不调用 handler。
3. handler 发起的超时。worker 代为挂到 poller，到期后通知 worker，worker 只对发起时绑定的 handler 调用 onTimeout。
4. shutdown 的单连接等待超时。ref shutdown 在关闭写端后由 worker 提交，poller 在对应节点上到期移除结构并通知 worker；exit 发起的 shutdown 不建立单连接定时器，只依赖 exit 的全局截止时间。

超时事件不可撤销，也不会因为连接关闭从队列中删除。到期时依据所属节点身份或内部结构是否仍有效决定是否产生动作。handler 超时绑定目标 handler 和节点；连接关闭后的超时直接丢弃，不执行 onTimeout。poller 判断有效性使用自己的节点身份和状态，不使用 Ch.isAlive。

## 关闭流程的事件顺序

完整关闭会涉及以下动作，它们必须使用同一套清理协议，不能因为关闭原因不同而省略步骤：

- 停止读写关注并从 poller 移除节点。
- 回收 handler 生命周期。
- 关闭 socket。
- 回收 worker 结构。
- 回收 slot。

连接取消、连接初始化失败、handler close 提示、对端 FIN、exit 强制清理各自触发这些动作的时机不同，但最终顺序都必须是 poller 先确认移除，worker 再执行本侧清理。只有 ref 主动 close 才触发 onClosure；onClosure 在 poller 清理之前沿 outbound 链传播，onRemove 在 worker 卸载 handler 时执行。onInit 和 onRemove 成对成立：完成 onInit 阶段的 handler 必定在移除时进入 onRemove，没有完成 onInit 的 handler 不触发 onRemove。

## 错误边界

只对连接级别的可恢复失败提供 Failure：普通 native 网络错误、连接初始化超时，以及明确规定的 exit 拒绝。连接建立失败通过 configure 结果返回；连接建立后的普通 native 错误进入关闭流程。已过期 ref 或 shutdown 后的写请求直接忽略，不进入 Failure。

Worker.Engine 的固定错误槽位用于单次建立请求的同步失败收集；异步连接失败在 poller 回报后用同一槽位补齐关闭错误并发布结果。worker 收到 Exit 之后提交的 configure 返回包含 EXIT failure 的失败数组。exit 全局截止时间强制清理尚未完成的 Exit 前异步 configure 时，不产生 Failure，也不完成其结果容器。handler 和核心设施异常不转换为 Failure，也不尝试恢复 worker；worker 或 poller 崩溃之后，等待中的 configure 和连接处于未知状态，框架不负责完成它们。

## Java 实现约定

- jing-net 不使用 `volatile`。
- 字段排列为 static final 常量在前，实例 final 字段随后，可变字段最后。
- 能 final 的成员尽量 final；Ch 的 engine、socket、slot、options、resources 使用 final，各子类的 ref 使用 final，TcCh 的 serverCh 以及 TcCh/UCh 的 handler 数组和 mask 数组使用 final。
- TsCh 使用单个 handler 和 mask 字段，TcCh/UCh 使用同索引的并行数组；不使用 HandlerEntry record。
- TcCh/UCh 的 handler 数组和 mask 数组引用保持 final，先按 handler 数量分配，再由 worker 填充元素；TsCh 的单 handler 与 mask 在 Ch 构造后由 worker 填入。
- 删除 Ch.alive、Ch.isAlive 相关方法、Ch.dead、Ch.write、HandlerEntry。
- 连接有效性由节点状态判断；poller 定时器通过节点身份判断，不读取 Ch 存活字段。
- poller 停止通过显式 PTask 命令和线程结束同步完成，不使用共享 volatile 标志。
- Worker.Engine 使用固定 Failure[16] 槽位、错误计数和初始 -1 的 socket 槽位；建立操作返回 boolean，通过 `&&` 串联；失败时关闭 socket 并追加关闭错误，用 copyOfRange 生成结果数组。
- Ch 不再暴露写方法；父类只保留三者共有的 data/socket/close 和内部 timeout 桥接，各子类各自提供类型化 ref，TCP client 与 UDP 的兴趣、broadcast 状态和 TCP client 的 serverCh/isShutdown 由子类分别提供。
- net 自己的校验异常统一为 NetException；JDK 方法抛出的异常不包装；NetError 删除；现有主动抛出的 IllegalArgumentException 改为 NetException。

## 实现必须保持的不变量

1. 一个 Ch 对应一个 ChRef；每个 Ch 子类通过自身类型的 ref 方法返回绑定 ref；accept 产生的 TCP client Ch 能取得 server Ch。身份和线程对归属创建后不变。
2. slot 只由 worker 分配回收；两侧结构都移除后才能复用；过期 ref 操作直接忽略。
3. worker 与 poller 的共享命令批次必须经过 releaseFence/acquireFence 发布；waker 只负责通知。
4. configure 阻塞等待，结果通过 AtomicReference 发布；成功必须在初始只读注册完成后、onInit 之前发布；Exit 消息之前到达 worker 的 configure 按正常流程处理，Exit 之后到达 worker 的 configure 以 EXIT 失败；Exit 全局截止时间到达时仍未完成的 Exit 前异步 configure 不发布结果，线程保持阻塞并随进程退出。
5. handler 链按下列规则执行：onInit 为 inbound 顺序再 outbound 顺序；onRemove 为 inbound 逆序再 outbound 逆序；onClosure 只在 ref.close 时沿 outbound 顺序固定传播；onUpdate/onTimeout 单体触发；可选事件通过 broadcast 传播。
6. onInit 时的初始状态在 poller 上是只读，connect 过程对 handler 不可见。
7. 兴趣修改通过具体子类 mask、worker 比对、poller ack 和 onReadabilityChanged/onWritabilityChanged 调用闭环；TCP client 与 UDP 语义一致，写能力变化先于读能力变化。
8. close 是提示位，不是立即关闭；close 开始后 ref 失效，清理必须先 poller 后 worker。
9. shutdown 只关闭写端并忽略后续写请求，保留读端直到 recv 返回 0 或单连接 Duration 到期；ref shutdown 超时由 poller 移除结构并通知 worker；exit 发起的 shutdown 只使用全局计时；exit 强制清理也必须走正常顺序，且先停 poller 再停 worker。
10. 同一方向链不允许重复 handler 类型，重复配置在 Conf 赋值阶段直接抛出异常；resources 和 onChildResources 数组使用 Objects.requireIdentity 拒绝值类型，并拒绝同一对象引用重复出现。
11. 写能力变化先通知，读能力变化后通知；poller 处理事件时也先可写后可读。
12. inbound recv/recvfrom 和 accept 的职责固定：poller 执行接收并转换为 byte[]，worker 执行 accept 和结构创建；outbound 不实现 send。
13. jing-net 不使用 volatile；跨线程状态通过明确的归属、handoff fence、队列和 AtomicReference 发布；poller 停止通过显式命令。
14. Worker.Engine 的失败收集和 socket 获取使用固定槽位；失败时关闭 socket 并把关闭错误追加到结果，通过 copyOfRange 返回 Failure[]。

## 后续事项

- ChRef.queue、ChRef.slot 和 Coor.queue 的可见性收窄另行处理，本阶段保持现状。
