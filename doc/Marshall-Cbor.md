# jing-marshall-cbor 实现与类型映射

> 模块：`jing-marshall-cbor`
> 标准：CBOR（RFC 8949）
> 关联文档：[Marshall.md](./Marshall.md)
> 状态：与当前实现一致

本文档描述 `jing-marshall-cbor` 的公开 API、CBOR 与 Java 类型映射、序列化/反序列化策略、限制与测试。

---

## 1. 模块定位

`jing-marshall-cbor` 是 `jing-marshall` 的 CBOR 格式实现：

- 复用 `@Marshallable`、`@MarshallAttr`、`MarshallFacade`、`MarshallInfo` 和 transformer 体系；
- 不引入第三方运行时依赖；
- 直接读写调用方提供的 `WriteBuffer` / `ReadBuffer`，支持 heap 和 segment 两种实现；
- 所有容器和对象处理都使用显式栈或迭代，不使用递归；
- 不提供通用 CBOR 值树（`CborValue` / `CborArray` / `CborMap`）；动态值只支持 CBOR 标量；
- Java `float` / `double` 按固定宽度写出，不做最短浮点宽度选择。

---

## 2. 公开 API

### 2.1 序列化

`CborSerializer`：

| 方法 | 说明 |
|---|---|
| `serializeMarshallableObject(Object, WriteBuffer)` | bean / record 对象 |
| `serializeArray(Object[], WriteBuffer)` | 对象数组，含包装类型数组和 `String[]` |
| `serializeCollection(Collection<T>, Class<T>, WriteBuffer)` | `List` / `Collection` |
| `serializeMap(Map<K,V>, Class<K>, Class<V>, WriteBuffer)` | key 仅支持 `String` / `CharSequence` |
| `serializeByteArray(byte[], WriteBuffer)` | `byte[]` 编码为 major 2 byte string |
| `serializeBooleanArray(boolean[], WriteBuffer)` | major 4 boolean 数组 |
| `serializeShortArray(short[], WriteBuffer)` | major 4 |
| `serializeCharArray(char[], WriteBuffer)` | major 4，每个 `char` 是单字符 text |
| `serializeIntArray(int[], WriteBuffer)` | major 4 |
| `serializeLongArray(long[], WriteBuffer)` | major 4 |
| `serializeFloatArray(float[], WriteBuffer)` | major 4，元素为 float32 |
| `serializeDoubleArray(double[], WriteBuffer)` | major 4，元素为 float64 |

### 2.2 反序列化

`CborDeserializer`：

| 方法 | 说明 |
|---|---|
| `deserializeMarshallableObject(Class<T>, ReadBuffer)` | bean / record |
| `deserializeArray(Class<T>, ReadBuffer)` | 对象数组 |
| `deserializeCol(Class<T>, ReadBuffer, Supplier<Collection<T>>)` | 集合 |
| `deserializeMap(Class<K>, Class<V>, ReadBuffer, Supplier<Map<K,V>>)` | key 仅支持 `String` / `CharSequence` |
| `deserializeByteArray(ReadBuffer)` | major 2 |
| `deserializeBooleanArray(ReadBuffer)` | major 4 |
| `deserializeShortArray(ReadBuffer)` | major 4 |
| `deserializeCharArray(ReadBuffer)` | major 4 |
| `deserializeIntArray(ReadBuffer)` | major 4 |
| `deserializeLongArray(ReadBuffer)` | major 4 |
| `deserializeFloatArray(ReadBuffer)` | major 4 |
| `deserializeDoubleArray(ReadBuffer)` | major 4 |

顶层反序列化方法在返回前提交 `ReadBuffer` 的新位置，因此同一个 buffer 可以继续读取后续数据。

---

## 3. 标量值模型

### 3.1 `CborPrimitiveType`

`CborPrimitiveType` 是 sealed interface，实现类全部是顶层类：

