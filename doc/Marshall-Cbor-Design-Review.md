# jing-marshall-cbor 设计复盘与精简建议

> 对比基准：手写的 `jing-marshall-json`
> 对比对象：`jing-marshall-cbor`
> 状态：设计分析文档，未修改任何实现代码
> 参考：[Marshall-Cbor.md](./Marshall-Cbor.md)、[Marshall.md](./Marshall.md)、`jing-marshall-json/README.md`

> 注：本文记录的是精简前的设计复盘。当前实现已按第 5、6、9 节的建议收敛，UTF-8 校验器也已移至
> `jing-common`；最新行为以 [Marshall-Cbor.md](./Marshall-Cbor.md) 为准。

## 0. 结论摘要

CBOR 的骨架与 JSON 是合理对应的：编译期元数据、heap/segment 双上下文、显式栈节点、每种格式自己的 `Context` 与 `Node`、`Continue/Finished/NewXxx` 结果枚举，这些部分应当保留。

真正让当前 CBOR 实现显得臃肿的，不是它比 JSON 多了几个 CBOR 基础类型，而是它同时承担了两个角色：

1. **Marshall 的 CBOR 格式实现**：把 Java 对象、数组、集合、map 按 `MarshallInfo` 写成 CBOR。
2. **通用 CBOR 值树与标签编解码器**：用 `CborValue` 表示任意 CBOR 数据项，支持任意 map key、任意 tag、嵌套容器往返。

第二个角色带来了完整值模型、两套遍历栈、标签与 transformer 的强耦合、`CborNull`/`CborArray`/`CborMap`/`CborMapEntry` 等额外公开类型，以及 `serializeCborValue`/`deserializeCborValue` 两条独立路径。这是当前实现“过于臃肿”的主要来源。

建议方向：

- 把 **通用 `CborValue` 值树从核心类型映射路径中移除**，至少从 transformer 契约中移除；如果确实需要通用树，把它作为独立的可选能力，而不是核心 `CborSerializer`/`CborDeserializer` 的基础。
- 用与 `JsonPrimitiveType` 对齐的 **`CborPrimitiveType`** 作为 transformer 的基础类型；需要标签时，标签只包裹基础值，不再包裹任意 `CborValue` 树。
- 保留 CBOR 格式确实需要的差异：长度前缀、major type、字节串、固定宽度的 Java 浮点、按 text 校验 UTF-8、读取端对 definite/indefinite 的支持。
- 去掉当前实现中属于“实现选择”而非“格式必需”的分支和状态：include-null 模式下的临时 entry 数组、`index`/`pendingValueSkipped` 的重复记账、`charBufferSize` 的向量对齐残留、七份结构相同的原生数组解码循环等。

一句话概括：**CBOR 应当继续做“Java 类型的 CBOR 格式实现”，不要顺手做成一个完整的通用 CBOR AST 库；通用 AST 如果要保留，应当是与核心解耦的可选能力。**

## 1. 对比口径与量级

本次主要阅读了两个模块的 `src/main/java`，并对照了 CBOR 的测试和 `doc/Marshall-Cbor.md`。

| 指标 | jing-marshall-json | jing-marshall-cbor |
|---|---:|---:|
| 主代码文件数 | 22 | 29 |
| 主代码行数 | 7127 | 5124 |
| 测试类数 | 8 | 8 |
| `@Test` 方法数 | 61 | 108 |
| 值模型 | `JsonPrimitiveType`，3 个实现 | `CborValue`，9 个实现；另有 `CborMapEntry`、`CborFloatWidth` 等 |

这里有两个值得注意的事实：

- **CBOR 主代码行数反而比 JSON 少约 2000 行**。JSON 的 `JsonNumberUtil`、字符串转义、缩进输出、heap/segment 两套字符串编码占了大量代码；CBOR 不需要这些。
- **CBOR 的公开类型和测试数量更多**，多出来的主要是 `CborValue` 完整值树、标签、half float、通用 `CborValue` 编解码等特性，而不是主类型映射本身。

所以“臃肿”主要不在总行数，而在**概念数量、公开 API 表面、值模型与类型映射的重复**。如果只盯行数，会误删真正有价值的性能路径；如果盯概念，就能看到最该收敛的部分。

## 2. JSON 的基线设计

### 2.1 分层

JSON 的层次很稳定：

```text
MarshallInfo / MarshallFacade（编译期生成）
        ↓
JsonSerializer / JsonDeserializer（入口校验、顶层类型选择）
        ↓
JsonSerializerNode / JsonDeserializerNode（结构遍历、字段赋值、结果枚举）
        ↓
JsonSerializerContext / JsonDeserializerContext（格式原语、heap/segment 缓冲）
        ↓
HeapWriteBuffer / SegmentWriteBuffer / HeapReadBuffer / SegmentReadBuffer
```

其中：

- `Node` 负责“当前对象/数组/集合/map 走到哪一步了”，并决定何时返回 `NewMarshallable`、`NewArray`、`NewCollection`、`NewMap` 等结果。
- `Context` 负责“一个 JSON 标量/字符串/数字/空白/分隔符怎么写、怎么读”，以及 heap/segment 两种缓冲的特化。
- 入口的 `process` 用一个显式增长数组维护节点栈，避免 Java 递归。

### 2.2 JSON 的核心约束

1. **类型解析在编译期和运行期都尽量静态**：字段类型来自 `MarshallInfo`，不靠反射发现字段。
2. **结构遍历与格式编码分离**：`Node` 不关心 heap/segment，只调用 `Context` 的格式方法。
3. **heap/segment 只在最底层分叉**：`Context` 是 sealed 抽象类，子类只做 unchecked 写/读。
4. **不使用递归**：嵌套对象、数组、map 全部通过显式栈处理。
5. **每次操作的状态都是临时的**：没有对象池、ThreadLocal、缓存注册表；每个顶层方法创建自己的上下文。
6. **结果枚举驱动控制流**：`Continue`、`Finished`、`NewMarshallable` 等，而不是在节点里直接递归子节点。
7. **格式特定选项只影响格式层**：例如缩进、空白、转义、数字字面量解析限制，不会改变 Java 类型映射语义。
8. **动态值模型只解决“编译期不知道具体类型”的窄问题**：`JsonPrimitiveType` 只包含 bool/number/string，容器仍然由 Java 数组、`Collection`、`Map` 和 marshallable 对象表示。

### 2.3 JSON 的值模型为什么只有三个

`JsonPrimitiveType` 的定位不是“通用 JSON 树”，而是“字段类型是动态的，但值只能是 JSON 原始值”时的桥梁：

- `JsonBoolType`：布尔值；
- `JsonNumberType`：保留原始数字字节，避免解析后再格式化的损失；
- `JsonStrType`：字符串。

JSON 的对象和数组不需要 `JsonObject`/`JsonArray`，因为：

- 对象由 marshallable bean 或 `Map` 表示；
- 数组由 Java 数组或 `Collection` 表示；
- 这两类结构已经由 `MarshallInfo` 的泛型信息驱动。

这也是 JSON 实现简洁的关键：**值模型不复制容器，容器只存在于 Java 类型系统里。**

## 3. 从 JSON 到 CBOR：格式必须带来的变化

这一节的变化是 CBOR 二进制格式本身决定的，应当保留，不应因为“和 JSON 不一样”而删掉。

### 3.1 字符串：从转义文本到长度前缀 + 原始 UTF-8

JSON：