| 类 | 内容 |
|---|---|
| `CborBool(boolean)` | simple value true / false |
| `CborInteger(long)` | major 0 / 1 |
| `CborFloat(long bits, CborFloatWidth width)` | 原始 wire bits 和宽度 |
| `CborText(String)` | UTF-8 text，非 null |
| `CborBytesType(byte[])` | major 2 byte string 的值对象 |

`CborFloatWidth`：

- `HALF`：16 位 half 位模式；
- `SINGLE`：32 位 float 位模式；
- `DOUBLE`：64 位 double 位模式。

`CborFloat` 保留原始位模式，因此 NaN payload、Infinity 符号和 ±0 不会在解码再编码时丢失。`CborFloat.ofDouble` 只接受能精确表示为目标宽度的值；需要保留任意位模式时直接使用 `new CborFloat(bits, width)`。

### 3.2 `CborTaggedType`

`CborTaggedType(long tag, CborPrimitiveType value)` 表示 major 6 tag 加一个标量 payload。

- tag 只包裹 `CborPrimitiveType`，不包裹数组、map 或另一个 tag；
- 普通字段只有声明为 `CborTaggedType` 或其 transformer 才会接受 tag；
- tag 是可选能力，核心字段映射不依赖 tag。

### 3.3 Transformer 契约

Transformer 的 `builtinType()` 可以是：

- `CborPrimitiveType` 或其实现类；
- `CborTaggedType`。

Transformer 只负责单个自定义值到 CBOR 标量（或 tag + 标量）的转换。数组、集合、map、bean/record 的结构由框架的 `MarshallInfo` 和节点负责，不会交给 transformer。

数组和集合中的自定义类型按元素处理。例如 `List<UUID>`、`UUID[]`、`Map<String, UUID>` 会递归到元素类型 `UUID` 的 transformer；不额外创建数组级 transformer。

---

## 4. CBOR 与 Java 类型映射

### 4.1 总表

| Java 类型 | CBOR 类型 | 编码要点 |
|---|---|---|
| `byte` / `Byte` | major 0 / 1 | 最短整数 head |
| `short` / `Short` | major 0 / 1 | 最短整数 head |
| `int` / `Integer` | major 0 / 1 | 最短整数 head |
| `long` / `Long` | major 0 / 1 | 最短整数 head，覆盖 64 位 |
| `boolean` / `Boolean` | major 7 | `false=0xf4`，`true=0xf5` |
| `char` / `Character` | major 3 | 单字符 text；反序列化要求 UTF-16 长度恰好 1 |
| `float` / `Float` | major 7, ai 26 | 始终 `0xfa` + float32 |
| `double` / `Double` | major 7, ai 27 | 始终 `0xfb` + float64 |
| `byte[]` | major 2 | byte string，不是数字数组 |
| `String` / `CharSequence` | major 3 | 原始 UTF-8，不转义 |
| `boolean[]` 等 Java 原生数组 | major 4 | definite-length 数组 |
| `Byte[]` 等包装类型数组 | major 4 | definite-length 数组 |
| `String[]` / `CharSequence[]` | major 4 | definite-length text 数组 |
| `List<T>` / `Collection<T>` | major 4 | 写出 definite；读取同时接受 definite / indefinite |
| `Map<String,V>` / `Map<CharSequence,V>` | major 5 | key 仅支持字符串 |
| bean / record | major 5 | 字段使用 `mappedName` 作为 key |
| enum | major 3 | 使用映射后的枚举名，不是整数 |
| `CborPrimitiveType` / 实现类 | 对应标量 | 用于动态字段 |
| `CborTaggedType` | major 6 | tag + 一个标量 payload |
| transformer 自定义类型 | 标量或 tag + 标量 | builtin 必须是 `CborPrimitiveType` 或 `CborTaggedType` |

### 4.2 整数

- 所有 Java 整数类型统一使用 major 0（非负）或 major 1（负数）。
- 负数参数编码为 `-1 - value`，因此 `-1` 对应参数 `0`。
- head 使用最短表示：
  - `0..23` 直接放在 initial byte；
  - `24..255` 使用 ai 24 + 1 字节；
  - 之后按 2/4/8 字节逐级增长。
- CBOR 层不区分 `byte` / `short` / `int` / `long`；反序列化时按目标 Java 类型做范围检查，溢出抛出 `CborDeserializerException`。

### 4.3 浮点

- Java `float` 固定写 `0xfa` + float32。
- Java `double` 固定写 `0xfb` + float64。
- 读取 half / float32 / float64 时按目标类型加宽；float64 缩窄到 float 时要求精确，否则抛出 `float value loses precision`。
- `CborFloat` 可以显式指定 `HALF` / `SINGLE` / `DOUBLE`，并保留原始位模式。
- half 读取支持但 Java 写出固定宽度；half 主要作为外部输入兼容和 `CborFloat` 的显式宽度。

### 4.4 文本

- CBOR text string 是 major 3，内容是原始 UTF-8，没有引号和转义。
- 长度是 UTF-8 字节长度，不是 Java `String.length()`。
- 读取时做 UTF-8 校验，拒绝 overlong、非法 surrogate、超出 Unicode 范围的编码。
- `char` 编码为单字符 text；反序列化要求解码后的 UTF-16 长度恰好为 1，因此 emoji 不能反序列化为 `char`。
- 写出只使用 definite text；读取同时支持 definite 和 indefinite/chunked text。
- 空字符串编码为 `0x60`。

字符串写入策略见第 5 节。

### 4.5 字节串

- `byte[]` 和 `CborBytesType` 都是 major 2 byte string，不展开为数字数组。
- 写出使用 definite byte string；读取同时支持 definite 和 indefinite/chunked byte string。
- 读取长度受 `maxBytesBytes` 限制；反序列化 `byte[]` 时直接复制 payload。

### 4.6 数组、集合、map、对象

- 原生数组、包装类型数组、`String[]`、`List`、其他 `Collection`：全部写出 definite-length major 4，数量来自数组长度或 `Collection.size()`。
- 数组和集合中的 null 元素写 `0xf6`，读取时还原为 `null`。
- 对象：
  - `serializeNull=true`：definite-length major 5，写 null 字段；
  - 默认 `false`：indefinite-length major 5，省略 null 字段。
- map：始终写 definite-length major 5；key 只支持 `String` / `CharSequence`，null key 和 null value 直接拒绝。
- 对象字段按 `MarshallInfo` 顺序写出，key 使用 `MarshallInfo.mappedNameUtf8Bytes()` 预编码字节，避免重复 UTF-8 编码。
- 读取端接受 definite / indefinite 数组和 map；indefinite 容器以 `0xff` break 结束。

### 4.7 tag 与 transformer

- 只有 `CborTaggedType` 是内置 tag 类型；其 payload 是 `CborPrimitiveType`。
- transformer 的 builtin 类型必须是 `CborPrimitiveType` 的实现类或 `CborTaggedType`。
- 自定义类型不能是 marshallable bean。
- 内置映射优先级高于 transformer，transformer 不能覆盖内置类型。
- 普通字段遇到 tag 会抛出异常；只有 `CborTaggedType` 字段或对应 transformer 接受 tag。
- 未知字段的跳过逻辑会消费 tag 序列，然后按 tag 之后的实际值类型继续跳过。
- 顶层读取时允许并跳过 CBOR self-describe tag 55799。
- tag 不支持容器 payload，也不支持嵌套 tag。

### 4.8 enum

- enum 不使用 CBOR 整数编码。
- 序列化时写映射后的枚举名字符串；没有映射时写 `enum.name()`。
- 反序列化通过枚举名查找，不做序号映射。

---

## 5. 序列化策略

### 5.1 字符串：假定 ASCII + 向量 S2B + memmove

字符串 head 的 argument 是最终 UTF-8 字节数，因此 `serializeStr` 的步骤是：