- 字符串以 `"` 开始和结束；
- 需要转义 `"`、`\`、控制字符，可选转义 `/`；
- 写入前不知道 JSON 字符串的“长度”，因为长度由引号和转义后的字节内容隐式决定；
- 解码时扫描引号、转义、UTF-8，并校验 `\uXXXX` 和 surrogate pair。

CBOR：

- text string 是 major 3，head 中是 **UTF-8 字节长度**；
- 内容没有引号和转义；
- 长度必须在写 payload 前确定；
- 解码时先读 head，得到长度，再读取并校验 UTF-8。

因此 CBOR 的 `serializeStr` 必须处理“长度前缀”问题：

1. 先按 `String.length()`（UTF-16 字符数）写一个临时 head；
2. 直接在目标缓冲区编码 UTF-8；
3. 最终 UTF-8 字节数与临时 head 不同宽时，回填 head 或把已写数据右移后重写 head。

当前实现用 `asciiScratch` + `utf8Scratch`、`ShortVector` S2B、`putAsciiVector`、`moveBytes` 完成这件事。这个复杂度是 CBOR 字符串格式决定的，并且是值得保留的性能路径；不要为了“精简”改成每个字符串都 `String.getBytes(UTF_8)`，那会引入分配和复制。

相关的必要差异还包括：

- `char` 在 JSON 中是单字符字符串，在 CBOR 中也是单字符 text，但 CBOR 的长度是 1/2/3 字节，而不是字符数；
- CBOR 的 text 不接受单独 surrogate，`serializeChar` 和字符串扫描都要拒绝；
- CBOR 的 `serializeUtf8BytesAsStr` 用于预编码的映射名/枚举名，和 JSON 的 `serializeNonEscapedUtf8BytesAsStr` 语义相同，只是 JSON 需要按是否转义分成两条路径。

### 3.2 数字：从十进制字面量到二进制 major type

JSON：

- 整数/浮点都是 ASCII 数字字面量；
- 需要解析、验证、格式化和最短表示；
- 因此有大量 `JsonNumberUtil` 逻辑。

CBOR：

- 整数是 major 0/1，负数写成 `-1 - value`；
- Java `float` 固定 `0xfa + float32`，Java `double` 固定 `0xfb + float64`；
- 读取时按目标 Java 类型做范围检查；
- 不需要 JSON 的数字解析器、十进制格式化器和 `maxNumberBytes`。

这是 CBOR 比 JSON 小很多的直接原因。`CborNumberUtil` 只需要 major/ai 分解、half 转换等少量逻辑。

### 3.3 字节数组：从数字数组到 byte string

JSON 没有二进制类型，所以当前 `JsonSerializer.serializeByteArray(byte[])` 把 `byte[]` 写成 JSON 数字数组。

CBOR 有 major 2 byte string，因此：

- `byte[]` 直接写 major 2；
- 反序列化时直接复制 payload；
- 长度受 `maxBytesBytes` 限制；
- 不需要逐字节数字转换。

这是格式必需的变化，也是 CBOR 语义上正确的地方，不应再改回“数字数组”。

### 3.4 容器：从分隔符到 head + definite/indefinite

JSON：

- 对象用 `{`、逗号、`}`；
- 数组用 `[`、逗号、`]`；
- 容器长度由分隔符隐式决定；
- 序列化器不需要预先知道容器长度，节点可以边遍历边输出；
- 反序列化器靠分隔符判断容器结束。

CBOR：

- 数组/ map 使用 major 4/5 的 head；
- head 可以带 definite 长度，也可以用 indefinite 形式，以 `0xff` break 结束；
- 序列化器在写 head 时必须决定“长度是否已知”；
- 反序列化器要同时处理 definite 和 indefinite；
- CBOR 对象/map 的 key 在 Java 类型映射中仍然限制为 `String`/`CharSequence`，与 JSON 一致；但 `CborValue` 通用模型允许任意 `CborValue` 作为 key，这是通用 CBOR 能力，不是 Java 类型映射所必需的。

当前实现的容器策略是：

| 容器 | 当前写法 | 原因 |
|---|---|---|
| bean 对象，`serializeNullInObjOrMap=true` | definite map，数量为所有非 `skipSerializing` 字段数 | 字段数已知 |
| bean 对象，默认 `false` | indefinite map | null 省略后数量未知 |
| `Map`，`serializeNullInObjOrMap=true` | 先把过滤掉 null key 的 entry 收集到数组，再写 definite map | 需要知道过滤后的数量 |
| `Map`，默认 `false` | indefinite map | null 省略后数量未知 |
| Java 数组 / `List` | definite array | 长度已知 |
| 非 `List` 的 `Collection` | indefinite array | 实现选择：不调用 `size()`，边迭代边写 |
| `CborValue` 的 array/map | definite | 值模型自身知道元素数量 |

这张表里需要区分两类：

- **格式驱动**：长度是否能在写 head 前知道。知道时用 definite，通常是 RFC 8949 4.1 的 preferred 选择；不知道时用 indefinite，这是 CBOR 允许的流式写法。bean 对象和 map 在省略 null 时数量未知，用 indefinite 是有依据的。
- **实现选择**：是否愿意为了得到长度做一次预扫描、是否信任 `Collection.size()`、是否为 `Map` 建一个临时 entry 数组。这些不是格式强制的。

这部分是当前 CBOR 比 JSON 多出复杂度的主要来源之一，后面第 4.3 节会单独讨论。

### 3.5 UTF-8 校验范围

JSON 入口在解析前对整个文档调用 `validate()`，因为 JSON 文档整体必须是 UTF-8 文本。

CBOR 的 byte string 可以包含任意字节，不能对整段输入做 UTF-8 校验；只能对 major 3 的 text payload 做校验。因此 CBOR 采用“读 text 时校验”的策略：

- `deserializeString` / `decodeUtf8` 校验；
- `skipString` 校验未知字段中的 text；
- `lookupMappedName` 在名称匹配失败时校验；
- byte string 不校验 UTF-8。

这是格式必需的变化。代价是 CBOR 把 UTF-8 校验器搬进了自己的模块，和 JSON 的 `Utf8Validator` 形成了两份高度相似的实现。

### 3.6 序列化 API 的小变化

CBOR 与 JSON 的顶层 API 基本一一对应：

- `serializeMarshallableObject`
- `serializeArray`
- `serializeCollection`
- `serializeMap`
- 8 种原生数组的 `serializeXxxArray`
- 反序列化对应方法

必要的差异：

- CBOR 的 `serializeByteArray` 写 major 2，不是数字数组；
- CBOR 增加了 `serializeCborValue`/`deserializeCborValue`（这是通用值模型带来的，不是 Java 类型映射必需）；
- CBOR 的顶层方法在返回前统一 `commit` 读位置；JSON 的原生数组反序列化方法目前没有 `commit`，这是两者的行为差异，CBOR 的行为更一致，建议保留 CBOR 的修正方向，不要为了“镜像”而退回去。

## 4. 超出格式必需的设计漂移

这一节是本次文档的重点。下面这些变化不是 CBOR 二进制格式本身要求的，而是当前实现做出的设计选择；其中一部分造成了明显的臃肿。

### 4.1 完整的 `CborValue` 值树：最大的结构性问题

当前 `CborValue` 是一个完整的 CBOR 数据模型：

```text
CborValue
├── CborBool
├── CborInteger
├── CborFloat(bits, width)
├── CborText
├── CborBytesType
├── CborArray(List<CborValue>)
├── CborMap(List<CborMapEntry>)
├── CborNull
└── CborTaggedType(long, CborValue)
```

它覆盖了 CBOR 的标量、容器、标签、字节串、浮点宽度、null。围绕它还有：

- `CborSerializerContext.serializeCborValue` 的独立 `Deque<CborValue>` 序列化栈；
- `CborDeserializerContext.deserializeCborValue` 的独立 frame 栈（`CborValueFrame`、`CborArrayFrame`、`CborMapFrame`、`CborTagFrame`）；
- `CborSerializerNode` / `CborDeserializerNode` 中针对 `CborValue`、`CborTaggedType`、`CborBytesType` 的直通映射；
- 顶层 `serializeCborValue`/`deserializeCborValue` API。

这就是“两套引擎”：

```text
Java 类型图 → CborSerializerNode → CborSerializerContext → wire
Java 类型图 → CborSerializerNode → CborValue → CborSerializerContext → wire