1. 按 `str.length()` 计算临时 head 宽度，写最短 head；
2. 记录 `dataStart`；
3. `encodeUtf8FromPosition`：
   - 空串直接 `0x60`；
   - 短字符串直接标量检查 ASCII；
   - 长字符串 `getChars` 到复用 `char[]`；
   - 对每个 `ShortVector` 做 S2B，整块写入目标；
   - 用 `(c & 0xFF80) != 0` 找第一个非 ASCII lane；
   - 找到后从该位置开始，用标量编码后缀到复用 `utf8Scratch`，再 `putBytes` 覆盖目标尾部；
4. 计算最终 UTF-8 字节数；
5. 如果最终字节数与临时 head 同宽，回到起点改写 head；
6. 如果 head 变宽，`ensureCapacity(delta)` 后把已有数据 `memmove` 右移，再写正式 head。

`memmove`：

- heap：`System.arraycopy`，支持重叠右移；
- segment：从后往前逐字节复制，避免覆盖。

### 5.2 数组、集合、对象、map

- 数组、`List`、其他 `Collection`：先写 definite array head，再逐元素写。
- 对象：默认 indefinite map；`serializeNull=true` 时 definite map。
- map：始终 definite map，使用 `Map.size()` 写 head；null key 和 null value 直接拒绝。
- 对象/map 的字段顺序保持迭代顺序，不排序。
- 顶层对象/数组/集合/map 之外，不存在通用 `CborValue` 树的序列化路径。

### 5.3 `CborPrimitiveType` 与 `CborTaggedType`

- `CborPrimitiveType` 的序列化直接调用对应的标量编码方法；
- `CborTaggedType` 先写 major 6 tag head，再写其标量 payload；
- 由于 transformer 只能返回标量或 tag + 标量，不需要额外的值树遍历栈。

### 5.4 长度限制

序列化端主要限制：

- `maxNestedSize`：嵌套深度；
- buffer 自身的容量上限；
- 字符串的非法 surrogate 会在编码时抛出 `CborSerializerException`。

---

## 6. 反序列化策略

### 6.1 初始字节

每个值先读 initial byte：

- major 0/1：整数；
- major 2：byte string；
- major 3：text string；
- major 4：数组（definite / indefinite）；
- major 5：map（definite / indefinite）；
- major 6：tag；
- major 7：simple / float。

`readArgument` 处理 ai 0–23、24、25、26、27；ai 28–30 非法。`readLength` 额外把 ai 31 表示为 indefinite（`-1`）。

顶层入口允许 self-describe tag 55799，跳过它后继续解析实际值；其他顶层 tag 被拒绝。

### 6.2 整数和浮点

- 整数读取后按目标类型做范围检查。
- float：
  - ai 25 -> half；
  - ai 26 -> float32；
  - ai 27 -> float64；
  - 读 `float` 时对 float64 做 raw-bit 精确性检查；
  - 读 `double` 时 half/float32/float64 都是无损加宽。

### 6.3 文本和字节串

- 读取 definite text/byte string 时直接读取长度；
- 读取 indefinite/chunked text/byte string 时按 chunk 逐个读取，直到 `0xff`；
- 每个 chunk 必须是同 major 类型的 definite string；不允许嵌套 indefinite chunk；
- 总长度受 `maxStringBytes` / `maxBytesBytes` 限制；
- text 使用 UTF-8 校验；
- byte string 直接复制 payload；
- 未知字段中的 text/bytes 也使用相同读取/跳过逻辑。

### 6.4 数组和集合

- definite 数组：读取 declared count，直接构造目标数组；
- indefinite 数组：读到 `0xff` 为止；
- 原生数组、包装类型数组、`String[]` 都走专用反序列化；
- `List`/`Collection` 通过 `initCol`，null 元素保留；
- 数组元素数量受 `maxArrayElements` 限制；
- 数组元素类型为 `CborPrimitiveType` / `CborTaggedType` 时，通过对应标量/tag 路径解码。

### 6.5 map 和对象

- 对象字段通过 `marshallInfoByMappedName` 查找；
- 重复 key 抛 `duplicate key`；
- map 的 value 不允许为 null；map 的 key 只能是字符串；
- map 的重复 key 在写入目标 map 时检测；
- 未知字段通过 dummy 节点跳过，受 `maxDummyElements` 限制；
- 未知字段的 tag 及其 payload 会被跳过，tag 可堆叠；
- 缺失字段：
  - `ensureAllFieldsPresent=true` 时缺字段抛异常；
  - 原始类型字段默认也要求存在；
  - 其他字段允许缺失；
- null 字段值按“缺失”处理，但字段是否存在仍由 bitmap 记录；
- `skipDeserializing` 字段在读取时跳过其值，不写入 builder；
- `Map<String,V>` 的 key 必须能解码为字符串。

### 6.6 `CborPrimitiveType` 与 `CborTaggedType`

- `CborPrimitiveType` 根据 major 类型解码为对应标量：
  - major 0/1 -> `CborInteger`；
  - major 2 -> `CborBytesType`；
  - major 3 -> `CborText`；
  - major 7 true/false -> `CborBool`；
  - major 7 half/float32/float64 -> `CborFloat`；
  - null（`0xf6`）由字段/容器层处理，不进入 `CborPrimitiveType`。
- `CborTaggedType` 读取一个 tag head 和一个标量；
- 普通字段遇到 tag 抛出异常；
- tag 不支持容器 payload 和嵌套 tag。

### 6.7 UTF-8 校验

`Utf8Validator`（来自 `jing-common`）提供：

- heap / segment 的向量化校验；
- `NON_MASK` 架构的短文本 fallback 使用 DFA；
- 拒绝 overlong、surrogate、超出 Unicode 范围的编码；
- `skipString` 和按名称查找失败后的路径也会校验 UTF-8。

### 6.8 限制

`CborDeserializerOption`：

| 限制 | 默认值 | 最小值 | 系统属性 |
|---|---:|---:|---|
| `maxStringBytes` | 65535 | 64 | `jing.marshallcbor.maxstringsize` |
| `maxBytesBytes` | 65535 | 64 | `jing.marshallcbor.maxbytesbytes` |
| `maxArrayElements` | 1000 | 100 | `jing.marshallcbor.maxarraysize` |
| `maxMapElements` | 200 | 20 | `jing.marshallcbor.maxmapsize` |
| `maxDummyElements` | 4 | 0 | 无 |
| `maxNestedSize` | 64 | 4（最大 4096） | 无 |

系统属性值还会被硬上限截断；超过硬上限时取硬上限。

`CborSerializerOption`：

| 选项 | 默认值 | 说明 |
|---|---|---|
| `serializeNull` | `false` | true 时写对象的 null 字段并使用 definite map；不影响 map value |
| `maxNestedSize` | 64 | 4..4096 |
| `setTransformerClasses` | 空 | builtin 必须是 `CborPrimitiveType` 或 `CborTaggedType` |

---

## 7. 异常

| 异常 | 场景 |
|---|---|
| `CborSerializerException` | 非法参数、类型不可序列化、嵌套超限、字符串非法 surrogate、浮点不精确 |
| `CborDeserializerException` | 非法 initial byte、长度超限、整数溢出、UTF-8 非法、缺字段、重复 key、嵌套超限 |

异常消息统一以小写字母开头。

---

## 8. 实现结构

| 类 | 职责 |
|---|---|
| `CborSerializer` / `CborDeserializer` | 公开 API 与入口校验 |
| `CborSerializerOption` / `CborDeserializerOption` | 选项、transformer、限制 |
| `CborSerializerContext` | 值编码、字符串策略、容器 head、heap/segment 写入 |
| `CborDeserializerContext` | 值解码、UTF-8、整数/浮点、容器 head、heap/segment 读取 |
| `CborSerializerNode` / `CborDeserializerNode` | 显式栈状态机，处理对象/数组/集合/map |
| `CborPrimitiveType` 及实现类 | CBOR 标量值模型 |
| `CborTaggedType` | tag + 标量 |
| `CborFloatWidth` / `CborNumberUtil` | 浮点宽度、major/ai 分解、half 转换 |
| `Utf8Validator` | UTF-8 向量化/标量校验（与 JSON 共享） |