wire → CborDeserializerContext → CborDeserializerNode → Java 类型图
wire → CborDeserializerContext → CborValue frame 栈 → CborValue
```

它和 JSON 的差异不只是“多几个类型”，而是**值模型从“原始值桥梁”变成了“任意树”**。

JSON 没有 `JsonObject`/`JsonArray`/`JsonNull`，因为 Java 的 bean、`Map`、数组、`Collection` 已经承担了容器角色。`JsonPrimitiveType` 只是动态字段的窄桥。CBOR 当前把容器也放进了值模型，然后为它重新实现了一套序列化/反序列化遍历。这就是为什么会有 `CborArray`、`CborMap`、`CborMapEntry`、`CborNull`、`CborTaggedType`，以及两个额外的显式栈。

**建议：**

- 如果业务没有“在字段里保存任意嵌套 CBOR 树”的明确需求，把 `CborValue` 从核心类型映射路径中移除，改为类似 `JsonPrimitiveType` 的 `CborPrimitiveType`；
- 如果确实需要通用树，把它作为可选 API/可选模块保留，核心 typed 路径不引用它；
- 不要让 transformer 契约依赖完整 `CborValue` 树。

### 4.2 Transformer 的 builtin 从“格式基础值”变成“tag + 任意值”

JSON 的 transformer 契约：

- JSON 的 `builtinType()` 必须是 `JsonPrimitiveType` 或其子类；
- `JsonSerializerOption` 同时构建 `customFuncMap` 和 `customArrFuncMap`；
- 自定义类型的对象和数组都可以通过 transformer 转换；
- 代价是只能表达 bool/number/string，但足够作为 Java 对象与 JSON 原始值之间的桥梁。

CBOR 的 transformer 契约：

- `builtinType()` 必须 **恰好是** `CborTaggedType.class`；
- `CborTaggedType` 的 payload 是 `CborValue`；
- 为了支持 tag，`CborValue` 树被强制纳入 transformer 路径；
- `CborSerializerOption` / `CborDeserializerOption` 只有 `customFuncMap`，没有对应的 `customArrFuncMap`；
- 需要区分“代码里有 `customArrFuncMap`”和“数组自定义类型实际能工作”：从 JSON 的代码路径看，数组元素会递归到元素的 `customFunc`，`customArrFuncMap` 并不是数组自定义类型的主路径；它的键是 `customType`，而数组分支按数组 class 查找。因此不能简单把“CBOR 没有 `customArrFuncMap`”等同于“CBOR 不支持自定义类型数组”。

同一类 `BigDecimal` 的测试就很直观：

- JSON 的 `BigDecimalTransformer` 映射到 `JsonNumberType`，即 JSON number；
- CBOR 的 `BigDecimalTransformer` 映射到 `CborTaggedType(1000, CborText(...))`，即 tag 1000 + text。

这两种写法各有合理性：JSON 用 number 表达数字语义，CBOR 用 tag 表达“带类型的扩展值”。但它说明了两件事：

1. **transformer 的 builtin 类型已经不再对齐**，用户无法用一套相同的思路写两种格式的 transformer；
2. **CBOR 为了 tag 把完整的 `CborValue` 拖进了公共 API**，而这个 tag 本身并不需要承载任意容器树。`BigDecimal` 只需要“tag + text”或“tag + 基础值”。

**建议：**

- 引入 `CborPrimitiveType`（bool、integer、float、text、bytes），使 transformer 的 `toBuiltin`/`toCustom` 与 JSON 的 `JsonPrimitiveType` 对称；
- 如果必须保留 CBOR tag，让 `CborTaggedType` 只包裹一个 CBOR 基础值（并限制嵌套），不要以任意 `CborValue` 作为 payload；
- 如果不需要 tag，直接删掉标签路径，transformer 只映射到 `CborPrimitiveType`；
- 数组/集合中的自定义类型应通过**元素级 transformer**处理；不要急着补 `customArrFuncMap`，除非先确认 JSON 的这条整体转换路径真的已经生效，并且性能分析证明需要整体转换。

### 4.3 容器长度策略与“实现类型”/“null 选项”耦合

当前 `CborSerializerNode` 的 definite/indefinite 选择同时受三件事影响：

1. `serializeNullInObjOrMap`；
2. 运行时集合是不是 `List`；
3. 对象/map 中是否有 null 值。

结果是一个逻辑上相同的 Java 值，可能因为实现类型不同而写出不同的 CBOR：

- `List<Integer>` 写 definite array；
- `LinkedHashSet<Integer>` 写 indefinite array；
- 同样是 `Map<String,Integer>`，打开/关闭 null 选项会改变 map 的 head 形式；
- 同样的 bean 类型，null 字段是否存在会改变 map 的 head 形式。

其中“null 选项影响 head”在一定程度上是 CBOR 格式的必然结果：省略 null 后，写 head 前不知道最终 entry 数量。但当前实现有两个可以精简的点：

#### 4.3.1 `Map` 在 include-null 模式下的 entry 数组

`CborSerializerNode.processMap` 在 `serializeNullInObjOrMap=true` 时：

- 先遍历 `map.entrySet()`；
- 过滤掉 null key；
- 把每个 entry 放进 `ArrayList`；
- 转成 `Map.Entry[]`；
- 写 definite map head；
- 再遍历这个数组。

这引入了一个临时的 entry 数组，和 JSON README 强调的“每次操作只产生临时、无池化状态”并不冲突（它是临时的），但它是一次明显的中间存储，而且主要是为了得到过滤 null key 后的数量。

可以改为：

- 先对 `entrySet()` 做一次只读计数（不保存 entry），再遍历一次写数据；
- 或者接受 indefinite map，去掉计数和临时数组（如果更重视一次遍历而不是 preferred 长度）。

如果选择计数方案，应明确：`Map` 在序列化期间不应被并发修改；否则两次遍历可能不一致。当前实现也同样假设 map 不被并发修改。

#### 4.3.2 `Collection` 的 `List`/非 `List` 分流

当前代码把 `Collection` 分成 `LIST` 和 `COL` 两种节点：

- `List` 用 `size()` 写 definite array；
- 其他 `Collection` 用 `iterator()` 写 indefinite array。

但 `Collection.size()` 本身就是接口契约的一部分。也就是说，非 `List` 集合的长度并非“无法知道”，而是当前实现选择不调用 `size()`。如果保持这个选择，应在文档中明确“serializer 不对任意 `Collection` 调用 size”，否则读者会认为这是一个可优化但未优化的遗漏。

从“与 JSON 一致”的角度，更推荐：

- **所有 `Collection` 都通过 `size()` 写 definite array**，`List` 与非 `List` 只在迭代方式上不同，不再影响 wire format；
- 这样可以删除 `COL` 的 indefinite 分支，合并 `LIST`/`COL` 两种节点类型（或至少让二者共用 head 逻辑）；
- 如果确实要支持“size 不可靠或代价高的集合”，则应采用统一的 indefinite 策略，而不是只对非 `List` 特判。

### 4.4 `skipDeserializing` 的行为漂移

JSON 的序列化节点检查 `skipSerializing`，但 JSON 反序列化节点没有实现 `skipDeserializing`。CBOR 反序列化节点则额外实现了 `skipDeserializing`：

- 读取字段时判断 `skip`；
- 原始类型字段通过 `skipPrimitiveValue` 跳过；
- 非原始类型字段通过 `pendingValueSkipped` 标记，等子节点完成后再决定是否把结果写入 builder；
- `setObjValue` 统计 required 字段时也排除 `skipDeserializing`。

这不是 CBOR 格式导致的变化，而是行为扩展。它本身可能是合理的，但当前状态是：

- 两种格式对同一个 `MarshallAttr` 语义不一致；
- CBOR 反序列化节点因此多了 `pendingValueSkipped`、`skipPrimitiveValue` 等状态和分支；此外 `index` 计数和 bitmap 又形成了一套重复记账；
- 如果这确实是共享语义，JSON 也应该实现；如果不是，就不应只让 CBOR 承担复杂度。

**建议：**

- 先确定 `skipDeserializing` 是否是 Marshall 的公共语义；
- 如果是，考虑把“跳过字段”的逻辑放在格式层可复用的位置，让 JSON/CBOR 采用相同规则；
- 如果不是，删掉 CBOR 的这套额外分支，让 CBOR 对齐 JSON。

### 4.5 `charBufferSize` 的向量对齐残留

JSON 的 `JsonDeserializerOption.setCharBufferSize` 会把值向上对齐到 `ByteVector.SPECIES_MAX.length()`，因为 JSON 字符串解码使用向量 `B2S` 转换，需要对齐的 `char[]`。

CBOR 的 `CborDeserializerOption.setCharBufferSize` 也做了同样的对齐，并且这个 setter 是 `CborDeserializerOption` 中唯一使用 `ByteVector` 的地方。但 CBOR 的字符串解码路径：

- heap 路径直接用 `new String(bytes, position, length, UTF_8)`；
- segment 路径是标量 UTF-8 解码，使用 `charBuffer`，但没有向量操作。

因此：

- `charBufferSize` 的向量对齐对 CBOR 没有实际意义；
- `charBuffer` 只在 segment 路径使用，heap 路径不使用；
- 这个选项来自 JSON 的复制，而不是 CBOR 的设计需要。

**建议：**

- 如果保留 `charBufferSize`，取消向量对齐，或者让 CBOR 的字符串解码真正需要这个对齐（目前不需要）；
- 更简单的做法是删除 `charBufferSize` 选项，使用固定的初始 buffer 大小；如果未来确需调优，再把它作为内部常量，而不是公开选项；
- 或者至少统一 heap/segment 的字符串解码路径，避免“选项只在一条路径生效”。

### 4.6 顶层 `commit` 行为差异

CBOR 的顶层方法统一在返回前 `commit` 读位置，包括原生数组方法；JSON 的原生数组反序列化方法（`deserializeByteArray`、`deserializeBooleanArray` 等）直接返回，没有 `commit`。

这不是 CBOR 的臃肿，而是一个值得注意的行为差异：

- CBOR 的行为更适合“一个 buffer 连续读多个值”；
- JSON 的行为会让调用方在读取原生数组后无法可靠地继续读后续数据；
- 如果 JSON 的设计意图是“调用方只读一个顶层值”，也应在文档中说明。

**建议：** 保留 CBOR 的统一 commit 语义；如果要严格镜像，应修 JSON，而不是让 CBOR 退化。

### 4.7 防御性拷贝不一致

`CborArray` 和 `CborMap` 在构造时使用 `List.copyOf` 做防御性拷贝；`CborBytesType` 直接保存 `byte[]`，没有拷贝。

这不是大问题，但属于值模型内部契约不一致：

- 如果 `CborValue` 要作为不可变值模型，`byte[]` 应复制，或者在文档中明确“byte array 按引用持有”；
- 如果允许可变数组，那么 `CborArray`/`CborMap` 的 `copyOf` 又是另一种策略；
- 修改任何一个都可能影响性能与调用方预期，应在确定值模型边界后统一处理。

### 4.8 通用值树的深度限制与跳过逻辑存在不对称

如果保留 `CborValue` 树，需要补齐两个设计缺口：

1. **序列化深度限制**：`CborSerializerContext.serializeCborValue` 使用显式 `Deque<CborValue>`，但不检查 `option.maxNestedSize()`；而 `CborDeserializerContext.deserializeCborValue` 会用 `pushFrame` 检查嵌套深度。typed 路径的 `process` 也会检查深度。序列化一个深层 `CborValue` 树因此绕过了限制。
2. **未知字段中的 tag 跳过**：`CborDeserializerNode.dummyResult` 遇到 major 6 tag 直接抛出 `tag not supported`，但 `CborValue` 本身支持 tag。如果 typed 字段的未知字段里出现 tag，typed 解码会失败，而通用 `deserializeCborValue` 能读。这意味着“支持 tag”的语义只覆盖了部分路径。

这两点与精简不直接相关，但如果保留通用树，应当让 typed/generic 两条路径的深度和跳过语义一致；如果删除通用树和 tag，这两点也自然消失。

### 4.9 `CborBytesType` / `CborText` / `CborInteger` 等命名与角色

当前命名混合了两种风格：

- JSON：`JsonBoolType`、`JsonNumberType`、`JsonStrType`，统一 `Type` 后缀；
- CBOR：`CborBool`、`CborInteger`、`CborFloat`、`CborText`、`CborNull`、`CborArray`、`CborMap` 没有 `Type` 后缀，只有 `CborBytesType` 有。

如果引入 `CborPrimitiveType`，建议统一命名风格，至少在文档中明确每个类型的角色：

- 哪些是“基础值”；
- 哪些是“通用树节点”；
- 哪些是“Transformer 的 builtin 桥”。

命名本身不造成逻辑臃肿，但会影响用户理解 API 的边界。`CborBytesType` 这个 `Type` 后缀来自 JSON 的 `JsonNumberType`，但在 CBOR 里它和 `CborText` 是平级的，保留这个后缀反而会让人误以为它属于另一个层次。

## 5. 建议的目标设计

### 5.1 先确定 CBOR profile

JSON 并不是实现了 RFC 8259 的所有行为，而是实现了一个与 Java 类型系统匹配的子集：

- map key 只支持字符串；
- 不支持任意嵌套泛型；
- transformer 只能映射到 JSON 原始值；
- 浮点有自己的最短表示策略。

CBOR 也应该明确一个 profile，而不是把“完整 CBOR”全部带进核心：

| 决策点 | 建议 | 理由 |
|---|---|---|
| Java 类型映射 | 与 JSON 保持一致，额外支持 `byte[]` → major 2 | 格式必需 |
| 普通字段的 map key | 仅 `String`/`CharSequence` | 与 JSON 一致 |
| text/byte string | 只写 definite length；读取可拒绝 indefinite text/byte | 与当前实现和 JSON 思路一致 |
| 数组/Collection | 建议全部用 `size()` 写 definite；读取接受 definite/indefinite | 消除 List/非 List 的 wire 差异 |
| 对象/map | 长度能预知时 definite，不能预知时 indefinite；这一判断应在节点中显式表达，不要和 Collection 实现类型、临时数组等混在一起 | 遵循 RFC preferred 原则 |
| Java float/double | 写固定 float32/float64 | 与 JSON 的精度语义一致 |
| 任意 CBOR 值树 | 核心不需要；如要保留，作为独立可选 API | 避免两套引擎 |
| tag | 核心 typed 路径可选；如果支持，只包基础值 | 避免 transformer 依赖完整树 |
| 任意类型 map key | 仅在通用树/通用 CBOR API 中支持 | 与 Java map 映射区分 |
| 不认识的 tag/未知字段 | typed 路径跳过或明确拒绝；不能一半支持一半拒绝 | 语义一致 |

这个 profile 的核心思想是：**把 CBOR 当成“另一种线格式”，而不是“另一套 Java 值模型”。**

### 5.2 推荐的最小核心结构

与 JSON 对齐后，CBOR 核心应保留：

- `CborSerializer` / `CborDeserializer`
- `CborSerializerOption` / `CborDeserializerOption`
- `CborSerializerContext` / `CborDeserializerContext`
- `CborSerializerNode` / `CborDeserializerNode`
- `CborSerializeResult` / `CborDeserializeResult`
- `CborSerializeFunc` / `CborDeserializeFunc`
- `CborSerializerException` / `CborDeserializerException`
- `CborNumberUtil`（保留 major/ai 分解与 half 转换；half 是否保留由 profile 决定）
- `CborUtf8Validator`（或共享校验器）
- 新增 / 收敛后的 `CborPrimitiveType` 及其实现
- 如果 tag 是需求：`CborTaggedType`（仅包基础值）
- 可选的 `CborValue` 通用树：独立 API 或独立模块，不进入 typed 主路径

不再需要作为核心组成：

- `CborValue` 树类型：`CborArray`、`CborMap`、`CborMapEntry`、`CborNull`（如果通用树移出核心）
- 以 `CborValue` 为 payload 的 `CborTaggedType`
- `CborSerializerContext.serializeCborValue` 的独立栈
- `CborDeserializerContext.deserializeCborValue` 的 frame 栈

如果最终保留通用树，则上述“移出核心”应理解为“移出 typed 路径”，而不是一定删除文件。

### 5.3 Transformer 目标契约：只做“值类型 ↔ CBOR 标量”

#### 5.3.1 职责边界

Transformer 的职责应当是：**把有值语义的 Java 类型，映射为一个 CBOR 标量；不负责结构建模。**

判断规则：

| 类型特征 | 应走的路径 |
|---|---|
| 有字段、有结构的对象 | `@Marshallable` bean / record |
| Java 数组、`Collection`、`Map` | 使用框架已有的容器映射 |
| Java primitive / wrapper / `String` / `char` / `byte[]` | 内置映射，不用 transformer |
| enum | 内置枚举名映射，不用 transformer |
| 值为 `null` | Java `null`，由字段/容器层处理，不交给 transformer |
| 只有值语义、但需要自定义线表示（UUID、日期时间、BigDecimal、URI 等） | transformer 映射到 CBOR 标量 |

这条规则很重要：**有结构的类型用 `@Marshallable`，不要用 transformer 把它塞进 `CborBytes` 或 `CborText`；不要把数组整体当作一个自定义类型，再用 transformer 处理。** 前者会丢掉字段级 schema 和演化能力，后者会让 transformer 重新实现一套容器遍历。

#### 5.3.2 建议的 Transformer builtin 集合

建议把 transformer 的 builtin 限制为 CBOR 的 5 种标量：

| builtin | CBOR 线类型 | 典型用途 |
|---|---|---|
| `CborBool` | simple true/false | 自定义布尔语义、标志位 |
| `CborInteger` | major 0/1，Java `long` 范围 | ID、计数、epoch、纳秒、以最小货币单位表示的金额 |
| `CborFloat` | major 7 浮点 | 物理测量值、需要浮点语义的自定义数值 |
| `CborText` | major 3 UTF-8 text | UUID 文本、ISO 日期时间、BigDecimal 文本、URI |
| `CborBytesType` | major 2 byte string | UUID 16 字节、哈希、IP、BigInteger、协议二进制 |

这五个正好对应 CBOR 的标量集合，也对应 JSON transformer 的“原始值”思路；区别只是 CBOR 把整数、浮点、字节串分开表达，所以比 JSON 的 bool/number/string 多出 integer/float/bytes。

不建议放进 transformer builtin 的类型：

- `CborArray` / `CborMap`：结构类型应当走 bean/record 或 Java 容器映射；
- `CborNull`：Java `null` 已经由字段/元素层处理；transformer 只处理非 null 值；
- `CborValue`：那是通用 CBOR AST，不应成为 transformer 的返回类型；
- 任意 `CborTaggedType` 包容器：会把 tag 变成开任意结构树的入口，失去“标量为限”的边界。

#### 5.3.3 tag 的定位

Tag 是 CBOR 的语义注解，不是标量本身。它可以提升跨语言/自描述场景下的语义精确度，但**不是日常 transformer 的必要条件**。

建议分成两档：

1. **核心档（默认）**：Transformer 只返回上述 5 种标量。
   - 适合库内部往返、Java 字段类型已知、对端不依赖 CBOR tag 的场景。
   - 实现最简单，和 JSON 的 `JsonPrimitiveType` 完全对称。
2. **可选档**：允许 `CborTaggedType(tag, scalar)`，payload 只能是上述标量，不支持容器、不支持嵌套 tag。
   - 适合标准 tag：tag 0（date/time string）、tag 1（epoch time）、tag 2/3（bignum）、tag 32（URI）、tag 37（UUID）等。
   - 标准 tag 4/5（decimal fraction / bigfloat）的 payload 是数组，超出“tag 包标量”的范围；日常建议 BigDecimal 用文本或自定义 tag + 文本，不要为了一个标准 tag 打开任意容器。

也就是说：**把 tag 当作可选的“语义修饰符”，而不是 transformer 的基础类型；transformer 的基础类型始终是标量。**

#### 5.3.4 日常类型建议

| 自定义类型 | 推荐方案 | 说明 |
|---|---|---|
| `UUID` | `CborText`（默认）或 `CborBytesType(16 字节)`；可选 tag 37 + bytes | 文本可读、通用；bytes 更紧凑、精确；tag 37 是标准 CBOR 语义 |
| `LocalDate` / `LocalDateTime` | `CborText`（ISO-8601）；可选 tag 0 + text | 跨系统可读；需要标准语义时再用 tag 0 |
| `Instant` | `CborInteger`（明确单位）；可选 tag 1 + integer | tag 1 是标准 epoch 时间；若不用 tag，必须在文档中写清楚秒/毫秒/纳秒 |
| `BigDecimal` | `CborText`（`toPlainString()`）；可选自定义 tag + text | 不能映射为 `CborFloat`，否则会丢精度；标准 tag 4 需要数组，不属于最小契约 |
| `BigInteger` | `CborBytesType`（大端字节）或 `CborText`；可选 tag 2/3 + bytes | 使用标准 tag 时按标准的大端无符号 magnitude 编码，不要直接用 Java 二补码 |
| `Duration` | `CborInteger`（明确单位）或 `CborText` | 单位必须显式；不要用浮点表达精确时长 |
| `URI` | `CborText`；可选 tag 32 + text | 自然可读，标准 tag 只是语义增强 |
| IP 地址 | `CborBytesType`（4/16 字节）或 `CborText` | 二进制精确；文本可读 |
| 金额 | `CborInteger`（最小货币单位）或 `CborText` | 不要用 `CborFloat` 表达金额 |
| 不透明二进制 | `CborBytesType` | 适合哈希、签名、协议 payload；但不要把本应是 bean 的结构藏进 bytes |
| 自定义 ID | `CborInteger`（能放入 long 时）、`CborText` 或 `CborBytesType` | 先确定是否真的需要文本可读性 |

#### 5.3.5 数组与集合

数组和集合不需要单独的“数组 transformer”：

- 字段类型是 `List<UUID>` 时，元素类型是 `UUID`，每个元素走 UUID 的 transformer；
- 字段类型是 `UUID[]` 时，`MarshallInfo` 能给出组件类型 `UUID`，同样逐元素转换；
- `List<LocalDate>`、`Map<String, UUID>` 同理。

因此建议：

- **不新增 `customArrFuncMap`**，除非确认现有 JSON 的这条路径确实已经接通，并且有明确性能需求；
- 数组/集合的遍历继续由 `Node` 负责，transformer 只处理单个元素；
- 不要让 transformer 直接返回 `CborArray` 或用 `CborBytes` 编码整个数组。

这样 transformer 的契约就稳定为：**一个自定义值 → 一个 CBOR 标量（或可选的一个 tag + 标量）。**

#### 5.3.6 BigDecimal 是否应该作为 builtin

建议：**不要把 `BigDecimal` 作为 `jing-marshall` 的核心 builtin；默认继续把它当作自定义值类型，由 transformer 映射。**

理由：

1. **它不是“格式无关的单一值”。** 同一个 `BigDecimal` 在不同格式里的自然表示不同：JSON 是数字字面量，CBOR 的标准语义是 tag 4 + 两元素数组 `[exponent, mantissa]`，如果不用标准 tag 就只能用文本或自定义 tag。让它成为核心 builtin，会迫使核心层内置一套跨格式的 decimal 策略；这不是 Marshall 元数据层的职责。
2. **CBOR 的标准 tag 4 会破坏标量 transformer 契约。** tag 4 的 payload 是数组，不是标量。为了让 `BigDecimal` 成为 builtin 而把 `CborArray` 放回 transformer，等于重新打开刚收敛掉的通用容器路径；只为一个类型打开这个口子不划算。
3. **它是 transformer 机制存在的典型场景。** JSON 和 CBOR 的测试里都已经用 transformer 验证了 `BigDecimal` 的往返。`BigDecimal` 不是没有 transformer 就处理不了；相反，它是展示“用户自定义值语义”如何与格式解耦的好例子。
4. **会引出无休止的 builtin 边界。** 如果 `BigDecimal` 可以 builtin，那么 `BigInteger`（tag 2/3）、日期时间（tag 0/1）、UUID（tag 37）也都符合“常见值类型 + 标准 tag”的特征。核心层不应变成一个 JDK 类型注册表；这些类型统一走 transformer 更符合当前设计。
5. **优先级和兼容性代价。** 当前选项禁止 transformer 覆盖 builtin。以后再把 `BigDecimal` 改成 builtin，会让已有的 `BigDecimalTransformer` 失效，且线格式变化；如果现在没有充分理由，不要提前锁死这个策略。

建议的默认策略：

- **JSON**：`BigDecimal` → `JsonNumberType`（保留精确十进制文本）或 `JsonStrType`（需要明确字符串语义时）；不要映射到 `double`/`float`。
- **CBOR（标量契约）**：`BigDecimal` → `CborText` 或自定义 tag + text；保留精度，不用 `CborFloat`。
- **CBOR（需要标准 tag 4 / Jackson 互操作）**：把 `BigDecimal` 作为 CBOR 模块内的一个**专门标准类型**处理，例如专门的 `CborDecimalFraction`，其结构固定为 `tag 4 + [exponent, integer/bignum mantissa]`，而不是把任意 `CborArray` 放进 transformer。

也就是说，**推荐“transformer 作为默认，标准 tag 4 作为可选的 CBOR 特殊能力”**，而不是“核心 builtin BigDecimal”。如果项目明确把金融十进制作为一等数据类型，并且必须和 Jackson 的 tag 4 双向互通，再考虑第二种方案；即便采用，也应限制为固定的 decimal-fraction 结构，而不是开放容器。

### 5.4 容器策略建议

分三层看：

1. **数组/集合**：所有 `Collection` 用 `size()` 写 definite；`List` 和非 `List` 只影响迭代优化，不影响 wire。这样可以合并 `LIST`/`COL` 的 head 逻辑，并删除 serializer 的 indefinite array 分支。
2. **对象**：字段数量从 `MarshallInfo` 可知。如果 `serializeNullInObjOrMap=true`，写 definite；否则 indefinite。保持当前策略是合理的，因为省略 null 后数量未知。
3. **Map**：如果 `serializeNullInObjOrMap=true`，建议用一次只读计数替代 `Map.Entry[]` 临时数组；如果不想扫两遍，就统一写 indefinite，并在文档中说明“这是为了单次遍历而接受非 definite”。不要保留“临时数组 + 两遍”的实现而称之为必要。

同时，读端应继续接受 definite 和 indefinite，因为外部 CBOR 可能来自其他实现。不要把“本库写出的形式”误当成“外部输入只能长这样”。

## 6. 精简清单（按优先级）

### P0：先做架构决策，否则会反复重构

1. **移除核心的完整 `CborValue` 树，或把它移出 typed 路径。**
   - 现状：9 个 `CborValue` 实现 + `CborMapEntry`/`CborFloatWidth`，两套遍历栈。
   - 影响：公开 API、测试、transformer 契约都会变。
   - 建议：引入 `CborPrimitiveType`；通用树如确有需要，作为可选能力保留。
2. **重定义 transformer 的 builtin 类型。**
   - 现状：强制 `CborTaggedType`，payload 为 `CborValue`；数组自定义类型实际走元素级转换。
   - 建议：基础值契约 + 可选的“tag 包基础值”；数组/集合继续由元素级 transformer 处理，不新增 `customArrFuncMap`。
3. **决定 `skipDeserializing` 是否属于公共语义。**
   - 现状：只有 CBOR 反序列化实现，JSON 没有。
   - 建议：要么两边统一，要么删掉 CBOR 的额外分支。
4. **确定容器策略。**
   - 建议：数组/集合统一 `size()` definite；对象保持“已知长度 definite / 否 otherwise indefinite”；map 的 include-null 分支去掉临时 entry 数组，改为计数 pass 或统一 indefinite。

### P1：可以独立进行的代码精简

5. **去掉 `CborDeserializerOption` 中无意义的向量对齐。**
   - 现状：`setCharBufferSize` 用 `ByteVector.SPECIES_MAX` 对齐，但 CBOR 解码不用向量。
   - 建议：删除对齐；进一步考虑删除 `charBufferSize` 公开选项。
6. **去掉 `CborDeserializerNode` 的 `index` 计数与冗余条件。**
   - 现状：`setObjValue` 用 `index != required` 做快路径，随后又遍历 bitmap；`objValueResult` 在多处维护 `index`。
   - 建议：对象完成时直接根据 bitmap 检查 required 字段，删除 `index` 及相应递增逻辑。字段数很少，一次 bitmap 遍历的成本可忽略，复杂度收益明显。
7. **统一七种原生数组解码循环。**
   - 现状：`deserializeBooleanArray`、`deserializeShortArray`、`deserializeCharArray`、`deserializeIntArray`、`deserializeLongArray`、`deserializeFloatArray`、`deserializeDoubleArray` 各有一份“definite + indefinite”的近似复制代码。
   - 建议：抽取通用的 definite/indefinite 长度处理框架；具体元素的读取保留类型特化。至少把“读 head、检查 count、处理 break、扩容、构造结果”抽出来，减少七份重复。
8. **共享 UTF-8 校验器（可选，取决于依赖边界）。**
   - 现状：JSON `Utf8Validator` 与 CBOR `CborUtf8Validator` 各自维护向量 + 标量校验；JSON 还多一组 DFA 入口。
   - 建议：如果可以让 `jing-common` 或单独的共享模块承担 Vector API 依赖，就收敛为一份；否则至少明确“算法只有一份规范”，避免两边修复不一致。
   - 注意：把校验器移到 `jing-common` 会增加 `jing-common` 对 `jdk.incubator.vector` 的依赖，需要评估所有使用 common 的模块的运行时 `--add-modules` 影响。

### P2：清理与一致性

9. **统一防御性拷贝策略**：`CborBytesType` 与 `CborArray`/`CborMap` 的处理需要一致，或者在文档中明确例外。
10. **统一值模型命名**：如果引入 `CborPrimitiveType`，考虑把基础值统一成 `CborBoolType`/`CborIntegerType`/`CborFloatType`/`CborTextType`/`CborBytesType`，或明确保留现有命名的理由。
11. **修正顶层 commit 的文档/行为一致性**：保留 CBOR 的 commit，明确 JSON 原生数组是否需要修。
12. **如果保留通用树，补齐深度限制与 tag 跳过**：`serializeCborValue` 检查 `maxNestedSize`；`dummyResult` 支持 tag 的跳过；同时明确 indefinite text/byte 的支持边界。
13. **明确 `char` 的语义**：CBOR `char` 是单码点 text，反序列化要求 UTF-16 长度为 1；这与 JSON 的单字符字符串语义一致，但要在 profile 中写清楚 emoji / surrogate pair 不能作为单个 `char`。

## 7. 哪些东西不要为了“精简”删掉

以下复杂度是格式或性能目标带来的，建议保留：

- **字符串临时 head + 回填/memmove**：CBOR text 长度前缀决定的，且当前实现用向量 S2B 避免二次编码；不要退化为 `String.getBytes`。
- **heap/segment 两套 Context**：和 JSON 一样，是低层未检查读写的特化；合并会让中间层多很多分支。
- **显式栈与结果枚举**：这是“不使用递归”和节点复用的基础。
- **`CborNumberUtil` 的 head 分解**：CBOR 的数字编码本来就比 JSON 简单，不需要再拆分。
- **byte[] → major 2**：CBOR 相比 JSON 的关键语义优势。
- **读取端 definite/indefinite**：外部 CBOR 可能来自其他实现，读端不应只接受本库写出的形式。
- **UTF-8 边界校验**：CBOR text 和 byte string 的区别需要严格维护。
- **固定宽度 Java float/double**：与 Java 精度语义一致，不要为了“最短”把 `double` 自动缩成小宽度。
- **CBOR 的选项和限制**：`maxStringBytes`、`maxBytesBytes`、`maxArrayElements`、`maxMapElements`、`maxDummyElements`、`maxNestedSize` 是格式层安全边界，不是重复逻辑。

## 8. 建议的下一步

在动手改代码之前，建议先确认以下 6 个决策；它们会决定精简后的 API 和测试形态：

1. 业务是否真的需要字段持有任意嵌套 CBOR 树？如果不需要，`CborValue` 只保留基础值模型。
2. transformer 是否需要 CBOR tag？如果需要，tag 是否只包基础值？是否允许嵌套 tag？
3. 是否要求本库写出确定的 definite 容器？还是接受为流式/少一次遍历而写 indefinite？两者只能选一个作为默认契约。
4. 是否接受数组/集合中的自定义类型走元素级 transformer？当前 JSON 的实际路径也是元素级转换；除非确认整体数组转换有明确收益，否则不要新增 `customArrFuncMap`。
5. `skipDeserializing` 是否是公共语义？如果是，JSON 也要实现；如果不是，CBOR 去掉额外的 `pendingValueSkipped` 路径。
6. 是否允许把 UTF-8 校验器移到共享层，接受 `jing-common` 对 Vector API 的依赖？

如果只先做一件事，建议先做第 1 项：**把通用 `CborValue` 树与核心 typed 路径分开**。这是当前概念臃肿的最大来源，也是后续 transformer、容器、跳过逻辑能否简化的前提。

## 9. 与 Jackson CBOR 的能力差距

对照 Jackson CBOR 3.x 源码（与项目文档中对比的 3.2.2 同代）：

- [CBORGenerator.java](https://github.com/FasterXML/jackson-dataformats-binary/blob/3.x/cbor/src/main/java/tools/jackson/dataformat/cbor/CBORGenerator.java)
- [CBORParser.java](https://github.com/FasterXML/jackson-dataformats-binary/blob/3.x/cbor/src/main/java/tools/jackson/dataformat/cbor/CBORParser.java)
- [CBORWriteFeature.java](https://github.com/FasterXML/jackson-dataformats-binary/blob/3.x/cbor/src/main/java/tools/jackson/dataformat/cbor/CBORWriteFeature.java)
- [CBORReadFeature.java](https://github.com/FasterXML/jackson-dataformats-binary/blob/3.x/cbor/src/main/java/tools/jackson/dataformat/cbor/CBORReadFeature.java)

结论：Jackson 多出来的能力大多不是“transformer 应该补的”，而是通用 CBOR codec、树模型、流式 I/O 和标签语义。按当前“只做 CBOR 标量 transformer”的方案，真正需要单独决策的是读端兼容和少量标准 tag。

| 能力 | Jackson CBOR | 当前方案 | 判断 |
|---|---|---|---|
| 任意 CBOR 文档树（`JsonNode`、数组/map/二进制节点、异构嵌套） | 支持 token 级解析和 databind 树模型 | 不支持；只有编译期类型图和标量 transformer | 最大的能力差距，但属于“通用 CBOR codec”能力，不应塞进 transformer |
| 流式 `InputStream`/`OutputStream` | 支持逐 token 流式读写 | `ReadBuffer`/`WriteBuffer` 全量缓冲 | 架构差异，与 transformer 无关 |
| indefinite/chunked text 和 byte string | 读端支持；写端长文本会分块 | 当前 profile 只接受 definite text/byte，写端也只写 definite | **高优先级的互操作缺口**：Jackson 默认会对长文本写 chunked，当前读端会拒绝；建议至少读端支持 |
| 多个嵌套 tag、tag 包容器、tag 元数据 API | 3.x 可堆叠 tag，提供 `getCurrentTag(s)`；generator 有 `writeTag` | 可选 tag 只包一个标量，且只一层 | 主要影响读取第三方/Jackson 文档；typed 路径只需要少量标准 tag |
| self-describe tag 55799 | `WRITE_TYPE_HEADER` 可写 | 读端遇到顶层 tag 会拒绝 | 容易补：顶层读时剥离/忽略 55799 即可 |
| 标准 tag 4（decimal fraction） | BigDecimal 默认写 tag 4 + 两元素数组 | tag 只能包标量，不能包数组 | **标准 BigDecimal 语义无法覆盖**；日常可用文本，若必须读 Jackson 的 BigDecimal，需要专门的固定形状支持。tag 5 bigfloat 类似，但 Jackson 3.x 未把它作为原生 BigDecimal 解析 |
| 标准 tag 2/3（bignum） | BigInteger 原生映射 | 可选 tag + `CborBytesType` 可以覆盖 | 可覆盖，但需要用户 transformer，且负数要按标准 `-1 - n` 语义编码 |
| stringref（tag 256 namespace + tag 25 引用） | 可选 `CBORWriteFeature.STRINGREF`，parser 支持引用表 | 不支持；没有共享字符串表 | 默认关闭；属于有状态 codec 扩展，优先度低，但读第三方数据时可能遇到 |
| 非字符串 map key（整数、字节串） | parser 可以把整数/字节串 key 转成 String | map key 只接受 `String`/`CharSequence` | 并非无损保留；当前方案读这类外部文档会失败，是否放宽需要单独决定 |
| `undefined` / 未分配 simple value | 3.x 默认作为 embedded object 暴露 | 没有对应的标量类型 | 罕见；不建议为它扩大 transformer 契约 |
| `WRITE_MINIMAL_DOUBLES`、half float | 可把 double 写成 float；读端接受 half | 读端可接受 half；写端 Java double 固定 float64 | 属于线宽优化，不是语义缺口；可做可选写端 feature |
| `LENIENT_UTF_ENCODING` | 非法 surrogate 可替换为 U+FFFD | 直接拒绝 | 不建议复制；严格失败更符合当前设计 |
| `BigDecimal`/`BigInteger` 作为内置 Java 数值类型 | databind 原生支持，前者用 tag 4，后者用 tag 2/3 | 需要用户 transformer | 框架定位差异；BigInteger 可用 tag+bytes 覆盖，BigDecimal 的标准 tag 4 不能 |
| definite/indefinite array/map | 读写都支持；流式 API 默认写 indefinite | 读端支持 definite/indefinite | 已覆盖，不构成能力缺口 |
| 最短整数 head | `WRITE_MINIMAL_INTS` 可配置，默认开启 | 始终写最短 head | 已覆盖 |

需要特别区分：

- **读端兼容问题**（建议优先补齐）：chunked text/byte、顶层 self-describe tag、未知字段里的 tag 跳过。这些不是 transformer 问题，但不补会影响读取 Jackson/第三方 CBOR。
- **标签语义问题**（需要决定）：tag 4/5 的数组 payload、嵌套 tag、tag 包容器。若只做标量 transformer，可以把它们明确列为“不支持”，但要在文档和错误信息里说清楚。
- **不需要追的功能**：通用 `JsonNode` 树、流式 I/O、stringref、非字符串 key、simple value、lenient UTF。它们是另一个层次的 codec 能力，不应反向拖累核心类型映射。

如果当前项目的主要目标是“自己写自己读，并和 Jackson 的普通对象/interop 保持兼容”，最小补充建议是：

1. 读端支持 indefinite/chunked text 和 byte string；
2. 顶层读取时忽略 self-describe tag 55799；
3. 未知字段跳过时允许 tag（至少跳过标量 tag）；
4. 可选支持 tag + 标量，覆盖 tag 0/1/2/3/32/37；
5. BigDecimal 用文本或自定义 tag；只有确认要读 Jackson 的 tag 4 数据时，才增加“tag 4 + 固定两元素数组”的特殊类型，而不是开放任意容器。

## 附录：关键证据位置

以下行号基于当前工作树，仅供定位讨论，不代表建议的修改位置。

| 主题 | 位置 |
|---|---|
| JSON 原始值模型只有 3 个实现 | `jing-marshall-json/src/main/java/io/jingproject/marshalljson/JsonPrimitiveType.java:7-8` |
| JSON 同时构建自定义对象/数组 transformer | `jing-marshall-json/src/main/java/io/jingproject/marshalljson/JsonSerializerOption.java:14-15`、`:174-181` |
| JSON 数组 transformer 解析 | `jing-marshall-json/src/main/java/io/jingproject/marshalljson/JsonSerializerContext.java:542-582` |
| CBOR 完整值模型 | `jing-marshall-cbor/src/main/java/io/jingproject/marshallcbor/CborValue.java:6-7` |
| CBOR tag 的任意 `CborValue` payload | `jing-marshall-cbor/src/main/java/io/jingproject/marshallcbor/CborTaggedType.java:6` |
| CBOR transformer 强制 tag | `jing-marshall-cbor/src/main/java/io/jingproject/marshallcbor/CborSerializerOption.java:78-82`；`CborDeserializerOption.java:151-155` |
| CBOR 没有数组 transformer | `jing-marshall-cbor/src/main/java/io/jingproject/marshallcbor/CborSerializerOption.java:14-16`；`CborSerializerContext.java:724-760` |
| CBOR 对象/map 的 definite/indefinite 分支 | `jing-marshall-cbor/src/main/java/io/jingproject/marshallcbor/CborSerializerNode.java:319-334`、`:396-413`、`:435-465` |
| CBOR map 的临时 entry 数组 | `jing-marshall-cbor/src/main/java/io/jingproject/marshallcbor/CborSerializerNode.java:435-450` |
| CBOR 节点计数、跳过与 pending 状态 | `jing-marshall-cbor/src/main/java/io/jingproject/marshallcbor/CborDeserializerNode.java:240-257`、`:424-485`、`:642-653` |
| CBOR 通用值树序列化栈 | `jing-marshall-cbor/src/main/java/io/jingproject/marshallcbor/CborSerializerContext.java:641-678` |
| CBOR 通用值树反序列化 frame 栈 | `jing-marshall-cbor/src/main/java/io/jingproject/marshallcbor/CborDeserializerContext.java:742-963` |
| CBOR 未知字段拒绝 tag | `jing-marshall-cbor/src/main/java/io/jingproject/marshallcbor/CborDeserializerNode.java:365-397` |
| CBOR 的 `charBufferSize` 向量对齐 | `jing-marshall-cbor/src/main/java/io/jingproject/marshallcbor/CborDeserializerOption.java:214-219` |
| CBOR 顶层统一 commit | `jing-marshall-cbor/src/main/java/io/jingproject/marshallcbor/CborDeserializer.java:191-194` |
| JSON 原生数组未 commit | `jing-marshall-json/src/main/java/io/jingproject/marshalljson/JsonDeserializer.java:23-32`（同类方法同模式） |
| JSON 的 UTF-8 校验器及额外 DFA 入口 | `jing-marshall-json/src/main/java/io/jingproject/marshalljson/Utf8Validator.java:353-389` |
| CBOR 的独立 UTF-8 校验器 | `jing-marshall-cbor/src/main/java/io/jingproject/marshallcbor/CborUtf8Validator.java:12-365` |
| JSON 与 CBOR 的测试数量 | 本次统计：JSON 61 个 `@Test`，CBOR 108 个 `@Test` |