序列化和反序列化都支持 heap `byte[]` 与 `MemorySegment` 两种 buffer。

---

## 9. 与 Jackson CBOR 的主要差异

### 9.1 支持范围的差异

Jackson CBOR 是通用 token 级 CBOR codec，当前实现是 Marshall 的 typed 格式实现，因此以下 Jackson 能力不在当前范围内：

- 任意 CBOR 文档树（`JsonNode`、`ArrayNode`、`ObjectNode`、`BinaryNode`）；
- 流式 `InputStream` / `OutputStream` 读写；
- stringref（tag 256 namespace + tag 25 引用）；
- 非字符串 map key 的完整保真支持；
- `undefined` 和未分配 simple value 的独立值模型；
- 任意 tag 包容器、tag 4/5 的数组 payload、任意嵌套 tag；
- Jackson databind 对 `BigDecimal` / `BigInteger` 的内置数值映射。

### 9.2 当前已经对齐的读端能力

- 读取 indefinite/chunked text 和 byte string；
- 读取 indefinite array / map；
- 读取 stacked tag（未知字段跳过）；
- 读取 self-describe tag 55799；
- 读取 half / float32 / float64；
- 读取 tag 2/3 + bytes 形成的 bignum 可以由用户 transformer 映射。

### 9.3 其他差异

- Jackson 对超长 text 可能写 indefinite chunks；当前写出只写 definite text，但读取支持 chunked text。
- Jackson 有 `WRITE_MINIMAL_DOUBLES` 等线宽优化；当前 Java float/double 固定宽度。
- Jackson 有 stringref 等可选扩展；当前不支持。
- Jackson 的 `JsonNode` 树不承载 tag 元数据；当前 typed 路径通过 `CborTaggedType` / transformer 显式处理 tag。

---

## 10. 基准

基准位于 `jing-bench` 的 `io.jingproject.bench.marshallcbor` 包：

- `IntegerSerializationBench` / `IntegerDeserializationBench`
- `MapSerializationBench` / `MapDeserializationBench`
- `StringArraySerializationBench` / `StringArrayDeserializationBench`
- `StringBeanSerializationBench` / `StringBeanDeserializationBench`
- `TwiSerializationBench` / `TwiDeserializationBench`

本次精简重构后尚未重新运行基准，历史数据不再在本文件中作为当前实现的性能结论引用。

---

## 11. 测试

测试类：

- `CborTypeTest`
- `CborEncodingTest`
- `CborOptionTest`

覆盖：

- 整数 head、浮点 half/float32/float64、NaN、Infinity、±0；
- UTF-8 文本编码和非法 UTF-8 拒绝；
- 字符串 ASCII、中文、emoji、head 宽度增长、Segment 路径；
- indefinite/chunked text 和 byte string；
- self-describe tag；
- byte string；
- 数组、集合、map、null；
- bean / record / 递归对象；
- `CborPrimitiveType` 标量环回；
- `CborTaggedType` / `BigDecimalTransformer`；
- `CborPrimitiveType` 直接 transformer；
- map 约束、重复 key、缺字段、限制、skipDeserializing。

运行：

```text
mvn -o -pl jing-marshall-cbor -am clean test
```

当前：**19 个测试，0 failures / 0 errors**。

---

## 12. 参考资料

- RFC 8949: Concise Binary Object Representation (CBOR)
- RFC 8949 Appendix A: Examples
- `jing-marshall` 框架文档：[Marshall.md](./Marshall.md)
- Jackson CBOR 3.x `CBORParser` / `CBORGenerator`
