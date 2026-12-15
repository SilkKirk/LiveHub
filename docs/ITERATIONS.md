# 迭代记录

> **记录格式**：从第十六轮起，每一轮都以「### 本轮验证」表格收尾（Lint / JVM 单元测试 /
> 仪器测试 / Release assembly）。第一到第五轮（含最上方的里程碑小节）写在约定形成之前，
> 没有这张表，**也不打算用现在编的数字补上**——那些 CI 产物早已不存在，补写就只能是编造。
> 需要这段历史的，看 git log 与当时提交信息。
>
> **新增一轮写在文件末尾**，不要插在中间，也不要写进 `docs/rounds/`（那是历史归档）。
> 主文件从第五十九轮起：这份记录在第六十三轮时已经 5919 行 / 340 KB，而每一轮开工都要读它，
> 「上一轮改了什么」要翻很久。旧轮次见下方「归档索引」。

## 里程碑：全链路 CI 绿灯（commit `b99da6a`）

GitHub Actions 运行 `41240663433` 全部通过：

| 步骤 | 结果 |
| --- | --- |
| Static checks (`:app:lintDebug`) | ✅ 0 error |
| JVM unit tests (全模块) | ✅ 通过 |
| Assemble debug | ✅ |
| Assemble release (minify + shrink) | ✅ |
| Upload debug APK | ✅ 28 MB artifact |
| Instrumented tests (API 34 emulator) | ✅ 4/4 通过 |

产物 `livehub-debug-apk` 已下载校验：包含 `AndroidManifest.xml`、`resources.arsc`、
22 个 `classes*.dex`，可安装。

---

## 已实现并验证的功能

### 平台接入（4 个）
- **斗鱼**：分区树、推荐流、房间搜索、`ub98484234` 原生签名、`getH5Play` 解析、
  清晰度选择、小端弹幕帧协议
- **虎牙**：`getLiveList` 分类流、搜索、HTML 内嵌流信息抓取、`wsSecret` 防盗链签名、
  Tars/JCE 二进制弹幕
- **抖音**：分区流、搜索、`room/web/enter` 解析、`X-Bogus`/`a_bogus` 签名、
  Protobuf 推送帧 + gzip/zlib 解压
- **哔哩哔哩**：分区流（含签名 `w_rid`）、热门流、搜索、`getRoomPlayInfo` 播放地址、
  WBI 签名弹幕信息、16 字节大端帧 + zlib 递归解析、QR 登录

### 跨设备同步
- HLC（混合逻辑时钟）排序
- 墓碑式删除。~~保留 30 天~~ —— 这条是错的：第三十二轮删掉了按时间清理，第三十八轮改成
  "不高于所有已配对设备的水位才回收"，见 `SyncMerge.prune`。按时间清会在离线最久的设备上
  把删除复活。
- 设备 ID 决胜，保证收敛
- `(deviceId, sequence)` 幂等去重
- 配对码 + 共享密钥鉴权（**只有 `/pair` 无凭据**；`/pull`、`/push` 必须验密钥。
  第五十九轮之前它们共用了一条"secret 为空即放行"的判据，是个可被同网段任意程序利用的洞）
- LAN HTTP 服务端 + 套接字客户端 + mDNS 发现
- 同步范围可单独开关

### UI
- 首页（平台切换 / 分区 / 瀑布流 / ~~无限加载~~）—— **滚动到底加载下一页在第五十九轮之前
  从未真正触发过**：`derivedStateOf` 在 `remember` 里捕获了首次组合的空 `UiState`，
  `hasMore` 恒为 false。同页与搜索页同一缺陷。见第五十九轮记录。
- 搜索（历史 / 结果网格）
- 关注（按开播状态排序）
- 播放器（Media3、清晰度切换、错误重试）
- 弹幕层（滚动、屏蔽词、透明度/字号/区域）
- 同步页（配对、设备列表、同步记录）
- 设置页（主题、弹幕、屏蔽词）

---

## 已修复的真实缺陷

这些不是测试写错，而是实现里的 bug，均由 CI 暴露并修复：

1. **`ViewerCountFormatter` 舍入错误**
   `kotlin.math.round` 是银行家舍入，`12500` 显示成 `1.2万` 而非 `1.3万`。
   改为整数运算 `(count * 10 + unit / 2) / unit`，同时避免 `String.format` 在
   某些语言环境下输出 `1,3`。

2. **`Crypto.wbiEncode` 百分号编码小写**
   `中` 被编码成 `%e4%b8%ad`，而 B 站服务端按大写比较，签名必然失败。
   改用独立的 `UPPER_HEX` 常量（`md5Hex` 仍需小写）。

3. **`DouyinProto.Field.asLong()` 对大 varint 解码错误**
   原先按大端字节拼接，`123456` 被解成 `12633095`。改为按 varint 7 位分组解析。

4. **`DouyinSigner.aBogus` 十六进制溢出**
   `salt.take(8).toInt(16)` 对任何大于 `0x7FFFFFFF` 的前缀抛
   `NumberFormatException`，即约 50% 的请求会直接崩溃。改为 `toLong(16).toInt()`。

5. **虎牙 `Tars.Reader.readStruct` 不消费 `STRUCT_END`**
   读完嵌套结构后指针停在终止符上，导致结构之后的字段全部读成 0。已补上终止符消费。

6. **虎牙 `tx` CDN 参数改写无效**
   原代码匹配 `&ctype=tars_mp`，但 `ctype` 是 `signQuery` 生成的**第一个**参数，
   前面没有 `&`，替换永远不生效。改为不带前导 `&` 的匹配。

7. **虎牙心跳帧长度错误且不可验证**
   硬编码的字节数组实际 107 字节（注释写 111），且无法校验。改为用 Tars 编码器
   现场构造，长度自洽且可被单元测试验证。

8. **斗鱼"多线路"其实是同一个流**
   `getH5Play` 的一次响应只对应一个 rate，`cdnsWithName` 只是可用 CDN 列表。
   原实现为每个 CDN 生成一个 variant，导致选择器里出现多条指向同一 URL 的重复项。
   改为每次解析返回一个可播放 variant，并额外提供 `rateOptions()` 供清晰度菜单使用。

---

## 测试覆盖

> 这张表是第一轮结束时写的**历史快照**，数字停在当时，没有随每轮更新——补数字容易，补得准
> 很难，而一个假的"最新"比一个标明的"当时"更糟。当前规模以 CI 为准：第六十四轮为
> **731 个 JVM 用例 + 43 张仪器截图**。各模块的测试文件名本身就是覆盖清单，比这张表更可靠。

| 模块 | 测试数（第一轮） | 覆盖内容 |
| --- | --- | --- |
| `core:common` | 16 | 退避策略、TTL 缓存（含并发单飞）、数值格式化 |
| `core:sync` | 51+ | HLC、合并算法、墓碑剪枝、同步引擎、协调器、LAN 服务端 |
| `platform:douyu` | 43 | 签名公式、弹幕编解码、JSON 映射、清晰度选择 |
| `platform:huya` | 34 | Tars 编解码往返、防盗链签名、心跳、GBK 回退 |
| `platform:bilibili` | 29 | 列表/WBI 签名、mixinKey 置换、帧编解码、Cookie |
| `platform:douyin` | 20 | Protobuf、推送帧、签名、URL 安全 |
| `:app` (instrumented) | 4 | 容器装配、DataStore 往返、关注列表、同步包生成 |

---

## 归档索引

本文件从第五十九轮起。更早的轮次原样搬进了 `docs/rounds/`，**没有改写、没有摘要**——引用的
每一轮正文都还在，只是换了个文件。这样做的理由很实际：这份记录在第六十三轮时已经 5919 行 /
340 KB，而每一轮开工都要读它，找一个「上一轮改了什么」要翻半天。

第五十九轮是一个自然的切点：它是"审计 + 修一批"这条线开始的地方，之前的轮次是一次次独立的
功能与缺陷处理。

| 文件 | 覆盖范围 |
| --- | --- |
| [`rounds/02-20.md`](rounds/02-20.md) | 第二轮 – 第二十轮（平台接入、真实网络验证、弹幕层） |
| [`rounds/21-40.md`](rounds/21-40.md) | 第二十一轮 – 第四十轮（密度、四平台逐项审计、同步） |
| [`rounds/41-58.md`](rounds/41-58.md) | 第四十一轮 – 第五十八轮（抖音登录与搜索、聚合入口、特别关注） |
| 本文件 | 第五十九轮起 |

---

## 第五十九轮迭代：无限加载从未触发，以及一个能被同网段任意程序读走的洞

这一轮不是从待办里挑的，是对整个项目做了一次审计后按"用户每天都会碰到"排序得到的两件事。
审计读了 176 个 Kotlin 文件、CI 配置、39 张截图与全部迭代记录。

### 缺陷一：首页和搜索页的"加载更多"从来没被派发过

两处的写法一模一样：

```kotlin
val shouldLoadMore by remember {
  derivedStateOf {
    state.hasMore && last >= state.rooms.size - 4 && state.rooms.isNotEmpty()
  }
}
```

`UiState` 是**不可变 data class**，不是 snapshot state。`derivedStateOf` 只跟踪它内部
读到的 snapshot state（这里是 `gridState.layoutInfo`），重算时读 `state` 读到的是**闭包
捕获的那个实例**。而 `remember` 没有 key，捕获的是**首次组合**的实例。

冷启动那一刻：`rooms = emptyList()`、`hasNextPage = false`。于是 `state.hasMore` 恒为
`false`，`LaunchedEffect` 永远不派发 `LoadMore`。

**它为什么能活过五十八轮**：切到关注页再切回首页会销毁并重建这个 composable，`remember`
重新执行、捕获到一个已经有数据的 `state`，于是它"有时能用"。搜索页没有这个运气——它
**总是**在搜索之前被进入，捕获的空结果集是必然的，所以按关键词翻页**一次都没有工作过**。

修法是 `rememberUpdatedState(state)`，派生值改读 `current`。

**为什么现有测试抓不到**：`CategoryPaginationTest` 与 `SearchPagingTest` 都直接调
`viewModel.onAction(UiAction.LoadMore)`。它们测的是 ViewModel 的请求形状，没有一条测试
真的把列表滚到底。新增的 `InfiniteScrollTest` 三条：

| 用例 | 断言 |
| --- | --- |
| 首页滚动到底 | **先组合空态**、再推 12 条进去、滚到 index 11 → 必须派发 `LoadMore` |
| 搜索页滚动到底 | 同上，必须派发 `LoadMoreSearch` |
| 单页平台（`hasNextPage = false`） | 滚到底**不得**派发，否则修复会变成对抖音 feed 无限打请求 |

第一条和第二条的"先空后满"是**这个测试的全部价值**：直接组合一个已填充的 state，
在坏代码上也会通过。

本地用 Python 把两个判据等价跑了一遍（runbook 要求的做法，本机不跑 Gradle）：

```
broken -> home=False, search=False
fixed  -> home=True,  search=True
ALL CHECKS PASSED
```

### 缺陷二：未配对设备只要 `secret: ""` 就能拉走关注列表和登录 cookie

`SyncHttpServer` 的 `handlePull` / `handlePush` 判据是：

```kotlin
if (peer == null && !acceptsUnpaired(envelope)) return Response(403, ...)

private fun acceptsUnpaired(envelope: SyncEnvelope): Boolean =
  envelope.secret.isBlank() && handler.peerById(envelope.deviceId) == null
```

`acceptsUnpaired` 本来是给**配对**用的（配对时对方还没有密钥可出示，六位码就是凭据）。
把它用在数据路径上，等于：**同一 Wi-Fi 下任何程序，`deviceId` 随便填一个没配对过的值、
`secret` 留空，`GET /livehub/v1/pull?scope=credentials` 就能拿到 B 站和抖音的会话
cookie**，还能 push 覆盖关注列表。

这与 `SyncModels.kt` 的注释（"服务端在读到 payload 之前就用配对密钥校验过请求"）和
README 的"只发给已配对设备"直接冲突。

**为什么现有测试抓不到**：`pull rejects an unpaired peer` 用的是 `secret = "wrong"`——
非空，恰好绕开了唯一有洞的那条路径。

改法：`handlePull` / `handlePush` 一律 `authenticate(envelope) ?: 403`，删掉
`acceptsUnpaired`。新增两条测试用 `secret = ""`（正是漏掉的那个输入），并且不只断言
403，还断言 `pullCalls` / `pushCalls` 仍为 0——一个"先构造 payload 再回 403"的服务端
照样把数据泄进了响应体。

顺带删掉 `SyncHttpServer` 的 `localSecret` 构造参数：它**从头到尾没有被读过**，正是这个
洞的历史来源。

### 顺带清理

审计还查出七个声明了但零引用的依赖。全仓库 import 计数：

| 依赖 | 引用数 | 说明 |
| --- | --- | --- |
| `androidx.navigation:navigation-compose` | 0 | 导航是 `UiState.screen` 枚举，没有 NavHost |
| `media3-exoplayer-dash` | 0 | `LivePlayer` 只在 HLS 与 progressive 之间选 |
| `media3-datasource-okhttp` | 0 | 用的是 `DefaultHttpDataSource`（要自定义 Referer） |
| `org.bouncycastle:bcprov` | 0 | 签名全是手写 MD5/RC4/WBI/a_bogus，四个平台模块都声明了 |
| `org.jmdns:jmdns` | 0 | 发现走 Android `NsdManager`，`proguard-rules.pro` 里还留着它的 `-keep` |
| `io.mockk` | 0 | 测试一个都没用 |
| `app.cash.turbine` | 0 | 同上 |

另外 `core/data`、`core/sync` 与四个 `platform:*` 的 `build.gradle.kts` 里
`testImplementation(libs.kotlinx.coroutines.test)` 都写了两遍。

`AppContainer.mediaClient` 与它唯一的用途 `HttpClients.mediaBuilder()` 也是死的
（`LivePlayer` 自己建 `DefaultHttpDataSource`），一并删掉；顺手把 `webSocketClient` 那段
内联配置收成 `HttpClients.webSocketBuilder()`，让"为什么 readTimeout 是 0"有个能写注释的
地方。

文档纠偏三处：README 的 `compileSdk 37.2`（实际是 `37`）、"无限加载"（本轮之前是死的）、
ITERATIONS 的"墓碑保留 30 天"（第三十二轮就删了按时间清理）。

### 本轮踩的坑（都是我自己的错）

第一次推送 CI 红了，两条编译错误：

1. **断言参数顺序**。我按 runbook 里那条 Jupiter 规则把 `:app` 的测试"统一"成
   `assertTrue(cond, "msg")`。但 `:app` 用的是 `org.junit.Assert`（JUnit 4），
   message 在**第一位**——方向改反了。runbook 那条规则本身没错，漏掉的前提是
   **同一个仓库里两套 API 顺序相反**，判断依据只能是文件顶部的 import。已把这条补进
   runbook 第四节，并写明"不是看仓库里大多数人怎么写"。
2. **`"$prefix主播$index"`**。中文字符是合法的 Kotlin 标识符字符，模板把 `prefix主播`
   解析成一个标识符，报 `Unresolved reference`。改成 `"${prefix}主播$index"`。
   全仓库扫了一遍 `"$ident<CJK>` 这个形态，没有第二处。

两条都该在推送前用 `Select-String` 扫出来，而不是等 CI。runbook 的"改完一批断言后整体
扫一遍"那条我照做了，但扫描的正则只找"首参是字符串字面量"，而我把字面量写到了第二位，
于是扫不到。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ |
| JVM 单元测试 | ✅ failures=0 errors=0 |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `679d745` 三个 job 全绿 |

### 下一轮

审计里还有这些没做（按我判断的优先级）：

- **`MainViewModel` 从不 `onCleared`**：`MainActivity` 直接 `MainViewModel(container)` 而
  不是走 `ViewModelStore`，所以 `onCleared()` 里的 `syncController.stop()` 一次都不会执行。
  后果是 `SyncHttpServer` 从打开同步页起一直监听端口，且那个六位匹配码在界面上早已不可见
  之后仍然有效（`PairingWindow` 的注释明确说"an open code must not outlive the page"）。
- **主线程 `runBlocking` 读盘**：`UserPreferences.deviceId` 没有缓存，每点一次关注星标都是
  一次主线程 `dataStore.data.first()` 加一次主线程 `edit`。
- **弹幕连不上时永远显示"正在连接弹幕…"**：`MainViewModel.startDanmaku` 用
  `runCatching { collect { ... else -> Unit } }` 把 `Failed`/`Disconnected` 全吞了，
  四个适配器都发了这些事件，没有一处被消费。
- **`LivePlayer.retriedRef` / `hasFirstFrame` 不随 URL 重置**：换清晰度后新 URL 一次都不
  自动重试。
- **界面项**：搜索页没有平台切换器、平板只有两列、关注页筛选行在单平台时整行消失、
  卡片星标 32dp 小于 48dp 触控目标、设置页没有版本号、深色主题零截图覆盖。


---

## 第六十轮迭代：生命周期没接上、主线程读盘、以及被吞掉的弹幕失败

第五十九轮审计里剩下的三条 app 层问题，一次做完。三条都属于同一个家族：**逻辑写对了，
但没有人调用它**。

### 缺陷一：`MainViewModel.onCleared()` 一次都没执行过

`MainActivity` 直接构造：

```kotlin
val viewModel = MainViewModel(container)
```

`onCleared()` 只由 `ViewModelStore.clear()` 调用，而这个实例根本没进 store。于是它里面的
`syncController.stop()` 从来没跑过：

- `SyncHttpServer` 从第一次打开同步页起**一直监听端口**，直到进程被杀。`SyncController`
  自己的 KDoc 写着 "server runs only while the sync screen is open, which keeps the battery
  and the attack surface small"——实际不是。
- `stop()` 同时是 `PairingWindow.cancel()` 的唯一调用点，所以那个六位匹配码在界面上早已
  滚出视野之后**仍然有效**。`PairingWindow` 的注释明确写着 "an open code must not outlive
  the page it was shown on"。

改法两层：

1. `MainActivity` 改用 `ViewModelProvider(this, factory).get(...)`，真正进入 `ViewModelStore`。
   `onCleared` 从此会被调用，顺带补上漏掉的 `playbackJob` 与 `discoveryJob` 取消。
2. **离开同步页就停**，而不是等进程结束。`navigate()` 到别的 tab、或按返回键，都调
   `stopSyncServer()`，同时清空 `pairingCode` / `localAddress` / `discoveredPeers`。留着的话
   下次进页面会在 `beginPairing()` 之前先渲染上一轮的码，而"我的设备"卡片会显示一个没人
   监听的端口。

`SyncServerLifecycleTest` 四条：服务在页面打开时确实在监听、离开后停、匹配码失效、返回键
同样处理、再次进入能重新起来。

**这条测试我写错了两版，都被 CI 抓到，而且都撞在同一件事上。**

1. 断言"`stop()` 后能重新 bind 同一端口" → `BindException: Address already in use`。
   `ServerSocket.close()` 让端口在 Linux 上进入 `TIME_WAIT`，`SO_REUSEADDR` 对"曾经 accept
   过连接"的 socket 不覆盖这一点。
2. 改成"连一下、期望被拒"并放进仪器测试 → `nothing may accept a connection after stop()`
   失败。**listening socket 关了，但 backlog 里已排队的连接、以及探测与关闭之间的竞态，仍然
   会让 connect 完成。**

两次都不是 `stop()` 的 bug，是"端口层面"根本不是能用来证明"服务已停"的判据。`stop()` 真正
保证的是 accept 循环退出、transport 与 server 引用清空、配对码取消，所以测试改成断言这些
（`isRunning` 读的正是 accept 循环检查的那个 `AtomicBoolean`）。两版失败都写进了测试注释，
免得下一轮有人再试一遍。

### 缺陷二：`UserPreferences` 在 UI 线程上 `runBlocking` 读写盘

两处：

- `deviceId` 每次访问都 `runBlocking { dataStore.data.first() }`，**没有缓存**。而每一次
  关注、取关、拖拽排序、特别关注、清晰度记忆、同步交换都要读它——点一下星标就是一次主线程
  阻塞读盘。现在用双重检查锁定缓存，只在首次解析时读盘。
- `update()` 是 `runBlocking { dataStore.edit { ... } }`，调用方全是 Compose 点击回调：
  每点一次主题 chip、每拖一次弹幕滑块都阻塞主线程一次文件写。现在落盘挪到单线程
  `writeScope`，返回 `Job`；`cached` 在交出去**之前**就更新，所以进程内读取立即一致
  （`UiState` 是从 `preferences.settings` 同步构建的，这条不变量必须保住）。

**写入必须串行**：`update` 是对整条 settings 记录的读-改-写，两个写并发会乱序、让旧值覆盖
新值。单线程 dispatcher 保证按调用顺序落盘。

新增 `awaitWrites()` 作为测试缝：跨实例读回的用例（`PeerAddressPersistenceTest` 建了第二个
`UserPreferences` 读文件）必须先等写入落盘。生产不调用它——DataStore 自己会 flush。

顺带把 `setThemeMode` / `setLastPlatform` / `setDanmakuEnabled` / `setBlockedKeywords` /
`clearSearchHistory` / `setPreferredQuality` 从表达式体改成块体，否则它们会跟着把内部的
`Job` 泄漏到公开 API。

### 缺陷三：弹幕连不上时永远显示"正在连接弹幕…"

```kotlin
runCatching {
  ...collect { event ->
    when (event) {
      is DanmakuEvent.Message -> ...
      else -> Unit          // ← 其余三个事件全部丢掉
    }
  }
}
```

四个适配器都发了 `Failed` 与 `Disconnected`，还带了平台自己给的原因，**一个都没被消费**。
于是"握手被拒绝"和"房间里没人说话"在界面上完全一样：一个带 spinner 的"正在连接弹幕…"，
永不结束。

`runCatching` 还连 `CancellationException` 一起吞了，所以每次关闭房间取消 `danmakuJob` 都被
当成一次失败。

改法：新增 `UiState.danmakuStatus`（`Connecting` / `Connected` / `Reconnecting` / `Failed`，
sealed interface）。`startDanmaku` 处理全部四个事件；`collect` 正常返回（适配器放弃重试）
也记为失败，否则又是一个永久 spinner。面板按状态分支：

| 状态 | 文案 |
| --- | --- |
| `Failed(reason)` | 弹幕连接失败：`<平台给的原因>` |
| `Reconnecting(reason)` | 弹幕正在重连…（带 spinner，但不报错） |
| `Connected` 且无消息 | 还没有人说话 |
| `Connecting` | 正在连接弹幕…（带 spinner） |

已有弹幕时状态不参与渲染——连接中途断开不该把用户正在看的列表清空。`openRoom` /
`closePlayer` / `back` 都重置为 `Connecting`，否则下一个房间会先渲染上一个房间的失败横幅。

### 本地验证

本机不跑 Gradle（runbook 硬约束一），所以两处并发模型与弹幕状态机都用 Python 等价跑了一遍：

```
deviceId 竞态下只读盘一次          ok     六个事件变体在四种起始状态下全部被处理   ok
写入前新值已可见                   ok     终态失败后不再渲染 spinner               ok
写入按发出顺序落盘                 ok     握手失败的原因上屏                       ok
排队写入不丢更新（4 线程 x25 次）   ok     collect 正常结束也算失败                 ok
                                          已有弹幕优先于状态                       ok
                                          重连中不报"失败"                         ok
```

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ |
| JVM 单元测试 | ✅ failures=0 errors=0 |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `8674ba9` 三个 job 全绿 |

五次推送。三处产品代码改动（生命周期、读盘、弹幕）都是一次过；红的两次**都是我自己写的
测试断言错**，不是产品缺陷——这轮的教训全在测试侧，已写进上面那一段和测试注释里。

### 下一轮

- **`LivePlayer.retriedRef` / `hasFirstFrame` 不随 URL 重置**：换清晰度后新 URL 一次都不会
  自动重试。改动很小，但需要一条能观察到"重试次数"的测试。
- **界面项**（审计里列的，都还没做）：搜索页没有平台切换器、平板只有两列（`GridCells.Fixed(2)`
  三处）、关注页筛选行在单平台时整行消失、卡片星标 32dp 小于 48dp 触控目标、设置页没有
  版本号、深色主题零截图覆盖、竖屏播放页状态栏压画面。
- **`docs/ITERATIONS.md` 已经 4300 行**，每轮还在末尾追加。建议按 20 轮一段拆成
  `docs/rounds/`，主文件只留目录与最新三轮——否则下一轮读文档就要花掉半个上下文。


---

## 第六十一轮迭代：换清晰度后新 URL 一次都不会重试，以及一次网格列数算错的自救

### 缺陷：三个状态没跟着 URL 重置

`LivePlayer` 里两个状态用了无 key 的 `remember`：

```kotlin
var hasFirstFrame by remember { mutableStateOf(false) }
var retriedRef  = remember { mutableStateOf(false) }
```

和第五十九轮那个分页 bug 同一个形状——值在首次组合时被捕获，之后永不重置。这里的后果更重：

- **`retriedRef` 不重置**：屏幕上第一次流重试一次之后，整个会话的重试额度就用光了。切清晰度
  或线路产生的新 URL **一次都不会自动重试**，一次例行的 CDN 抖动就变成永久的「无法播放」。
- **`hasFirstFrame` 不重置**：遮罩再也回不来，重新解析到新 URL 时看到的是纯黑方块，而不是
  「正在连接直播流…」。

第三个缺陷在同一个函数里：`Player.Listener` 注册在 `LaunchedEffect(player)` 中，那个 effect
只在 `player` 变化时重跑，所以 listener 闭包捕获的是**首次组合的 `url`**。IDN 降级和重试判断
都在拿旧 URL 做决定——换清晰度之后，降级会把用户送回上一个流。

### 改法：把规则抽成纯数据 + 纯函数

新增 `PlaybackAttempt.kt`：

- `PlaybackAttempt(url, retriesUsed, sawFirstFrame)`，`forUrl()` 在 URL 变化时整体重置。
- `decideRecovery()` 返回 `Retry` / `DowngradeToHttp` / `Fatal`。IDN 降级优先且**不消耗**
  重试额度，因为对一个名字过不了 SNI 校验的主机重试是必然失败的。
- listener 用 `rememberUpdatedState` 读当前 attempt，判断永远针对正在播的 URL。

抽成纯逻辑的理由和第三轮、第五十九轮一样：这两个缺陷都需要"先后两个 URL"才能观察到，
截图看不出来，模拟器上复现需要真解码器。`PlaybackAttemptTest` 十条直接在 JVM 上钉住。

### 一次差点推上去的错误

同一轮里把三处 `GridCells.Fixed(2)` 改成 `GridCells.Adaptive(minSize = CardMinWidth)`，
好让平板拿到四列而不是两个被拉满的巨块。我第一次写的是 `156.dp`——看起来合理，实际会让
**320dp 的手机掉到一列**。

`Adaptive` 取满足 `n * minSize + (n - 1) * spacing <= width - 2 * padding` 的最大 n。320dp
减去两侧各 12dp 内边距，可用 296dp；两列需要 `2 * minSize + 10 <= 296`，也就是
`minSize <= 143dp`。156dp 显然过不去。本地用 Python 把候选值全算了一遍：

| minSize | 320dp | 360dp | 412dp | 640dp | 800dp |
| --- | --- | --- | --- | --- | --- |
| 156 | **1** | 2 | 2 | 3 | 4 |
| 148 | **1** | 2 | 2 | 3 | 4 |
| **140** | 2 | 2 | 2 | 4 | 5 |
| 120 | 2 | 2 | 3 | 4 | 6 |

140dp 是既保住手机两列、又给平板四列的最大值。**这类"看起来合理"的尺寸如果直接推上去，
会让所有布局测试和 39 张截图一起变**，而且失败原因（列数）与改动意图（平板布局）看起来毫不
相关。

### 顺带两处界面

- **卡片星标**：`IconButton` 的 `size(32.dp)` 把触控区也缩到 32dp，低于 48dp 最低标准。在
  320dp 屏上很容易点到卡片本体（打开房间）而不是关注。改成 48dp 容器 + 8dp 内边距，视觉上的
  圆盘仍是 32dp，卡片看起来不变。
- **设置页版本号**：报 bug 时第一个被问的就是版本，而「关于」卡片原来只有产品名。加
  `BuildConfig.VERSION_NAME`。

审计里那条「竖屏状态栏压画面」**是我判断错了，没改**：普通竖屏布局有
`windowInsetsPadding(WindowInsets.statusBars)`，满幅竖屏视频有 `StreamerLine` 的渐变，
两条路径都覆盖了。

### 推送通道：代理与直连都失效，SSH 可用

这一轮 `git push` 连续失败，排查过程值得记进 runbook（已补）：

| 检测 | 结果 |
| --- | --- |
| `ProxyEnable` | `0`，代理已退出（`ProxyServer` 仍残留） |
| `Invoke-WebRequest https://api.github.com/zen`（直连） | **200** |
| `TcpClient.Connect(20.205.243.166, 443/80/22)` | **全部成功** |
| `git push`（`schannel` 与 `openssl` 都试过） | `Failed to connect ... after 21s` |

`GIT_TRACE=1` 给出决定性一句：git 的 libcurl 从 `0.0.0.0:65419` 发起连接并超时，而
PowerShell 的 `TcpClient` 从真实网卡地址发起。**同一目标端口，一个通一个不通——"端口能连"
不能证明 git 能推。** 最后改用 `git push git@github.com:SilkKirk/LiveHub.git main` 一次成功。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ |
| JVM 单元测试 | ✅ failures=0 errors=0 |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `b8770a2` 三个 job 全绿 |

一次推送一次过。

### 下一轮

- **界面项**（审计里剩下的）：搜索页没有平台切换器、关注页筛选行在单平台时整行消失、
  深色主题零截图覆盖、平板列数改动需要在 640dp 下补一张截图（当前 39 张全是 320dp）。
- **`docs/ITERATIONS.md` 已 4500 行**，建议按 20 轮拆到 `docs/rounds/`。
- 第五十九、六十轮修的三处（分页、同步认证、生命周期）都还没有真机验证，只在 CI 上跑过。


---

## 第六十二轮迭代：搜索页没有平台切换器

输入框的 label 写着「搜索 斗鱼 主播 / 直播间」——点名了一个用户在这个页面**无法更换**的平台。
聚合客户端里搜索的主要用途就是「同一个主播在别的平台有没有」，而这件事原来要四次点击、还得
把关键词重新打一遍。

### 为什么不能直接复用 `SelectPlatform`

那是首页的切换器，它做三件在搜索页上都是错的事：清空分类树与直播间网格（这两样在首页，不在
屏幕上）、把 `screen` 设成 `Screen.Home`、清空 `lastSearchQuery`。直接复用等于"点一下平台 chip
就被踢回首页，关键词也没了"——这正是这个功能一直缺着的根本原因：能做，但做了更糟。

所以新增 `UiAction.SelectSearchPlatform`：换平台、留在搜索页、把关键词在新平台上重搜。

### 本地推演抓到的缺陷

按惯例先用 Python 把分支逻辑等价跑一遍，结果第一版就红了：

```
清空输入框后再切平台 → keyword 从 lastSearchQuery 取到了，
但 submitSearch 读的是 searchQuery（空的）→ 不重搜，还弹「请输入要搜索的主播或直播间名称」
```

**点一个 chip 却收到一句数落。** 修法是把 keyword 写回 `searchQuery` 再调 `submitSearch`；
这同时保住了一条这个页面本来就该守住的不变量——输入框与结果描述的是同一次搜索。

### 但那条推演的前提本身是错的

我给推演建的第一个场景是"清空输入框后再切平台，应该重搜 lastSearchQuery"。落地成测试后 CI 报
`condition not met within 5000ms`。回头读代码才发现：`UpdateQuery("")` 会把 `lastSearchQuery`
和结果**一起**清掉（那是第五十八轮前后修"清空后仍宣称搜索过"时加的，`SearchPagingTest` 钉着
它）。所以清空后切平台**本来就没有关键词可重搜**，不请求才是对的。

推演本身没算错，是建模时把前提想当然了。这条测试改成断言真实行为（不请求、不弹提示、留在
搜索页、平台确实换了），另外补了一条真正存在的场景：输入了但没提交的关键词，切平台后要搜它。

### 顺带补的截图

  - `23-home-dark` / `23b-settings-dark` / `23c-sync-dark`：深色主题。此前 39 张截图**全是浅色**，
    而深色是设置页里的真实选项；一个只在深色下读不清的颜色在任何产物里都看不出来。
  - `09b-search-platforms`：新的 chip 行。四个平台名在 320dp 上折成两行（斗鱼/虎牙/抖音 一行、
    哔哩哔哩 一行），FlowRow 行为正确，没有出现第十三轮那种"被压成竖排单字"。

**播放页没有做深色截图**：`LiveHubTheme` 只在 `LiveHubRoot` 里应用，而截图走 `Screen.Player`
时是直接组合 `PlayerContent` 的，主题根本没套上。截出来的"深色播放页"其实是浅色主题加一个黑
视频框——看起来像覆盖，实际什么都没验证。这条写进了测试注释。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ |
| JVM 单元测试 | ✅ 722 个用例 |
| 仪器测试 | ✅ 43 张截图 |
| Release assembly（R8） | ✅ |
| CI | ✅ `07812e8` 三个 job 全绿 |

---

## 第六十三轮迭代：清掉九处死代码；关注页筛选行无故消失

审计列出的死代码，逐条核对调用方后删除。每一条都不是"看起来没用"，而是全仓库零引用：

| 符号 | 为什么是死的 |
| --- | --- |
| `Screen.Category` | 从未有任何地方设 `screen = Screen.Category`（分类树内联在首页），唯一引用是一个永远为假的分支 |
| `MainViewModel.categoryTitle()` | 零调用 |
| `SyncController.rememberPeer` / `onlinePeers` / `onPeerDiscovered` / `dispose()` | 零调用；`onPeerDiscovered` 只有自己的赋值与自调用，没有任何 observer 注册过 |
| `InMemoryCookieJar.headerFor()` | 零调用 |
| `UserSettings.dynamicColor` / `autoRefreshFollows` | 字段与默认值都在，没有任何读取方 |
| `UiState.darkTheme` | 只有两个测试读它，而且它会和 `themeMode` 互相矛盾（System 模式在深色系统上 `darkTheme` 仍是 false） |
| `ResilientPlatformRepository.maxAttempts` | 声明为 var 的"测试缝"，但 retry 循环用的是常量 `MAX_ATTEMPTS`，改这个 var 不生效 |
| `DanmakuMessage.userLevel` / `fansClubLevel` | 四个适配器一个都不写，也没有界面读 |

两处需要说明：

- `dynamicColor` 连同 `Theme.kt` 里那条从未被传过 `true` 的通道一起删掉了（`LiveHubTheme` 只传
  `mode`）。留着的是一个没人能拨的开关。
- `DanmakuMessage.color` **保留**：它确实被 `DanmakuOverlay` 读取，只是暂时没有适配器填它。
  写进注释说明"今天所有弹幕都是白的"，以及接上它需要先拿真实抓包验证各平台的颜色编码。
  `userLevel`/`fansClubLevel` 不同——参考项目也解了但不渲染（与第二十三轮 `col` 的结论一致），
  而每条弹幕都带两个恒为 0 的字段，弹幕又是全应用最热的路径。

### 关注页筛选行

条件是 `filter != ALL || platforms.size > 1`，于是在**最常见**的那种列表上——单平台、还没筛选
过——整行不渲染，直播中/未开播 两个 chip 也一起消失。功能是通的
（`SetFollowLiveFilter` → `UiState.followLiveFilter` → 网格），但用户看不到；唯一让它出现的
方法是无意中关注了第二个平台。

改成"有 chip 起作用时才显示"：

```
filter != ALL || platformFilter != null || platforms.size > 1 || (0 < liveCount < total)
```

本地 Python 把十种组合跑了一遍，**其中两种推翻了我自己的预期**：全部未开播时我以为该显示，
实际不该——直播中会筛成空、未开播等于全部，两个 chip 都是噪音。规则对，是期望写错了。

### 文档：`ITERATIONS.md` 拆开

5919 行 / 340 KB → 528 行 / 27 KB 主文件 + `docs/rounds/` 三个归档
（`02-20.md` 1567 行、`21-40.md` 2366 行、`41-58.md` 1494 行）。逐字节搬移 + 每个归档一行横幅，
没有改写、没有摘要、没有删任何一轮；切割前先断言四个切割点分别落在「第二轮 / 第二十一轮 /
第四十一轮 / 第五十九轮」的标题行上，否则不写文件。复核：二到六十一连续 60 轮全在。

做这件事的理由很实际：每一轮开工都要读它，「上一轮改了什么」在 5900 行里要翻很久。
runbook 第八步补了说明——新轮次写主文件末尾，第 X 轮（X ≤ 58）的旧引用去对应归档找。

### 两次被 CI 抓到的测试错误

1. `未开播` 同时匹配筛选 chip 和离线房间卡片上的角标 → `found 2 nodes`。改成按
   `SemanticsProperties.Selected` 区分（chip 可选中，角标不可）。
2. 清空输入框后再切平台的断言（见上一轮记录）。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ |
| JVM 单元测试 | ✅ 731 个用例 |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `25038e7` 三个 job 全绿 |

---

## 第六十四轮迭代：三个够不着的按钮，一个没有意义的数字

审计里剩下的界面项。

### 播放页右侧三个圆形按钮只有 38dp 可点

它们浮在画面上，点空的后果不是"没反应"——下面那层「单击切换控件」的手势层会接住这一下，
于是整排按钮消失。**用户看到的是控件坏了，不是自己点偏了。** 改成 48dp 可点容器 + 38dp 圆盘，
外观不变。

### 首页分类行的折叠箭头 36dp

`IconButton` 只在没有被显式指定尺寸时才应用 Material 的最小触控尺寸，所以 `size(36.dp)` 把可点
区域也压到了 36dp——在一个以密集 chip 为设计目标的页面上，唯一能展开分类树的控件反而最难按。
改成 48dp。这一改让分类行高了 12dp，`HomeCategoryDensityTest` 的两条预算（三级行起始 < 190dp、
展开后分区行 < 220dp）仍有余量，CI 确认通过。

### 「弹幕 37」里的数字没有意义

它是 `state.danmaku.size`，也就是**渲染缓冲**的大小（上限 200）。随着观看时间增长、卡在 200、
关闭播放器就清零——一个没人问的问题的答案（不是"累计条数"，不是"在线人数"，也不是"未读数"）。
改成状态标签：弹幕开着显示「弹幕」，关掉显示「弹幕已关闭」。连接状态由下面那块面板负责，
那里已经有 `Connecting`/`Connected`/`Reconnecting`/`Failed` 四态。

### 平板列数终于有了断言

第六十一轮把 `GridCells.Fixed(2)` 换成 `Adaptive(140.dp)`，而 140 是算出来的：320dp 屏可用
296dp，两列要求 `2 * minSize + 10 <= 296`，即 `minSize <= 143`。我第一次写的 156dp 会让手机
掉到**一列**。

那一轮的证据只有"本地 Python 推演算过"，推演不是回归测试。`GridColumnCountTest` 在
320 / 360 / 640 三个宽度上分别断言 2 / 2 / 4 列，正是那个错误会被抓到的地方。宽屏没有做截图：
`ScreenshotTest` 跑在 320×640 的模拟器上，改显示尺寸是设备级全局操作，第三十五轮已经确认会把
其余 39 张渲染一起弄坏。列数是几何，用断言而不是照片固定。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ |
| JVM 单元测试 | ✅ 731 个用例 |
| 仪器测试 | ✅ 43 张截图，逐张看过（新增四张：深色三张 + 搜索页平台行） |
| Release assembly（R8） | ✅ |
| CI | ✅ `20f3eb9` 三个 job 全绿 |


## 发版：v0.18.0

第六十四轮之后发了一版（`aa60d10`）。Release workflow 一次通过，产物
`LiveHub-v0.18.0-release.apk` 4.69 MB，release 签名（不是回退的 debug 包），带 `*.sha256.txt`，
已标记为 latest。体积从 v0.17.4 的 4.78 MB 降到 4.69 MB，和删掉七个零引用依赖对得上。

发版前重新看了一遍 `v0.17.4..HEAD` 的全部改动（16 个提交），没有夹带无关修改。

`versionCode` 由标签推导（`MAJOR*10000 + MINOR*100 + PATCH`），0.18.0 → 1800，高于 0.17.4 的
1704，覆盖安装不会被当成降级包。

### 审计清单的完成情况

第五十九轮开头那份审计列的 15 项，现在全部处理完：

| 审计项 | 结果 |
| --- | --- |
| 首页/搜索页无限加载 | ✅ 第五十九轮 |
| 未配对空 secret 可拉取 | ✅ 第五十九轮 |
| 七个零引用依赖 | ✅ 第五十九轮 |
| `MainViewModel` 生命周期 | ✅ 第六十轮 |
| 主线程 `runBlocking` 读写盘 | ✅ 第六十轮 |
| 弹幕失败被吞 | ✅ 第六十轮 |
| `LivePlayer` 重试状态不随 URL 重置 | ✅ 第六十一轮 |
| 卡片星标 32dp | ✅ 第六十一轮 |
| 平板只有两列 | ✅ 第六十一轮（含第六十四轮补的列数断言） |
| 设置页无版本号 | ✅ 第六十一轮 |
| 搜索页无平台切换器 | ✅ 第六十二轮 |
| 深色主题零截图 | ✅ 第六十二轮 |
| 九处死代码 | ✅ 第六十三轮 |
| 关注页筛选行无故消失 | ✅ 第六十三轮 |
| 播放页侧边按钮/分类箭头触控目标、弹幕计数文案 | ✅ 第六十四轮 |
| 竖屏状态栏压画面 | ⛔ **判断错了**：普通竖屏有 `windowInsetsPadding(statusBars)`，满幅竖屏有渐变，两条路径都覆盖，不需要改 |

### 下一轮

- **真机验证**。这是最大的一处空白：第五十九到六十四轮修的东西**全部只在 CI 上验证过**。
  具体要验证的：局域网同步在真实 Wi-Fi 下的配对与增量、mDNS 被路由器拦掉时的网段扫描兜底、
  四个平台的弹幕在真机上能不能连上、播放器换清晰度后的自动重试、平板四列的实际观感、
  深色主题在真实屏幕上是否够对比度。
- **抖音已登录的关键词搜索**仍无真实响应验证（没有账号），第五十八轮就记着这条。
- **`feed` / `partition` 端点的签名要求**没有各自单独验证过，只有 `enter` 确认了。
- **虎牙弹幕**仍有一类线上帧解不出来（第九轮记录的 `@Disabled` 用例），命中率 5/51。
- 宽屏（平板）没有截图覆盖。要做得在 CI 矩阵里加一台 640×320 的模拟器，而不是让测试改全局
  显示参数（第三十五轮的结论）。

---

## 第六十五轮迭代：刷新丢掉返回来源、展开分类溢出、列表回顶部、主线程写盘

先做了一遍完整审查（读全部 UI 代码、`MainViewModel`、`core:data` 与两个 cookie store、43 张
r64 截图、`docs/` 与 README），把结论分成「读码可确认的缺陷 / 界面 / 功能 / 工程」四组。
本轮只做第一组，八项一次做完。其中两项是**同一类问题在别处的另一半**，一项是**前一轮的修法
本身没生效**——后者比新发现的缺陷更值得记下来。

### 缺陷一：播放页「刷新/重试」会把返回来源重置成首页

`openRoom` 同时干两件事：打开房间、记录「关掉后回哪一页」。而播放页右侧的「刷新」和错误态的
「重试」都是**对已经打开的房间**再调一次 `openRoom`，此时 `screen` 已经是 `Player`：

```kotlin
playerReturnScreen = _state.value.screen.takeIf { it != Screen.Player } ?: Screen.Home
```

`takeIf` 返回 null，兜底写进 `Home`。复现：关注页 → 进直播间 → 点刷新 → 返回 → **落在首页**，
关注页的筛选和位置一起丢。原来的用例只钉了「从关注页打开、直接关闭」，没钉「刷新后再关闭」。

改成只在真正换房间时记录。`MainViewModelTest` 补了一条。

### 缺陷二：展开分类 + 选「全部」是一面被裁掉的芯片墙

展开态用 `FlowRow` 直出 `levels.visible`，而这个 `Column` 不是滚动容器。选中分组行首的「全部」
时 `visible` 是**所有分组的分区**：B 站 456 个、虎牙约 200 个。`FlowRow` 拿到超过窗口的内容不会
滚动，只会被约束裁掉：超出部分**不可达**，同时下面的房间网格被量成 **0 高**——用户点一下「全部」，
看起来像整个页面被清空了。

改成 `heightIn(max = 220.dp) + verticalScroll`。上限是「屏幕的一份额度」而不是「剩下的全给它」，
因为网格才是这个页面存在的理由。第六十三轮修的是折叠态不要换行，这条是展开态的另一半。

`HomeCategoryDensityTest` 补了一条用 100 个分区的用例：展开后第一张卡片仍可见，且分区块自己
是纵向滚动容器。

### 缺陷三：48dp 触控目标还差三处，而且第六十一轮的修法无效

三处不达标的：搜索结果行的星标 36dp、播放页 `PillButton`（关注/重试/返回）约 34dp、全屏栏的
返回与星标 34dp。

查这三处时发现更麻烦的一件事：**第六十一轮给卡片星标的修法没有生效**。当时把
`size(32.dp)` 改成 `size(48.dp).padding(8.dp)`，语义节点确实变成 48dp，但
`IconButton` 的最小触控尺寸是**在调用方 modifier 内层**实现的：

```kotlin
Box(modifier = modifier.minimumInteractiveComponentSize().size(40.dp)…clickable(…))
```

调用方的 `padding(8.dp)` 先把可用空间压到 32dp，内层 `size(40.dp)` 被强制成 32dp，
`clickable` 的可点区域就是 32dp。只有 `size(48.dp)` **不加 padding** 时，内层那个 40dp 才会被
约束撑到 48dp。也就是说卡片的星标从第六十一轮起一直是 32dp——语义树上看不出来，点偏了也只是
打开了直播间。

三处统一成 `size(48.dp)`（全屏栏那两个用 `size(48.dp)…clickable(…).padding(12.dp)`，可点在外、
内边距在内），图标尺寸与位置不变。用例：搜索行星标高度、关注胶囊高度、两个「退出全屏」按钮
高度，都断言 ≥ 48dp。

### 缺陷四：列表滚动位置在离开页面后归零

`rememberLazyGridState` / `rememberLazyListState` 都是 `rememberSaveable`，但
`rememberSaveable` 只在有 `SaveableStateHolder` 时才把值留到组合之外。三个列表页都直接长在
`when (state.screen)` 里，**离开就销毁**——而播放页是把整个 Scaffold 换掉的，所以进一次直播间，
首页的滚动位置就没了；从首页切到关注再回来同样回到顶部。

`LiveHubRoot` 加一个 `rememberSaveableStateHolder()`，用 `state.screen.name` 做 key 包住五个
dock 页面。holder 必须放在 player 分支**之上**：放在 `else` 里的话它自己会随分支一起被销毁，
正好在需要它的那一刻变空。

用例（`ScreenScrollRetentionTest`）用真实 `LiveHubRoot`：`ScrollToIndex(20)` → 断言第一张卡
不在树里、第 21 号在屏幕上 → 切到关注页 → 切回来 → 第 21 号仍在屏幕上。

### 缺陷五：关注页下拉刷新多打一次首页请求，指示器还会提前消失

`refresh()` 不分辨页面：在关注页下拉时先 `loadRooms(...)`（首页那套请求，用户看不到），
再 `refreshFollowStatus(pullToRefresh = true)`。两个协程**共写** `refreshing`，房间那路先结束
就把指示器关掉，而此时几十个主播的开播状态还在查。

改成按页面分派；刷新本身也一起收了：单个 job（再进关注页会取消上一次）、token 守卫
（被取消的那个协程仍会跑 `finally`，不能让它关掉新一次的指示器）、结果**按 key 合并进当前列表**
而不是整份替换（刷新途中关注/取关不会被旧快照撤销）。

顺带修掉一处吞异常：原来是 `runCatching { liveStatus(...) }`，它连 `CancellationException`
一起吃掉，被取消的刷新会继续走完整份列表再写入结果。现在显式重抛。

用例（`FollowRefreshTest`）用记录 URL 的假 HTTP 客户端 + 真 `DouyuAdapter`：下拉后不得出现
新的 `mixListV1` 请求，但必须出现 `/betard/`，且 `refreshing` 最终为 false。

### 缺陷六：主线程磁盘 I/O 还留在 cookie 与启动路径上

第六十轮把 `UserPreferences` 的写改成了单线程队列，两个 cookie store 没有跟着改：
`save`/`clear` 是 `runBlocking { dataStore.edit { … } }`，而调用方是「登录/退出」按钮、
以及收到配对设备推来的登录态——都是主线程。`MainViewModel` 构造里还有两次
`isLoggedIn()` 同步读盘（各自一个 DataStore 文件）。

- 新增 `SerialWriteQueue`：一条线程一支队列，**按文件共享**（同文件的写入顺序在全进程内保持，
  否则测试里每个用例新建容器的写法会让上一个用例的写落在下一个用例的写之后）。
  `save`/`clear` 先把新值发布到内存缓存再交出去，所以同一帧发出的请求已经带上新 cookie。
- `MainViewModel` 的登录态改在 `Dispatchers.IO` 上读，读到之后再更新两个标志。这两个字段只有
  设置页和搜索提示会用到，晚一帧看不见；卡住第一帧是看得见的。

`CookieStoreWriteTest`：写入后立即能读到（同实例）、`awaitWrites()` 之后新实例也能读到（落盘）。

### 缺陷七：搜索框有文字后，屏幕上没有可点的「搜索」

`trailingIcon` 是个二选一：有文字就只剩「清空」，提交按钮消失——只能靠软键盘的搜索键，而几种
输入法把它藏在一层菜单里。改成「清空 + 提交」并列常驻，提交按钮没有文字时禁用。

代价是文字区少 48dp。`11-search-results.png` 里能看到代价：「一条小团团」被截成「一条小…」。
48dp 的星标也要吃掉 12dp，两者叠加。可以接受（星标和提交都变成了真的能按到的东西），但若想
要回那 12dp，从封面宽度（104dp）或行的内边距里还。

### 缺陷八：键盘没有让位

`Scaffold` 的默认 `contentWindowInsets` 只含 system bars，全工程没有一处 `imePadding()`。
targetSdk 37（Android 15 起）边到边应用**不再因键盘收缩窗口**，得自己让。给 `Scaffold` 加
`Modifier.imePadding()`：键盘弹起时整页（含底部导航）上移，搜索结果最后一条可以滚到可视区。

### 本轮踩的坑（都是我自己的错）

滚动位置那条用例第一次是红的——**失败在我的选择器，不在被测行为**：我用
`(VerticalScrollAxisRange is defined) and hasAnyDescendant(hasText("主播1"))` 定位网格，而
`performSemanticsAction` / `performScrollToNode` 每执行一步都会**用原选择器重新取节点**。
滚过一屏后「主播1」那张卡片离开组合，选择器不再匹配，报 `The node is no longer in the tree`，
附带 `maxValue=100.0` 这种一眼看上去像布局坏了的语义快照（其实是取节点那一刻的旧值）。

改成只按网格自己的 `VerticalScrollAxisRange` 定位（本页唯一的纵向滚动容器），一步
`ScrollToIndex(20)`，不再依赖任何会滚走的子节点。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error（告警仍是既有的依赖版本 / 图标形状那几条） |
| JVM 单元测试 | ✅ 743 个用例（新增 12 个） |
| 仪器测试 | ✅ 43 张截图，逐张看过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `7e7424b` 三个 job 全绿 |

第一次推送 `63fc7e2` 是「743 个用例 1 失败」，红的就是上面那个新用例；修好选择器后
`7e7424b` 全绿。截图比对：`01b-home-category-expanded` 与上一轮逐字节相同（fixture 只有 4 个
分区，封顶与滚动都不触发），`17b-player-fullscreen` 只高了 14dp（48dp 可点区 + 24dp 图标不变），
`11-search-results` 是唯一有明显视觉代价的一张。

### 下一轮

- **备份规则**：`allowBackup="true"` 且没有 `dataExtractionRules` / `fullBackupContent`，
  B 站/抖音 cookie、同步 `selfSecret`、已配对设备密钥都在默认备份范围里（云备份与换机迁移）。
  第五十九轮堵的是凭据外泄的另一半，这一半还开着。
- 搜索行文字列被两个 48dp 控件吃掉 60dp：要么接受，要么从封面（104dp）里还。
- 设置页「主题」的说明文字还写着「打开深浅色开关」——界面上早就没有开关了，是三个 chip。
- 抖音账号卡按钮写「扫码登录」，实际打开的是 WebView 登录页。
- 「展开分类」在「全部」下的折叠箭头会被 `FlowRow` 推到单独一行，看起来像分隔条。
- 仍是那句：**真机验证**是最大空白，第五十九到六十五轮的改动全部只在 CI 上验证过。

---

## 第六十六轮迭代：凭据不进云备份；关注刷新并发 + 节流；三处文案

审查里排到这一轮的三块。互不相干，但都属于「路早就铺好、只差最后一步」：备份规则是
manifest 上一个属性的事，并发是刷新实现里一个 `map` 的事，文案是界面改过而说明没跟上。

### 缺陷一：`allowBackup=true` 且没有任何规则，cookie 与同步密钥在云备份里

第五十九轮堵的是「同网段任意程序发一个空 secret 就能读走关注列表和登录 cookie」。这一条
是同一个洞的另一半：数据没有被别人拿走，而是被**备份进用户自己的云盘**。

`files/datastore/` 下三个文件都不是「偏好设置」那么轻：

| 文件 | 里面有什么 |
| --- | --- |
| `livehub_settings` | 同步 `selfSecret`、每台已配对设备的 secret、`loginRecords`（两个平台的 cookie 明文）、关注列表与全部设置 |
| `livehub_bilibili` | B 站会话 cookie |
| `livehub_douyin` | 抖音会话 cookie 与协商出来的 `ttwid` |

Auto Backup 默认把 `files/` 整个带走。于是用户的 Google 账号里有了一份 cookie：平台的
「退出所有设备」够不到那里，换机、恢复备份、几台机器共用同一账号时它会再出现一次。

- `data_extraction_rules.xml`（API 31+）：`cloud-backup` 排除 `datastore/`，
  `device-transfer` **保留**（写 `include`，不是什么都不写）。换机是用户主动走的一步，而且
  这个应用本来就有意把登录态同步给已配对设备——静默的那一半才是要拦的。
- `backup_rules.xml`（API 26–30）：那些版本只有 Auto Backup，所以「不备份凭据」等于「整个
  datastore 都不备份」，关注列表与设置一起留在旧机器上。这是明确的取舍：关注列表和 cookie
  在同一个 JSON 里、分不开，而关注列表本来就能通过局域网同步过去。

`BackupRulesTest` 钉四件事：两个文件的 `exclude` 都盖住 `datastore`；API 31+ 的
`device-transfer` 仍然包含它；`allowBackup` 还是 true（否则规则就成了摆设）；以及两个文件的
**根元素**分别是 `data-extraction-rules` 与 `full-backup-content`——平台对根元素不认识的规则
文件是**静默忽略**的，把 A 的内容粘进 B（两个文件都还在、都还有 `exclude`）会让凭据悄悄回到
云备份里。

### 缺陷二：关注刷新是串行 `map`，而且每次进 tab 都全量重查

`refreshFollowStatus` 对关注列表走 `map { liveStatus(...) }`：四十个关注是四十次往返依次等待，
一百个就长到列表看起来冻住了（每项还带最多三次重试）。而每次 `Navigate(Follow)` 都会启动
一轮——包括点已经在的那个 tab——连点几次就排队几轮，最后写入的还可能是较旧的一份。

- `Semaphore(6)` 并发；每条结果**按 key 合并进当前列表**，行随答案陆续点亮，而不是最后一次性
  出现。
- 普通访问 30 秒内复用上一次结果（`FOLLOW_REFRESH_MIN_INTERVAL_MILLIS`）；下拉刷新不受这个
  窗口限制。
- 取消语义不变：单 job + token 守卫，被取消的那一轮既不写结果、也不关别人的指示器。

用例两条。第一条用假 HTTP 客户端在 `yield()` 上**挂起**（不是阻塞）来测并发峰值：串行实现的
峰值恒为 1，并发实现会 ≥ 2，且完全不依赖墙钟时间（墙钟断言在 CI 上必然抖）。第二条钉住节流：
第一次进 关注 打一次 `/betard/`，切走再切回来不得再打。

### 三处文案

- 设置页主题说明写「打开深浅色开关由系统决定」，而界面上没有开关，是三个 chip。
- 抖音账号卡按钮写「扫码登录」，打开的是 WebView 登录页，扫码与验证码两种都支持
  （`DouyinWebLoginSheet` 自己的说明就是这么写的）。按钮改成「登录抖音」，卡内说明、搜索页
  提示与 2483 那条错误文案统一成「登录后」。B 站保留「扫码登录」——那条路径确实是二维码。

### 决定：竖屏播放页不加返回按钮

审查里我把它列成了「零个可见退出入口」。这一版明确**不加**：手势优先，左侧边缘滑动与系统
返回已经覆盖，画面上再摆一个箭头只是把导航做成两套，还和第六十四轮「删掉竖屏头部重复的
返回/关闭」互相抵消。记在这里是为了以后不要每轮重新提一遍。

### 本轮踩的坑

`ApplicationInfo.dataExtractionRulesRes` 在公开 SDK 里是 `@hide`（AOSP 里就是隐藏字段），
仪器测试里 `Unresolved reference` 直接编译失败。而且它红的是**仪器**那一格：`Build & test`
一直是绿的，因为 `assembleDebugAndroidTest` 只在仪器 job 里跑——第一眼看「Build & test 绿了」
会以为整体没事。

撤掉那条断言。接线本身不需要运行时检查：`android:dataExtractionRules="@xml/…"` 指向不存在的
资源在 aapt 阶段就会失败，manifest merge 也不会静默丢掉它。留下的是规则内容的断言，那才是
会被人改坏的地方。

工具经验一条：`ci.py logs --tail` 只打印末尾，完整日志已经落在 `dist-ci/job-*.log` 里；
在文件里 grep `e: ` 比读尾巴快得多，这也是这次找到编译错误的方式。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error（manifest 的两个新属性没有引入 error） |
| JVM 单元测试 | ✅ 750 个用例（新增 7 个） |
| 仪器测试 | ✅ 43 张截图，看过 `15/15b/16-settings`（两处文案） |
| Release assembly（R8） | ✅ |
| CI | ✅ `b34d0fa` 三个 job 全绿 |

本轮红过一次：`f5abaa5`，原因是 `dataExtractionRulesRes` 是 `@hide`。撤掉那条断言之后
`dda0139` 与 `b34d0fa` 连续全绿。第六十五轮的 `63fc7e2` 也是同一性质——红在测试自身，
不在实现。

### 下一轮

- 搜索行的文字列被两个 48dp 控件吃掉 60dp（第六十五轮记的），要回 12dp 得从封面（104dp）
  或行的内边距里拿。
- 「展开分类」在「全部」下的折叠箭头被 `FlowRow` 推到单独一行，看起来像分隔条。
- 功能面上投入产出最高的两条仍是：**开播提醒**（worker 每 30 分钟已经在查开播状态，只差
  一条通知）与 **PiP / 后台播放**（现在离开应用声音继续放，但没有通知也没有控制入口，
  还会和别的音频叠在一起）。
- 仍是那句：**真机验证**是最大空白，第五十九到六十六轮的改动全部只在 CI 上验证过。

---

## 第六十七轮迭代：画中画；搜索结果行的宽度还回来；折叠箭头不再单独一行

「开播提醒」按用户要求跳过，这一轮做的是剩下的两条界面欠账，加上一条一直空着的功能：
离开应用时声音还在放，却没有任何窗口。

### 画中画：离开应用时缩窗，而不是把声音留在后台

在此之前，按住 Home 之后直播的声音继续放，屏幕上什么都不剩——既没有通知可以停，也没有
窗口可以看。现在正在播的直播间会缩成画中画；没有在播的房间照常退出，不留一个空窗口。

- `android:supportsPictureInPicture="true"`。`configChanges` 早在第一版就包含
  `screenSize|smallestScreenSize|screenLayout|orientation`，正是 PiP 要求的那组，所以
  manifest 只加了一个属性。
- **没有按钮**。触发点是 `Activity.onUserLeaveHint()`：Home、最近任务、切换到别的应用时
  系统会调用它，来通知、来电时不会——这正是「用户自己想走」的语义。这一轮的定位也是
  「手势优先」：入口不新增，把已有的手势必有的结果做对。
- `PictureInPicture.shouldEnter(state)` 是纯函数：必须是播放页、已解析出播放地址、解码器
  没有报错。三条各有反例用例——没解析就缩窗，窗口里是个邮票大的转圈。
  不加 `Build.VERSION.SDK_INT` 判断：`minSdk` 就是 26，PiP 也是 26 进来的，那种判断只是
  看起来谨慎的死代码。
- `isInPictureInPictureMode` 用 `MutableStateFlow` 送给 Compose：组合函数拿不到那个回调，
  而 `Configuration` 也不反映它。
- `PlayerContent(pip = true)` 只留画面：侧边按钮、全屏栏、动作行、弹幕列表、双击暂停层
  全部让位。缩窗里每一样都需要「能瞄准的平面」，而展开/关闭是系统画在那个窗口上的。
- 竖屏流在缩窗里 letterbox 而不是裁切：`verticalFullBleed` 只管「填满手机竖屏」，16:9 的
  缩窗里填满等于把竖屏裁成中间一条。
- 顺带补上**音频焦点**：`setAudioAttributes(..., handleAudioFocus = true)`。原来玩家从不申请
  焦点，别的音乐 App 会和直播叠着放，来电也不躲。

**没有做的**（写在这里以免当成已完成）：`setAutoEnterEnabled`（Android 12 起手势进入 PiP 的
无缝动画）需要状态一变就刷新 `PictureInPictureParams`，留到有真机可验证的时候一起做；
媒体通知与前台服务也没做，所以**关掉 PiP 窗口之后音频仍会继续**——这一条和 PiP 之前的行为
一样（以前是按住 Home 之后继续放），不是这一轮引入的。

### 搜索结果行：把星标吃掉的 12dp 还回来

第六十五轮把行尾星标从 36dp 改到 48dp（这是对的），代价是文字列少了 12dp，
`11-search-results.png` 里「一条小团团」被截成「一条小…」。这一轮从行的密度里拿回来 14dp：
内边距 `10/10` → `8/6`、间距 `10` → `8`、封面 `104` → `100`。骨架屏同步改，否则首屏到达时
整行会横跳一下。

### 展开分类：折叠箭头不再是最后一个 chip

展开态里箭头原本是 `FlowRow` 的最后一项，于是它跟着最后一组走——斗鱼十二组会推到单独一行、
贴在左边距，看起来像分隔条。改成箭头是 `FlowRow` 的**兄弟**：固定在右边缘、与第一行齐平，
和折叠态（箭头在一行 chip 的末尾）在视觉上落回同一个位置。

### 本轮踩的坑

- **`Modifier.padding` 没有 `(start, end, vertical)` 这个重载**。我把它和
  `(start, top, end, bottom)` 混着写，编译报「None of the following candidates is applicable」，
  三个 job 一起红——因为它们都要编译。这是这一轮唯一一次三个 job 同时失败。
- **`asStateFlow()` 不能写在组合里**。`setContent { LiveHubApp(viewModel, flow.asStateFlow()) }`
  被 lint 的 `FlowOperatorInvokedInComposition` 判成 error，`Build & test` 红而另外两个 job
  绿——这也说明三个 job 不是冗余的：lint 只在一个里跑。
- **HTTPS 到 github.com 中途不通了**。这一轮开始时 `git push` 一直 `Could not connect to
  server`，但 `github.com:22`（SSH）与 `api.github.com:443` 都正常，于是改用
  `git push git@github.com:SilkKirk/LiveHub.git main`。记在这里：`ci.py` 走 api.github.com，
  和 git 的 HTTPS 通道不是同一条，一个不通不代表另一个也不通；排查顺序应该是
  「DNS → TCP 22/443 分别测 → SSH 兜底」，不要一直重试同一个通道。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error（23 条告警，仍是既有的依赖版本与图标形状那几类） |
| JVM 单元测试 | ✅ 756 个用例（新增 6 个） |
| 仪器测试 | ✅ 43 张截图，看过 `11-search-results`（名字不再截断）与 `01b-home-category-expanded`（箭头到右上） |
| Release assembly（R8） | ✅ |
| CI | ✅ `a8e6490` 三个 job 全绿 |

红过两次：`e28c636`（padding 重载，三个 job 全红）、`aa99bb2`（lint，只有 `Build & test` 红）。

### 下一轮

- 媒体通知 + 前台服务：关掉 PiP 之后音频还在继续，需要一个能停的入口。
- `setAutoEnterEnabled`：手势进入 PiP 的无缝动画，要有真机才验证得了。
- 「开播提醒」按用户要求搁置（worker 每 30 分钟已经在查开播状态，真要做得只差一条通知）。
- 真机验证：这一轮尤其需要——画中画的进入/退出/关闭三条路径在 CI 上一条都跑不到。

---

## 第六十八轮迭代：应用被隐藏时暂停，而不是留一段没人能停的声音

上一轮记下的洞：关掉画中画窗口之后，声音继续放，屏幕上什么都没有，也没有通知可以停。

**完整的解法是 `MediaSessionService` + 前台服务 + Android 13 的通知权限**，这样做还能把
锁屏/蓝牙/媒体面板一起接上。这一轮没有做它，理由写在下面「为什么停在这一半」；做的是另一半：
让那个状态**不存在**。

### 暂停从组合里搬进状态

`paused` 原本是播放页里的 `remember`。它工作得很好，也确实"随页面销毁而复位"，但它对页面
之外的一切不可见——包括 activity，而这一轮正是 activity 要暂停。

- `UiState.playerPaused` + `UiAction.SetPlayerPaused(paused)`：双击和 activity 走同一个入口。
- `openRoom` / `closePlayer` / `back` 都清掉它。不这么做，上一个房间（或上一次熄屏）的暂停
  会被下一个房间继承——用户点开直播间，画面是冻的，还找不到原因。
- 播放页的双击现在读 `state.playerPaused`。**这里有个坑**：`pointerInput(Unit)` 的闭包只在
  首次组合时创建，直接读参数会一直读到那一刻的 `state`，双击就成了"永远把首次的值取反"。
  用 `rememberUpdatedState` 包一层再读。

### `onStop` 就是那条退出路径

`MainActivity.onStop()`：没有缩窗却被隐藏时暂停。有 PiP 窗口时 activity 只是 paused、不会
stop，所以这条路径不会误伤正在缩窗播放的流；它接住的是三种情况——用户关掉了缩窗、系统拒绝了
开窗、熄屏。

不自动恢复：回来时停在那一帧，「已暂停 · 双击继续」的角标和手动暂停长得一模一样，
不需要再记一个"这次是自动暂停的"标记。

### 为什么停在这一半

`MediaSessionService` 里的 `startForeground` / 通知渠道 / `POST_NOTIFICATIONS` 运行时权限，
以及"服务没起来"（`ForegroundServiceDidNotStartInTimeException`）和"通知挂不上"这两类失败，
**在 CI 上一条都跑不到**：单元测试碰不到服务生命周期，仪器测试里那 43 张截图也碰不到。
这一轮之前的所有改动都能被 CI 判个对错，这一块不能——而它的失败形态是崩溃或一条停不掉的通知，
比"没有后台播放"糟糕得多。所以先把「无人能停的声音」消掉，后台播放留到有真机在环的时候做。

### 本轮踩的坑

`PlayerChromeTest` 新加的角标用例用了 `assertIsDisplayed`，而这个文件此前只用过 `assertTrue`
和 `count`，import 里没有它——**只有单元测试那个 job 红**，另外两个绿。这已经是第三次
"红在一个 job 上"了（lint 只在 `Build & test` 里跑、`assembleDebugAndroidTest` 只在仪器 job
里跑），值得记住：单看某一个 job 的绿不能推整体。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 758 个用例（新增 2 个） |
| 仪器测试 | ✅ 43 张截图 |
| Release assembly（R8） | ✅ |
| CI | ✅ `efe0b89` 三个 job 全绿 |

`0d7d295` 红过一次（缺 import，只有 `Build & test`）。

### 下一轮

- **媒体通知 + 前台服务**：`MediaSessionService` 接管播放器，UI 换成 `MediaController`，
  锁屏/蓝牙/通知一起来。要有真机在环——这也意味着这一条不适合在没有设备的时候做。
- `setAutoEnterEnabled`（第六十七轮记的）。
- 真机验证清单已经很长了：PiP 三条路径、`onStop` 暂停、音频焦点、局域网配对、四平台弹幕。

---

## 发版：v0.19.0

第六十五到第六十八轮之后发版（`v0.18.0..v0.19.0`，16 个提交）。Release workflow 一次通过：

- 产物 `LiveHub-v0.19.0-release.apk`，4.69 MB（4914456 字节），
  sha256 `6f0f1f8829c0fad3eac5f810f4ff50c651287b56c7c184b44821de23a3bd251b`，随包附
  `*.sha256.txt`。
- **release 签名**，不是回退的 debug 包：证书 `CN=LiveHub, OU=Personal, O=SilkKirk, C=CN`，
  证书 SHA-256 `2e45831c…bda33c`。workflow 里那条「release 包被 debug 密钥签名就让任务失败」
  的检查没有触发。
- 已标记为 latest，`prerelease = false`。
- `versionCode` 由标签推导（0.19.0 → 1900），高于 0.18.0 的 1800，覆盖安装不会被判成降级包。

体积与 v0.18.0 持平（都是 4.69 MB）。这一轮最重的新东西是画中画，而它只用框架 API
（`onUserLeaveHint`、`PictureInPictureParams`、`onPictureInPictureModeChanged`），没有引入
任何依赖。后台播放那一轮如果做 `MediaSessionService`，会带进 `media3-session`——体积和
风险都会变，这是把它单独留出来的另一个理由。

标签信息里是完整的变更说明（第六十五到六十八轮的修复与新能力）；Release 正文由
`generate_release_notes` 生成，附 `compare/v0.18.0...v0.19.0` 链接。

### 下一轮

- 媒体通知 + 前台服务（要真机在环）。
- `setAutoEnterEnabled`（要真机）。
- 不依赖真机的候选：关注页搜索/分组、四平台聚合搜索、把 `TouchTargetSizeCheck` 开成 error。
- 真机验证清单见上。

---

## 第六十九轮迭代：退出播放页缩成小窗

在这一轮之前，back 出播放页就是整段结束：解析出来的地址、弹幕 socket、画面全销毁，再进来
从解析开始重来一遍。现在退出去，右下角留一个小窗继续播。

### 一个组合，三种尺寸

这一轮的关键不是小窗本身，是**它和整屏播放是同一个组合**。

播放层在 `LiveHubRoot` 里只有一个调用点：整屏、小窗、画中画三种状态只改外层 `Box` 的
大小与位置。原因是换调用点会销毁持有 `SurfaceView` 的那个 `AndroidView` —— 也就是销毁
`ExoPlayer`、重新 `setMediaSource`+`prepare`。那样每次退出播放页都要黑一秒再重新连上 CDN，
小窗就成了个"看起来在播、其实重启了"的东西。同一调用点 + 改尺寸，`PlayerView` 只是重新
布局，音频连一帧都不会断。

代价是 `LiveHubRoot` 的结构变了：以前 `screen == Player` 时整棵树换成播放页、不套 `Scaffold`；
现在永远是一个 `Scaffold`，播放层是它的内容里最后一块，`shellHidden`（播放页或画中画）时
把底部导航、各个页面和窗口内边距全部让开。`contentWindowInsets` 在这一态要清零 —— 不清理的话
播放页会被 `Scaffold` 和自己的 `windowInsetsPadding(statusBars)` 各内缩一次，画面顶上多一条。

### 状态

- `UiAction.MinimizePlayer` / `ExpandPlayer`：back 与左滑（`BackSwipeContainer` 从根布局搬进
  `PlayerScreen`，这样它在小窗里也还在树上）改成最小化；小窗的 × 才是 `ClosePlayer`。
- `UiState.miniPlayer` 是派生的：`room != null && screen != Screen.Player`。不新增字段 ——
  "有房间"和"不在播放页"本来就在状态里，第三个字段只是多一个要维护的一致性。
- `ClosePlayer` 在小窗里关闭时**不换页**：用户本来就在浏览。只有从播放页关闭时才回到
  `playerReturnScreen`。
- Home 上按 back 先关小窗（栈的顺序），再按才是退出应用。

### 小窗自己的一层

`MiniPlayerChrome`：整窗的点击层（展开）+ 右上角的 ×（关闭）。× 声明在点击层**之后** ——
在 `Box` 里最后一个孩子才拿得到指针事件，反过来会被整窗的点击吞掉（`PlayerContent` 的
手势层踩过一次同样的坑）。小窗里没有其它控件：没有展开箭头（点画面就是展开），也没有拖拽。

### 画中画与暂停跟着改

- `PictureInPicture.shouldEnter` 从"在播放页"改成"有房间"：小窗里也是在看，离开应用不该
  把正在角落里播的流暂停掉。
- `MainActivity.onStop` 同样按房间判断：小窗会随应用一起消失，所以它也要暂停。
- `PlayerContent` 的参数 `pip` 改名 `compact`：小窗与画中画共用「只留画面」这一支，
  叫 `pip` 已经名不副实。

### 已知取舍

- 小窗没有拖拽关闭、也没有吸附到边缘：× 和 Home 上的 back 都能停，够用；拖拽要一整套
  手势与动画，留到有真机可看的时候。
- 小窗里的失败状态（解析失败、解码失败）会被 168dp 裁掉一部分，点开才看得全。这是有意的：
  小窗的职责是"还在播"，不是"解释为什么没播"。
- 换房间、切平台、切 tab 都不影响小窗；只有 ×、back、和打开另一个房间会动它。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 763 个用例（新增 5 个） |
| 仪器测试 | ✅ 44 张截图，新增 `06b-home-mini-player` 并逐张看过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `c46d397`、`0a44d47` 两个提交全绿，一次通过 |

`06b-home-mini-player` 是这一轮唯一新增的视觉证据：其余 43 张里 `room` 都是 null，播放层
根本不出现。画面里是"正在解析播放地址"的转圈 —— `capture` 对这个状态走 `LiveHubRoot`，
接不上播放页那边注入的 `videoSurface` 桩，而真实 `SurfaceView` 拍出来是一块黑，反而看不出
窗口形状。

### 下一轮

- **真机第一条要看的就是这一轮**：从播放页退出到小窗，画面是否真的一帧不断（没有任何地方
  能证明"没重建解码器"，除了设备）。
- 小窗拖拽关闭 / 吸附。
- 媒体通知 + 前台服务（要真机在环）。
- 真机验证清单：小窗、PiP 三条路径、`onStop` 暂停、音频焦点、局域网配对、四平台弹幕。

---

## 第七十轮迭代：四平台聚合搜索

一个聚合客户端最该有、却一直没有的能力：同一个主播在四个平台各搜一遍，过去要切四次 chip、
打四次关键词。README 里"对比同一个主播在斗鱼和虎牙"就是搜索存在的理由，而实现上是四次独立
搜索。

### 「全部」放在平台行首位

`UiState.platform` 一直是"浏览的那个平台"——搜索页此前**借用**它做自己的选择，所以"全部平台"
在状态里无处安放。这一轮加一个 `searchAllPlatforms`，`SelectSearchPlatform(null)` 表示全部：

- 选「全部」**不改动** `platform`：首页仍在那个平台，这个 chip 说的是搜索看哪里。
- 平台的选中态跟着模式走：全部选中时四个 chip 都不选中；再点某个平台退回单平台（并清掉失败表）。
- 已经选中时再点一次不重搜（和单平台 chip 的行为一致）。

### 四个请求一起发，结果按平台分组

`searchEverywhere`：`coroutineScope + async` 四个平台并行，`Platform.entries` 顺序拼接，
界面在 `LazyColumn` 里先放分组标题再放该平台的行。卡片本来就没有平台标签（第二十九轮删的，
理由是搜索结果永远只有一个平台），所以这个模式下平台名只能来自分组标题——否则四个来源混成
一列，看不出哪行是哪家的。

### 一个平台失败不算搜索失败

抖音匿名关键词搜索必然返回 2483（README 里记了三轮）。如果沿用单平台那套"失败就清空并报错"，
跨平台搜索在未登录时会变成一个空页面，而另外三个平台其实好好答了。

于是多了一个 `searchFailures: Map<Platform, String>`：失败平台逐条点名，作为列表里的独立一行
（`抖音：需要登录后按昵称搜索`）；四个平台全失败时这句话进空状态描述里。**不**再借用 `error`
—— 那个字段是"整个搜索失败了"的意思，语义不同。

### 这个模式没有翻页

每个平台各有游标，"加载更多"需要四个游标加一套"哪个先空"的说法。跨平台是**每平台一页**，
单平台保留原有翻页；`loadMoreSearch` 在这个模式下直接返回。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 767 个用例（新增 4 个） |
| 仪器测试 | ✅ 45 张截图，新增 `11e-search-all-platforms` 并看过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `c296f13` 三个 job 全绿，一次通过 |

新增截图里能读到的形状：字段标签是「在斗鱼、虎牙、抖音、哔哩哔哩里搜索」，chip 行是
全部/斗鱼/虎牙/抖音 + 第二行的哔哩哔哩，然后是「斗鱼 1 个结果」→ 卡片、「虎牙 1 个结果」→ 卡片、
`抖音：需要登录后按昵称搜索`（灰）、「哔哩哔哩 1 个结果」→ 卡片。

### 下一轮

- 跨平台搜索的翻页（四个游标）。
- 关注页搜索/分组（几百个关注时找人有意义）。
- 把 `TouchTargetSizeCheck` 开成 error，把 48dp 这类问题钉死。
- 真机验证清单不变：小窗、PiP 三条路径、`onStop` 暂停、音频焦点、局域网配对、四平台弹幕。

---

## 第七十一轮迭代：关注页按名字过滤

关注列表按「开播优先 + 手动顺序」排，一百个关注时找一个人只能靠滚。这一轮加一个名字过滤框。

### 框只在它帮得上忙的时候出现

和上方 chip 行同一条规则（那一行的条件是"能收窄才画"）：`FOLLOW_SEARCH_THRESHOLD = 12`
——约六行、两个滑屏。以下时一滑就到，头顶 56dp 输入框是没人用的装饰；以上时它就是最直接的入口。

有一个例外：**已有查询时无视阈值**。否则结果收窄到 3 个的那一刻，输入框会从手指底下消失。

### 命中名字或标题，忽略大小写

用户记住的是两个字段中的一个：列表里认人（主播名），标题里认节目。四个平台的昵称都混着拉丁
和 CJK（`DNF` / `dnf` / `PDD`），所以 `ignoreCase`。

### 空状态的歧义

原来所有空结果都是「关注的主播都没有在播」——有查询时那是句假话。现在有查询时换成
「没有找到「x」」+「清空搜索」，没有查询时才按 `直播中 / 未开播 / 全部` 分三种说法。

**特别关注头像行不受查询影响**：它自己的契约就是"不被下方那一行筛选影响"（第六十五轮写的），
查询也是下方那一行。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 772 个用例（新增 5 个） |
| 仪器测试 | ✅ 46 张截图，新增 `07c-follow-search` 并看过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `fe47b11` 三个 job 全绿，一次通过 |

新增截图（14 个关注）里能读到：标题行「关注 7/14 正在直播」、搜索框、只有 ＋ 的特别关注行、
三个 chip、以及两行卡片——也就是这个框在最小屏上要花掉的高度，`07-follow-list`（5 个关注）
不受影响，是这一轮没有动到短列表的证据。

### 下一轮

- 跨平台搜索的翻页（四个游标）。
- 关注分组/标签（比过滤更进一步，要给关注打标签并同步）。
- 把 `TouchTargetSizeCheck` 开成 error。
- 真机验证清单不变：小窗、PiP 三条路径、`onStop` 暂停、音频焦点、局域网配对、四平台弹幕。

---

## 第七十二轮迭代：跨平台搜索翻页

第七十轮的跨平台搜索只取每个平台一页，理由写在那一轮里："加载更多"要四个游标。这一轮把四个
游标补上，那条限制随之作废（第七十轮那段记录是当时的事实，不改它）。

### 一个游标变成一张表

`searchCursor: String?` 换成 `searchCursors: MutableMap<Platform, String?>`。单平台模式就是这张表
里只有一项——不是两套机制，是一个能装一到四项的表。提交、切平台、清空输入都改成清表。

### 一次触底，每个还有游标的平台各拉一页

`loadMoreEverywhere`：从表里取出**当前**的游标（不是进协程再读——请求要带的是做决定那一刻的
游标），并行请求，结果按 key 去重后追加。追加在列表尾部不影响分组：界面是按 `Platform` 顺序
过滤渲染的，所以新一页自然回到它自己的分区里。

`searchHasMore` 在跨平台模式下表示"至少还有一个平台有下一页"。

### 失败的那一页：丢游标 + 点名

某个平台的第二页失败时，重试同一个游标只会重复失败，所以**丢掉它的游标**（这个分区到此为止），
并把它记进 `searchFailures`。

界面因此改了一处：失败行原来只在该平台**没有结果**时画，现在放在该分区之后 —— 一个平台完全
可能第一页答了、第二页挂了，"这一段不再增长"和"这个平台一个字没说"一样需要解释。

### 一个没有被测试直接覆盖、但值得记的边界

没有游标的平台不会被问第二次。如果被问，`cursor = null` 会再拿一次第一页，而 `distinctBy` 会
把重复的房间悄悄丢掉——结果看起来完全正常，只是白打了一次请求。所以用例里给假适配器加了
调用日志，断言 B 站只被问过一次。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 773 个用例（新增 1 个） |
| 仪器测试 | ✅ 46 张截图（这一轮不改任何渲染） |
| Release assembly（R8） | ✅ |
| CI | ✅ `d047cd6` 三个 job 全绿，一次通过 |

### 下一轮

- 关注分组/标签（比过滤更进一步，要给关注打标签并走同步——会动到 `FollowRecordSet` 的记录格式，
  得单独一轮）。
- 把 `TouchTargetSizeCheck` 开成 error。
- 小窗拖拽关闭 / 吸附。
- 真机验证清单不变：小窗、PiP 三条路径、`onStop` 暂停、音频焦点、局域网配对、四平台弹幕。

---

## 第七十三轮迭代：把「48dp」变成 CI 能抓的东西

这一轮没有功能，只有两件防回归的事。起因很具体：48dp 这条线在本项目被破过两次，而**两次都是
读代码发现的，当时测试全绿**。

### 静态那一半：`TouchTargetSizeCheck` 开成 error

`app/build.gradle.kts` 里加了 `lint { error += "TouchTargetSizeCheck" }`。Compose 自带这条
检查，本来就是 warning；提成 error 之后，第三次"`Modifier.size(32.dp)` 加在 `IconButton` 上"
这类写法会在 `:app:lintDebug` 阶段就红。

第一次跑就通过——说明现在没有静态可判的违规，它防的是下一次。

### 动态那一半：真的点一下边缘

`TouchTargetTest` 直接对卡片星标做触摸注入，而不是量语义边界：

```kotlin
onNodeWithContentDescription("关注").performTouchInput { click(Offset(6f, 24f)) }
```

6dp 在 40dp 之内、32dp 之外，正好把"padding 版本"和"现在"分开。

**这条用例第一次是红的，而它红出来的事实比用例本身重要**：第一版点的是节点自框的 (4,4)，
结果落到了卡片上——说明 Material3 的 `IconButton` 是 **48dp 节点 + 40dp state layer**，
最外那圈**不属于指针区域**。

所以第五十九/六十五轮那句「`size(48.dp)` 会让内层那个 40dp 被约束撑到 48dp」是错的：48 是
**节点**尺寸，不是手指能到的地方。`size(48.dp)` 的真实收益是 40dp（Material 自己的 state
layer），比 padding 版本的 32dp 好，也已经是这个组件能给的上限。代码注释和这条记录都按事实改了
——留着一句听起来更漂亮的错话，下一次就会有人照着它推理。

顺带核对另外三处触控修正：`PillButton`、全屏栏两个图标、小窗的 × 之外的两处，`clickable`
都直接加在 48dp 的盒子上（全屏栏那个是 `size(48).clickable().padding(12)`，可点在外、内边距在
内），所以它们是真的 48dp；只有 `IconButton` 受 40dp 上限约束。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error（含新提级的 `TouchTargetSizeCheck`） |
| JVM 单元测试 | ✅ 775 个用例（新增 2 个） |
| 仪器测试 | ✅ 46 张截图（这一轮不改渲染） |
| Release assembly（R8） | ✅ |
| CI | ✅ `712451c` 三个 job 全绿 |

`33b6107` 红过一次，红的就是上面那条新用例——它是这一轮唯一一次"测试抓到了实现之外的真相"。

### 下一轮

- 关注分组/标签（会动 `FollowRecordSet` 的记录格式，得单独一轮）。
- 小窗拖拽关闭 / 吸附。
- 媒体通知 + 前台服务（要真机在环）。
- 真机验证清单不变：小窗、PiP 三条路径、`onStop` 暂停、音频焦点、局域网配对、四平台弹幕。

---

## 第七十四轮迭代：关注标签；小窗拖出去关闭

发版前的最后两条欠账。

### 关注标签

给关注的直播间加自由标签，关注页按标签筛选，标签随关注记录同步。

**它存在房间记录里**，和 `order`、`special` 并列的一个可选字段 —— 不新增记录类型、不升
`RECORDS_VERSION`。上一轮我说"这会动到同步记录格式，得单独一轮"，看过 `FollowCodec` 之后那个
判断可以收回：记录的值本来就是一段 JSON，加一个**只在非空时写出**的字段，老版本读到就是
"没有标签"，不需要迁移。

代价写在注释里：旧版本重写记录（换序、特别关注、30 分钟快照）会把它不认识的 `tags` 丢掉。
两台设备都跑这个版本时不会发生；这也正是没有把标签做成独立记录类型的原因 —— 那需要升版本
和一次迁移。

三条会重写记录的路径都显式带上标签：**特别关注 toggle、30 分钟快照、标签写入本身**。`special`
当年就是这么丢的，所以 `FollowTagStoreTest` 专门钉了前两条，而不是只测"写了能读回来"。

界面：标签 chip 进筛选行（带 `#` 前缀，免得和平台 chip 撞名）；**长按卡片**打开编辑面板，
面板列出所有已用标签，第二个房间基本是点一下而不是再打一遍 —— 卡片上已经有单击（打开）和
星标（特别关注），第三个常驻控件不值得占 140dp 的角。

空状态：标签筛选无匹配时是「没有带「x」的主播」，按钮改成「清空筛选」（它现在同时清掉名字
查询与标签）。

### 小窗拖出去关闭

小窗可以横向拖走：拖过宽度的 40% 关闭，否则用 `animateFloatAsState` 弹回。

阈值取 40% 而不是"任何拖动"：小窗正下方就是列表，横着划一下是滚动列表的起手式，顺手关掉
正在播的直播间太狠。× 保留 —— 没人发现过的手势不能当唯一出口。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 785 个用例（新增 10 个） |
| 仪器测试 | ✅ 46 张截图（没有 fixture 带标签，也没有拖拽的静止态） |
| Release assembly（R8） | ✅ |
| CI | ✅ `9b263de` 三个 job 全绿，一次通过 |

没有给标签面板加截图：它只能靠长按打开，而截图 harness 目前只会点（`clickDescription`）。
这一块由 `FollowTagsTest` 覆盖，视觉上留给下一轮补 —— 记在这里而不是假装它被看过。

### 下一轮

- 标签面板的截图（需要给 harness 加一个"长按某段文字"的参数）。
- 媒体通知 + 前台服务（要真机在环）。
- 真机验证清单不变：小窗、PiP 三条路径、`onStop` 暂停、音频焦点、局域网配对、四平台弹幕。

---

## 发版：v0.20.0

第六十九到第七十四轮之后发版（`v0.19.0..v0.20.0`）。Release workflow 一次通过：

- 产物 `LiveHub-v0.20.0-release.apk`，4.70 MB（4930840 字节），
  sha256 `87e86348017e6f5a9c9821ade275672f4cfaeb78822be30093f016fd30d1dd42`，随包附
  `*.sha256.txt`。
- **release 签名**：证书 `CN=LiveHub, OU=Personal, O=SilkKirk, C=CN`，workflow 里那条
  「release 包被 debug 密钥签名就失败」的检查没有触发。
- 已标记为 latest，`prerelease = false`。
- `versionCode` 由标签推导（0.20.0 → 2000），高于 0.19.0 的 1900。

体积比 v0.19.0 涨了 0.01 MB（4.69 → 4.70）。这一轮的代码不少（小窗、聚合搜索、标签、
翻页），但没有新增依赖——画中画用框架 API，标签用现有 JSON、搜索复用已有适配器。

标签信息里是分项说明；Release 正文由 `generate_release_notes` 生成，附
`compare/v0.19.0...v0.20.0` 链接。

### 这一版之后仍空着的

- **媒体通知 + 前台服务**：关掉小窗之后音频仍会继续（和 0.19.0 之前一样），需要真机在环。
- **真机验证**整张清单：小窗切换是否真的不重建解码器、PiP 三条路径、`onStop` 暂停、
  音频焦点、局域网配对、四平台弹幕、平板列数。这是从第五十九轮起就存在的问题，这一版又
  多了三项只在 CI 上验证过的东西。
- 标签面板没有截图（harness 只会点，不会长按）。

---

## 第七十五轮迭代：标签的两张截图，以及截图自己抓到的排序问题

上一轮结尾留了一句「标签面板没有截图，因为 harness 只会点、不会长按」。这一轮补上，
顺带给标签 chip 行也拍了一张 —— 而那张图暴露了一个真问题。

### harness 加了「长按某段文字」

`capture(longClickText = …)`：长按匹配该文字的节点，再推进一帧。标签面板只能靠长按打开，
没有任何 `UiState` 能表达「面板开着」，所以除了真的按一下没有别的办法拍到它。

### 第一张图什么都没证明

`07d-follow-tags` 的第一版拍出来是一行**没有任何标签**的 chip 行：标签排在
全部/直播中/未开播/斗鱼/虎牙 之后，被横向裁在屏幕外。

这不是截图的问题，是排序的问题 —— 那一行是横向滚动的，**位置就是优先级**。标签是用户
自己建的、来这里就是要用的；平台 chip 只在跨平台关注时出现，而且一滑就到。所以把标签挪到
平台之前，并把 fixture 换成单平台三张卡：`#常看` 现在落在可见区里，第二个标签仍在一滑之外
（滚动行的常态）。

如果只是「补一张图」，这件事会被写成"补了截图"就过去了；是**看图才发现图里没有要拍的东西**，
接着才发现排序不对。

### 面板那张

`07e-follow-tag-editor`：长按第一张卡打开面板，`expectText = "完成"` —— 没有它，一次什么都
没打开的长按也会拍出一张"看起来合理"的网格图。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 785 个用例（这一轮不改逻辑，只改一个 chip 的顺序） |
| 仪器测试 | ✅ 48 张截图，新增 `07d-follow-tags`、`07e-follow-tag-editor` 并逐张看过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `0729a11` 三个 job 全绿 |

### 下一轮

- 媒体通知 + 前台服务（要真机在环）。
- 真机验证清单：小窗、PiP 三条路径、`onStop` 暂停、音频焦点、局域网配对、四平台弹幕。
- 若标签多到一行放不下，考虑单独一行而不是继续挤同一行 —— 现在只有第一两个标签保证可见。

---

## 发版：v0.20.1

v0.20.0 之后紧接着的一次补丁发版。原因是 v0.20.0 的 tag 打在第七十四轮上，而标签 chip 的
可见性问题是**第七十五轮看图时才发现**的：加了标签却看不到，等于没加。这种"发出去之后
才发现"的东西不该等到下一个功能版。

- 产物 `LiveHub-v0.20.1-release.apk`，4.70 MB（4930840 字节，与 0.20.0 相同 —— 这一版
  只改了一个 chip 的先后顺序），sha256
  `526f671d561e091fa2f7bb5e5b8cdbe07aaf8d32ebcd69780ecf9a25b1bd7168`。
- release 签名、latest、`versionCode` 2001。

从这一版起，"截图"这件事有了一个明确的用途：不只是留档，**看图本身就是一次验证**。
第七十五轮那张什么都没拍到的图，抓到了一个读代码和跑测试都抓不到的排序问题。

---

## 第七十六轮迭代：标签单独一行

第七十五轮把标签挪到平台 chip 之前，只解决了**第一个**标签的可见性：一行横滚、前面还有三个
状态 chip 时，第三个标签照样在屏幕外。标签是**自己会长**的一类，本来就不该和固定的小集合
挤在同一行。

- 标签挪到自己一行，有标签或正在按标签筛选时出现，从左边开始排。
- 上面那行的可见条件回到原来的判断（不再因为"有标签"而出现）—— 三个状态 chip 在没有任何
  标签时仍然是"能收窄才画"。
- 代价：有标签时多 40dp。640dp 窗口上（头像行 + 两行 chip）网格还剩约两行卡片，
  与第七十一轮量过的头部高度是同一量级。

用例断言的是**位置**而不是存在性：`#常看` 的顶边必须在「全部」之下。存在性一直是真的 ——
第七十五轮的问题恰恰是"东西存在，但在屏幕外"。fixture 同时改成 1 直播 + 1 未开播，否则
状态行根本不该出现，断言会拿一个不存在的节点做比较（这种"测试因为错误的理由通过或失败"
是这个仓库最常记的一类坑）。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 786 个用例（新增 1 个） |
| 仪器测试 | ✅ 48 张截图，`07d-follow-tags` 重新渲染后三个标签都在一行里 |
| Release assembly（R8） | ✅ |
| CI | ✅ `a8ceba0` 三个 job 全绿 |

### 下一轮

- 媒体通知 + 前台服务（要真机在环）。
- 真机验证清单：小窗、PiP 三条路径、`onStop` 暂停、音频焦点、局域网配对、四平台弹幕。
- 这一轮的改动还没有进过发版包：v0.20.1 里是"标签排在平台之前"，不是独立一行。

---

## 发版：v0.20.2

第七十六轮的补丁发版。v0.20.1 里的标签排序只解决了**第一个**标签的可见性，这一版才是独立一行。

- 产物 `LiveHub-v0.20.2-release.apk`，4.70 MB（4930840 字节，与 0.20.0/0.20.1 相同 ——
  三次发版都没有新增依赖，这一版只挪了一行 chip），sha256
  `de43fbffd5d06954e9e4e2fcc82f2b731d6ae5f9d9ff8c5e5290f52b02f9a383`。
- release 签名、latest、`versionCode` 2002。

连续三个补丁版（0.20.0 → 0.20.1 → 0.20.2）都是同一个功能线的收尾：标签先做出来、再被发现
"看不见"、再被发现"只看见一个"。前两次都是**看图**发现的，没有任何测试红过。这一版之后，
"标签"这条线才算真正做完。

### 之后

- 媒体通知 + 前台服务（要真机在环）：关掉小窗后音频仍会继续。
- 真机验证清单：小窗切换是否一帧不断、PiP 三条路径、`onStop` 暂停、音频焦点、局域网配对、
  四平台弹幕、平板列数。
- 在没有真机之前，可以做的只剩"再加一个功能"这类事，不再是"还欠着什么"。







---

## 第七十七轮迭代：播放页的三种形态收敛成一套 chrome

本轮不是从待办里挑的，是一次界面审计的结果（第七十六轮结束时待办只剩"媒体通知"这条要真机的，
但审计逐张核对 48 张截图 + 参考项目截图 + UI 源码后，发现播放页还有三个"进得去、出不来、
关注不了"的形态）。三条同源：**chrome 只承认按钮，不承认窗口与平台。**

### 缺陷是什么

1. **横屏播放页只剩一块视频。** 360dp 高的横屏窗口里，16:9 画面
   （`fillMaxWidth().aspectRatio(16f/9f)`）正好吃满高度，`RoomActionRow` 和弹幕列表被挤到
   窗口外；弹幕层要求 `fullscreen || verticalFullBleed`，而 `fullscreen` 只由按钮置位，
   所以横屏下**没有弹幕、没有关注、没有退出全屏**，屏幕上只剩视频 + 右侧三个圆钮，也不能滚动。
2. **竖屏直播铺满时没有关注按钮。** `verticalFullBleed` 分支只画主播名一行，`RoomActionRow`
   被 `if (!compact && !fullscreen && !verticalFullBleed)` 整个排除，而关注按钮只存在于那一行。
   抖音的直播基本都是竖屏，等于"进去之后关注不了"。
3. **竖屏播放页没有任何可见的返回。** `PlayerScreen.kt` 的原注释写得很清楚：
   "closing the player is the left-edge swipe or the system back gesture"。而同一个仓库给迷你窗
   加 × 的理由正是「a gesture nobody has discovered is not a control」（`LiveHubRoot.kt`）。

### 为什么会这样

三处都不是笔误，是三个各自合理、合起来不成立的决定：

- 第 1 条：`fullscreen` 是 `remember` 的一个布尔，只由按钮写。布局按"竖屏 + 按钮"设计，
  没人把"窗口变矮"当成一次输入 —— 而横屏正是唯一会让竖屏布局放不下的窗口形态。
- 第 2 条：全宽分支是为了"竖屏直播填满屏幕"加的，加的时候把操作行连同它下面的弹幕列表一起
  排除了。操作行里除了关注还有标题与分区，被排除是合理的；**唯一没被搬到别处的是关注**。
- 第 3 条：删掉旧胶囊头时，"返回和关闭都调 `ClosePlayer`，而且系统返回与左边缘滑动已经到处都能用"
  这个判断本身没错，但它被当成了"不需要控件"的理由。第 2 条与第 3 条叠在一起，就是竖屏直播态
  既不能关注也不能退。

而且**这三条都看不见**：`ScreenshotTest` 固定 320×640（第三十五轮明确决定不加横屏截图），
竖屏分支需要真解码器报告宽高比（`videoSurface` 一被替换就永远拿不到），所以它们一次都没进过
任何截图或断言。

### 怎么修的

- **横屏 = 全屏。** 新增 `playerFullscreen(landscapeWindow, manualFullscreen)`：窗口是横的
  即进入全屏，`fullscreen` 由它派生，不再需要 `LaunchedEffect` 去翻标志（也就没有"转回竖屏时
  忘记复位"这个状态）。横屏下：侧栏不画「退出全屏」（没有竖屏布局可退，按钮点了也不会变），
  全屏栏的返回改为「返回」= 缩小（与系统返回一致），`BackHandler` 在横屏下让位给
  `LiveHubRoot` 的返回。
- **`PortraitTopBar`。** 16:9 时只有左上角一个 48dp 返回；全宽时是 `[返回][主播名][关注星]`
  一行，带渐变遮罩。关注星**只在全宽时出现**：那时操作行不存在，它是唯一入口；
  16:9 时操作行里那颗药丸就在两行之下，再画一个只是重复。
- **错误/离线态不画返回。** 那两种状态自带居中的「返回」，同一屏两个同一动作是旧胶囊头被删的
  原因。判据按 `VideoSurface` 的 `when` 顺序重算：有画面、`loading`、或"既没 loading 也没
  error"的解析中态才画。
- **两个浮层顶栏补 `WindowInsets.statusBars`。** 画面在横屏/全宽下是 edge-to-edge 的，
  此前顶栏压在状态栏下面（真机上被时钟压住）。截图里 inset 为 0，所以这条**只有真机才验证得到**。
- **`PlayerContent` 新增两个参数。** `landscapeWindow`（横屏语义，决定返回键去哪）与
  `videoAspectHint`（解码器报宽高比之前先假定一个）。后者是这一轮能拍到竖屏分支的唯一办法，
  和已有的 `videoSurface` 参数同一类：harness 需要。

### 踩了什么坑

- **`videoAspect` 只能由真解码器教会。** `PlayerContent` 的 stub surface 不走
  `onVideoAspectRatioChanged`，所以 `verticalFullBleed` 在测试与截图里永远为 false —— 这才是
  这条分支七十六轮零覆盖的机械原因，不是"没人想到要测"。解法是加一个只作为初值的 hint，
  真解码器一报就覆盖。
- **第一版判据写漏了一种状态。** 先写的是 `effectiveVariant != null || state.loading`，漏掉了
  "既不 loading 也没有 error"的解析中态（那个分支显示的是同一个 spinner）——一个永远转圈、
  没有出口的屏幕。按 `VideoSurface` 的 `when` 逐支重算后才对。
- **`17b` / `17c` 逐字节未变**，说明截图环境里 `WindowInsets.statusBars` 是 0：状态栏 inset
  这一条在 CI 上证明不了，只能记下来留给真机。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error（Build & test job） |
| JVM 单元测试 | ✅ **790** 个用例（上轮 786，本轮新增 4 条），0 失败 |
| 仪器测试 | ✅ **49** 张截图（新增 `17e-player-vertical`），逐张看过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `938ce47` 三个 job 全绿 |

新增/变化的截图：

| 图 | 变化 | 原因 |
| --- | --- | --- |
| `17e-player-vertical` | 新增 | 竖屏直播全宽分支此前零截图；这张同时证明「返回 + 主播名 + 关注」一行 |
| `17-player`、`17d-player-bilibili` | 变了 | 16:9 画面左上角多了一个 48dp 返回 |
| `18-player-loading` | 变了 | 转圈时也有出口了 |
| `19-` / `19b-` / `19c-` | 逐字节未变 | 错误与离线态自带「返回」，故意不画第二个 |
| 其余 43 张 | 逐字节未变 | 本轮只动播放页 |

`PlayerChromeTest` 新增 4 条，全部断言**位置或动作**而不是存在性：

- `the portrait player shows a way out over the picture`：返回按钮的 `boundsInRoot` 必须在
  操作行之上（探针：停在画面外的按钮在语义树里照样存在，第七十五轮那张图就是这么漏的），
  点击必须发出 `MinimizePlayer`；
- `a landscape window puts the way out on the bar`：横屏下恰好一个「返回」、零个「退出全屏」，
  点击 = 缩小；
- `a vertical stream keeps follow on the bar`：全宽时操作行不画（文本「关注」0 个）、
  星形按钮 1 个、点击发出 `ToggleFollow`；
- `rotation decides full screen`：纯函数三条，横屏 / 竖屏 / 手动。

### 没做到的

- **横屏的真实观感**仍然没有截图。Robolectric 里 `w640dp-h360dp` 只能断言控件在不在，看不到
  16:9 画面在 640×360 里怎么排、弹幕层叠在什么位置。真要做视觉回归，还得按第三十五轮说的
  在 CI 矩阵里加一台横屏模拟器。
- **状态栏 inset 只有真机能验**（见上）。
- **平板横屏**：`playerFullscreen` 用的是 `orientation`，所以 1024×768 的平板一进播放页就是全屏。
  它仍有返回/关注/弹幕层，只少了标题与分区那两行（在操作行里）。若以后要区分"手机转屏"与
  "平板本就横着"，判据应改成窗口高度而不是方向。

### 下一轮

审计里剩下这些（按我判断的优先级）：

- **首页平台 tab 在 320dp 上把「哔哩哔哩」裁成「哔哩」**（`01-home.png` 可复核）：4 个 tab
  平分 264dp，`Text(maxLines = 1)` 默认 `Clip`。参考项目底部导航写的是「B站」——平台短名有现成先例。
- **搜索页平台 chip 折成 4+1 两行**：`SearchScreen` 用 `FlowRow`，而首页/关注页的同类行都是
  `LazyRow`。同一类控件两种行为才是根因。
- **关注页不能取关**：星标在那一页是「特别关注」，长按是标签，没有取关入口。
- chip 选中态是 `secondaryContainer`（青），与品牌红并存；`labelSmall` 10sp 偏小；
  卡片上每张都画 LIVE 角标（首页全是直播中）。
- 功能面：播放历史、分享直播间链接、后台刷新开关、自动同步。
- 媒体通知 + 前台服务仍然要真机在环。


---

## 第七十八轮迭代：平台名在窄容器里的两种失真

从第七十七轮审计清单的第 1、2 条开工。两条同一个根因：**控件里塞了本该给句子用的全名。**

### 缺陷是什么

1. **首页平台 tab 把「哔哩哔哩」画成「哔哩」**（`01-home.png` 顶部可复核）。四个 tab 平分
   `320 - 8 - 48 = 264dp`，每个 66dp，扣掉 `Tab` 自己的内边距只剩两个字的位置；单行 `Text`
   默认 `TextOverflow.Clip`，于是既不省略也不换行，直接切掉——不报错，测试也不会红。
2. **搜索页平台 chip 折成 4 + 1**（`09-search-idle.png`）：「哔哩哔哩」独占第二行。
   那一行用 `FlowRow`，而首页的分组行、关注页的筛选行都是 `LazyRow`——**同一类控件两种行为**，
   这才是根因，不是"字太长"。

### 为什么会这样

- `Platform` 只有 `displayName` 一个名字。第二十二轮把平台切换器从一排可滚的 `FilterChip`
  改成四等分的 `PrimaryTabRow`（当时是为了把头部从 41% 屏高降到约 100dp），宽度从"内容决定"
  变成了"四等分"——名字长度**第一次成为约束**，而模型里没有第二个可选的名字。
- 搜索页那一行是另一种偷懒：想要"排不下就换行"，用了 `FlowRow`，没注意到 App 里其它同类行
  都靠横滚。当时五个 chip 只在哔哩哔哩这一档溢出，于是最后一个芯片掉到第二行、独占一行。

### 怎么修的

- `Platform` 新增 `shortName`（斗鱼 / 虎牙 / 抖音 / **B站**），规则写进注释：**控件用短名，
  句子用全名**。tab 与 chip 改用它；`displayName` 留给正文（搜索失败行、平台分组标题、
  空态描述、播放页副标题、设置页关于卡）。枚举按名字序列化，加一个构造参数不影响已存数据。
  「B站」不是新造的叫法：参考项目自己的底部导航就写 B站（`screenshots/douyu.jpeg`）。
- 搜索页平台行改 `LazyRow`（与其它 chip 行一致），并在选中项**真的不在可见范围**时
  `scrollToItem` 把它带进来。判据必须等第一次布局：`layoutInfo` 在首帧是空的，第一版把它当成
  "什么都不可见"，于是默认选中的斗鱼被顶到最左、把「全部」切掉一半——`09-search-idle` 那张图
  当场抓到了（见"踩了什么坑"）。
- 关注页的平台 chip 一并改短名：同一个控件，同一条规则。

### 踩了什么坑

1. **Robolectric 的字体度量是桩，这条断言写不出来。** 第一版断言"每个 tab 的
   `TextLayoutResult.didOverflowWidth == false`"，CI 报：
   `B站 was clipped: it wants 2.5px and was given 34.0px`——两字标签的内在宽度只有 2.5px，
   `didOverflowWidth` 对肉眼完整的标签照样返回 true。节点 bounds 同样无用：被裁的标签报告的是
   "允许的宽度"，两种情况下完全相同。这正是仓库里所有密度类测试断言**位置**而不是**宽度**的
   原因。最终落成模型规则（`shortName` ≤ 2 字符，就是 tab 的预算），并在注释里写明渲染侧的
   证据是 `01-home.png`——真实字体只存在于仪器测试环境。
2. **滚动要下一帧才应用，截图只推进一帧。** `11c-search-bilibili` 的第一版拍到的是滚动**前**的
   状态：选中的 B站 在右边缘被切一半，看图会以为没修。试过给这一格补 `advanceMillis = 16`
   （一帧），**实测无效**——两次渲染逐字节相同。那条改动已撤回，记在这里：harness 冻结时钟，
   而 `scrollToItem` 需要 frames，推进一帧不够。行为本身由下面的用例守。
3. **那条用例第一版靠"几像素"通过。** `the restored platform is scrolled into view` 原来只
   `assertIsDisplayed`：右边缘露几像素也算 displayed，**滚动没生效时它照样绿**。改成对
   `boundsInRoot.right` 与 320dp 窗口比较——只有整块可见才通过。改完 CI 仍绿，说明滚动确实生效
   （否则这条会红），也说明原来那条断言是假的。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error（Build & test job） |
| JVM 单元测试 | ✅ **792** 个用例（上轮 790，本轮新增 2 条），0 失败 |
| 仪器测试 | ✅ **49** 张截图，逐张看过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `186044d` 三个 job 全绿 |

截图：**25 张变化 / 24 张逐字节未变**。

| 分组 | 张数 | 为什么变 |
| --- | --- | --- |
| 首页（含平板/深色/迷你窗） | 12 | tab 第四个字变成「B站」 |
| 搜索（含四种状态与三个平台） | 11 | 平台行从两行变一行、chip 短名、选中项滚动 |
| 关注 | 2 | 平台 chip 短名（`07b` 是弹层背后的 chip 行，`07c` 是搜索框上方那行） |
| 其余（同步 / 设置 / 播放 / 空态） | 24（未变） | 本轮不动这些页 |

新增 2 条用例：`the restored platform is scrolled into view`（整块可见 + 选中态）、
`every platform tab label fits two characters`（模型规则，附 Robolectric 为什么测不了宽度的
注释）。`SearchPlatformSwitchTest.all four platforms are offered` 改成"滚动到每个平台再断言
可见"——原来那条在 320dp 上把第五个 chip 当成了不存在。

### 没做到的

- **五个 chip 一共需要约 364dp，320dp 的手机只有 296dp。** 本轮选了"横滚 + 选中项自动带入"，
  代价是默认位置下第五个 chip 只露出一点边（标准横滚提示，但与第七十六轮给标签单独开一行的
  判据不完全一致）。真想根治要做**更紧凑的 chip 变体**（8dp 内边距即可省下 80dp），但那会引入
  一个手写控件——触控目标、水波纹、`TouchTargetSizeCheck` 都得自己保证，值得单独一轮。
- **大字号下 tab 仍会截断**：「B站」两个字符在 `fontScale = 1.5` 时也要 48dp，66dp 的 tab
  扣掉内边距放不下。这条应该在字号那一轮一起解决（届时要么再缩内边距，要么让 tab 行可滚）。
- `11c` 拍不到滚动态（见坑 2）。若以后要视觉证明，正确做法是让 harness 能推进多帧，而不是
  在这一格加特例。

### 下一轮

审计清单还剩（`loop-runbook.md` 第五节）：

- **关注页不能取关**：星标在那一页是「特别关注」，长按是标签，没有取关入口。
- **视觉一致性一轮**：chip 选中态取 `secondaryContainer`（青）与品牌红并存；`labelSmall`
  10sp 偏小；首页每张卡都画 LIVE 角标（首页列出的全是直播中）。
- 功能面：播放历史、分享直播间链接、后台刷新开关、自动同步。
- 媒体通知 + 前台服务仍然要真机在环。


---

## 第七十九～八十一轮迭代：三条界面/功能项并行做（首次换成智能体分工）

从这两轮起循环的执行方式变了：把三条**写作用域互不重叠**的缺陷拆成三个任务，三个 agent
并行做，Lead 负责 review、分轮提交、跑 CI 与写记录。三条改动没有共享文件，所以一次推送
在 HEAD 上验证；若红，可按 commit 二分。集成时逐条核对过 diff 只落在各自作用域内。

提交：`598f08c`（79）、`5e1efbe`（80）、`71922bf`（81）、`b38aa2d`（截图 harness）。

---

## 第七十九轮迭代：关注页能取关了，但要两步

### 缺陷是什么

关注页没有任何取关入口。卡片上的点击是进直播间，星标在那一页被重新定义成「特别关注」，
长按打开的是标签面板——于是"清理二十个不看了的主播"要开二十个直播间再退出来。

### 为什么会这样

两个各自正确的决定叠出来的空洞：星标改成「特别关注」是对的（这一页每张卡都已关注，
一个只会移除的星标就是删按钮）；面板只为标签而写。没人回头问"那取关在哪"。

### 怎么修的

- `TagEditorSheet` 底部加一行：未确认态是 `取消关注`（error 色 TextButton），确认态换成
  `确认取消关注`（error 容器 Button）+ `保留关注`。**左对齐且两步都锚在同一位置**——第二下
  不该追着按钮跑。
- 取关走已有的 `UiAction.ToggleFollow`，页面不自己删任何东西：卡片因为 `followed` 不再包含它
  而消失，面板随后关闭。
- 面板高度 0.55 → 0.6：底下多了固定高的危险行与警告行，0.55 时 chip 区（面板本体）只剩两行。
- 说明文字加一句"取消关注会把主播从列表里移除……"，**作为独立 Text 节点**：原来那句被
  `FollowTagsTest` 逐字钉着，拼进去会让它红。

### 本轮验证

`FollowUnfollowTest` 四条，全部断言在 action 列表与面板/网格的真实状态上：

| 用例 | 断言 | 去掉改动会怎样 |
| --- | --- | --- |
| `the long-press panel offers unfollow and says what it costs` | 面板有「取消关注」与警告文案，且 `actions` 为空 | 找不到节点，红 |
| `the first tap only asks for confirmation` | 点击后 `filterIsInstance<ToggleFollow>()` 为空，且「确认取消关注」出现 | 做成一点就取关 → 第一条断言看到 1 条 → 红 |
| `the confirming tap unfollows ... exactly once` | 恰好一条 `ToggleFollow`、key 是被打开面板的那间、「标题 1」消失而「标题 2」还在 | 页面自己缓存列表靠隐藏卡片 → 红 |
| `backing out of the confirmation keeps the follow` | 「保留关注」后 0 条 action、按钮回到未确认态、`followed` 仍有该房间 | 红 |

---

## 第八十轮迭代：LIVE 角标按列表传；chip 选中色收回品牌红

### 缺陷是什么

1. **每张卡片都画 LIVE 角标**。首页/分区页/搜索结果列出的**全部**是在播房间——那正是平台
   列表的定义——于是每张卡在重复页面的前提。参考项目的首页一个都不画，只留人气。
2. **chip 选中态是青色**。M3 `FilterChip` 的选中容器取 `colorScheme.secondaryContainer`，
   而主题里那一对是青色；于是选中 chip 青、tab 指示条/LIVE 角标/关注星/底部导航红。

### 为什么会这样

- 角标是按"房间属性"写的（`isLive`），但"要不要显示"其实是**列表**的属性。
- `secondaryContainer` 被当成"调色板里的第二个色"填了青色，而它真正的消费者只有
  `FilterChip` —— 全仓 grep 过：源码里没有任何一处显式读它，底部导航的指示器是显式
  `primaryContainer`。

### 怎么修的

- `StreamerCard` / `StreamerSearchCard` 加 `showLiveBadge: Boolean = true`，首页与搜索传
  `false`，关注页不传（那是唯一混合在播/未开播的列表）。**「未开播」角标不动**：它说的是
  列表本身不携带的信息，哪个页面都该说。
- `Theme.kt` 的 `secondaryContainer` / `onSecondaryContainer` 改成 `primaryContainer` 同族
  （浅 `0xFFFFDDE3`/`0xFF41000D`，深 `0xFF8A0022`/`0xFFFFDDE3`）。`secondary` 本身不动，
  也不改任何 chip 调用点——一处主题改动，全仓 chip 同时回品牌色。

### 顺带修掉的一处验证盲区（两处，都是看图看出来的）

**① 播放页截图从来不是应用配色。** 三张设置面板套的是裸 `MaterialTheme`，`capture` 对
`Screen.Player` 更是直接 compose `PlayerContent`（`LiveHubTheme` 只在 `LiveHubRoot` 里套）。
结果是 12 张播放页产物里的「已关注」是灰紫、弹幕用户名是 Material 默认紫——"看起来有覆盖，
其实没有"。改成 `LiveHubTheme(mode = state.themeMode)` 并新增 `23d-player-dark`。

**② 深色那张第一版里房间标题几乎看不见。** `PlayerContent` 的 `Text` 不指定颜色时取
`LocalContentColor`，而它由外层 `Surface` 提供（应用里是 `LiveHubRoot` 那一层）。harness 只
套了主题没套 `Surface`，于是回落到黑色——浅色图里看不出来，深色图里就是一个"像是应用对比度
bug"的假象。补一层 `Surface(color = background)` 复制真实层级后，`23d` 才是可读的。

### 本轮验证

`CardInformationDensityTest` 追加三条：首页网格无 LIVE、关注页仍有 LIVE（证明是按场景传而不是
把功能删了）、搜索结果无 LIVE；前两条先断言卡片标题存在，免得"什么都没画"也算通过。

---

## 第八十一轮迭代：分享直播间链接

### 缺陷是什么

全仓没有任何分享路径（`ACTION_SEND` / `ClipData` 都 grep 不到）。一个聚合直播客户端，
看到好东西只能靠别人自己搜。

### 为什么会这样

自己能用之后没人回头做"给别人"。而链接其实不需要抓接口：`Platform.homePage` 早就在模型里，
房间 id 就是各平台直播页 URL 的路径末段。

### 怎么修的

- `internal fun shareUrl(room)` = `homePage + "/" + roomId`。抽成纯函数是因为 host/id 配错是
  静默错：链接看着像链接，收到的人打开是 404（抖音直播页在 `live.douyin.com`，
  `www.douyin.com/<id>` 是主站）。
- 操作行在「关注」右侧加「分享」药丸（复用 `PillButton`，顺手得到 48dp 目标与水波纹），发
  `ACTION_SEND` + `text/plain` 并套 `createChooser`：正文是「主播 正在直播：标题 + 链接」，
  subject 是标题（邮件/笔记才有标题）。`text/plain` 是因为正文是一句话加一个 URL，聊天/笔记/
  邮件都注册 text，`text/x-uri` 只到极少数。
- 缩略窗与全屏不画：控件在 `RoomActionRow` 内，而那一行本来就不在这两种形态里 compose。

### 本轮验证

`PlayerShareTest` 五条：四平台 URL 比**整串**（出错的一半是 host）、点击后
`nextStartedActivity` 是 `ACTION_CHOOSER` 且内层 `ACTION_SEND` / `text/plain` / 正文 / subject
全对、48dp、「缩略窗与全屏里没有分享」。

---

## 三条一起的验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error（Build & test job） |
| JVM 单元测试 | ✅ **804** 个用例（第八十轮 792 → 本轮 +12：4 取关 + 3 角标 + 5 分享），0 失败 |
| 仪器测试 | ✅ **50** 张截图（新增 `23d-player-dark`），逐张看过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `b38aa2d` 三个 job 全绿（四条提交一次推送） |

截图对照（以第七十八轮为基线）：**43 张变化/新增，7 张逐字节未变**。

| 分组 | 张数 | 为什么变 |
| --- | --- | --- |
| 首页（含平板/深色/迷你窗/空态/错误态） | 12 | 角标消失 + chip 选中色 |
| 搜索（四种状态 × 三个平台） | 11 | 同上（搜索行走的是 `StreamerSearchCard`） |
| 关注（含标签、面板、特别关注选择器） | 5 | chip 色 + `07e` 多了取消关注行 |
| 设置 | 2 | 主题/开关 chip 的选中色 |
| 播放页（含三张设置面板、竖屏、深色） | 13 | 分享药丸 + 首次以真实配色渲染 + 新增 `23d` |
| 未变 | 7 | 同步页三张、关注空态、设置关于/已登录、同步深色 |

### 没做到的

- **取关面板的面板高度是手算的**（0.55→0.6），320×640 上 chip 区只剩两三行；真机上大字号会
  更紧，需要一次 fontScale 的实测。
- **字号那一半没做**：`labelSmall` 10sp 偏小这件事仍在（审计清单第 4 条的另一半），它要动
  `Typography.kt` 与一批密度断言，适合单独一轮。
- **分享只做了"发出去"**：没有"复制链接"，也没有平台分享卡片（要各家 SDK，不做）。
- 三条改动仍然只在 CI 与截图里验证过，没有真机。

### 下一轮

`loop-runbook.md` 第五节现在剩：字号那一轮、播放历史/最近观看、后台刷新开关、自动同步；
媒体通知 + 前台服务仍要真机在环。播放历史与自动同步都要动 `MainViewModel`，不能再并行，
要分开排。


---

## 第八十二轮迭代：字号下限（labelSmall 11sp、bodySmall 13sp）

第二批并行三件事之一（另两件是第八十三、八十四轮）。提交：
`192f007`（82）、`0ab05d4`（83）、`4d7c131`（84），另有一条补两张截图的提交（`git log` 可见）。

### 缺陷是什么

`LiveHubTypography` 把 `labelSmall` 定成 **10sp**（M3 自己对这个 style 的下限是 11sp），
`bodySmall` 干脆没有覆盖、继承 M3 的 12sp。这两级不是装饰：卡片副信息（未开播 / 人气 /
分区角标）、同步页说明、以及**竖屏弹幕正文**都吃它们。320dp 上 10sp 中文是糊的。

### 为什么会这样

10sp 是"看起来能塞下更多卡片副信息"的选择，而 `bodySmall` 没被想起过——它一直在用默认值，
没人写下来就没人看见。参考项目的弹幕正文明显更大（约 16–17sp）。

### 怎么修的

- `labelSmall` 10sp/14sp → **11sp/16sp**：行盒跟着字号一起长。只改字号不动行盒会让 11sp 挤在
  14sp 的行里，更难看。
- 新增 `bodySmall = 13sp / 18sp`。弹幕列表读的还是 `bodySmall`，**没有在 `PlayerScreen` 里二次
  放大**——一处来源。
- `TypographyFloorTest` 三条把下限钉住（floor，不是等值：以后可以继续调大，回退才会红）：
  `labelSmall ≥ 11sp`、`bodySmall ≥ 13sp`、两者行盒 `≥ 16/18sp`。

### 顺手查清的一件事：密度测试量的不是应用的字阶

那批 320dp 密度测试（`HomeCategoryDensityTest`、`CardInformationDensityTest`、
`FollowTagsTest`、`PlayerChromeTest`、`DanmakuListOrderTest`）**没有一个装了 `LiveHubTheme`**：
多数连 `MaterialTheme` 都没包（沿用默认 `Typography()`），包了的也只是裸 M3。所以它们：

- 不会因为这次改动变红（同理，也不会因为任何字号改动变红）；
- **也保护不了这类改动**——它们量的是 M3 的 11/12sp，不是应用的 11/13sp。

这是继第八十轮"播放页截图不是应用配色"之后的第二处验证盲区，同一类：**fixture 没有复制真实
层级，产物/断言就只在测量它自己**。修法要单独一轮：把 fixture 包进 `LiveHubTheme`，然后按 CI
报出的实际 dp 重标阈值（`HomeCategoryDensityTest` 的 190f/220f/260f 首当其冲）。写进 runbook。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ **823** 个用例（本轮 +19：字号 3 + 历史 4 + 历史行 UI 4 + 缓存 8），0 失败 |
| 仪器测试 | ✅ **52** 张截图，逐张看过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `4d7c131` 三个 job 全绿（三件功能与补图在同一次推送里） |

字号变大后 45 张截图变化、5 张逐字节未变（`17b`/`17c` 全屏播放页与三张播放设置面板——它们
可见的文字都不吃这两级字号）。另外两张是本批新增（`09c`、`15c`），不是字号带来的。

---

## 第八十三轮迭代：最近看过（最近 12 个房间）

### 缺陷是什么

应用不记得任何"看过什么"。关注列表回答的是"我想长期跟谁"，"我刚才在看的那个"没有地方回答：
只能重新搜，或者回分区里翻。

### 为什么会这样

关注是唯一"有记录"的概念，而它从一开始就带着更强的语义（还要同步、还要墓碑）。"随手看一眼"
这件事没人替它建模。

### 怎么修的

- `UserSettings` 新增 `recentRooms: List<Streamer> = emptyList()`。**默认值是硬要求**：这条记录
  在旧设备里不存在，而 `decode` 读不出来的整条记录会回落成 `UserSettings()`——没有默认值等于
  让升级把这台机器的主题、关注、登录记录一起清掉。
- `addRecentRoom`：提到最前、按 `key` 去重、截断 **12**。截断是因为 `update` 每次重编码整条
  settings，而这是唯一随使用增长且无上限的字段。
- `MainViewModel.openRoom` 的**第一句**就记录：用户按下的是这间房；弱网下"解析失败"恰恰是大多
  数访问，而那些正是最想找回来的。
- 搜索页空闲态新增「最近看过」横条（120dp 卡、16:9 封面 + 主播名、整卡可点）。没有历史不画。
- 本机数据，`SyncScope` 一行未动。

### 我补的两处（原任务没做）

1. `RecentRoomsRowTest` 四条：条带出现在空闲态、点卡片发出**正确 key** 的 `OpenRoom`、
   没历史时连标题都不画、有结果时不压在结果上。
2. 截图 `09c-search-recent-rooms`。**在此之前这行 UI 零测试零截图**：`baseState()` 没有历史，
   所以它在任何产物里都不会出现——功能做了但没人看得见，正是第七十五轮的教训。

### 本轮验证

`PlayerHistoryTest` 四条：后开的在前、重开是"移动"不是新增（顺序断言）、上限 12 且挤掉最旧的、
**新建第二个 `AppContainer` + `MainViewModel` 仍在**（真的落盘了，不是内存缓存）。

---

## 第八十四轮迭代：图片缓存占用 + 清除

### 缺陷是什么

Coil 3 默认拿可用空间的 2% 做磁盘缓存，而应用既不显示它、也不提供清理入口。装机只会越用越大，
而设置页没有任何"存储"相关的东西。

### 怎么修的

- 设置页「弹幕屏蔽词」与「账号」之间新增「存储 → 图片缓存」：当前占用 + 「清除缓存」。
- 读不到时显示 **`—`** 而不是 `0 B`：`0 B` 是"读成功了且缓存是空的"，和"读失败"是两件事。
- 清理在 IO 上（要遍历磁盘目录），**清完重读再发 `ShowMessage`**——snackbar 不是乐观提示。
- `formatCacheSize` 用 `Locale.US`：默认 locale 在逗号小数点的语言里会把 `12.4 MB` 写成
  `12,4 MB`，看起来像十六倍大。
- Coil 的 5 个符号集中在两个私有 suspend 函数里（`readImageCacheBytes` / `clearImageCaches`），
  失败只 `Log.w` 并让卡片显示 `—`，绝不让设置页崩。

### 本轮验证

`CacheSettingsTest` 八条：格式化五个边界（`0 B` / `999 B` / `1.0 KB` 与 `1.5 KB` 的进位 /
`12.4 MB` / `3.0 GB`）、卡片可滚到、按钮实测 ≥48dp、点一次恰好一条 `ShowMessage`。

### 没做到的

- `heightIn(min = 48.dp)` 那行**没有被测试守住**（M3 的 `TextButton` 本来就有 48dp）：它是
  "CompositionLocal 关掉强制最小尺寸"时的下限，注释里已说明，不算被断言保护。
- 缓存读数在 Robolectric 下不参与断言（取决于测试环境），只有格式化函数与"点了会发消息"被测。
- 卡片没有"自动刷新"：占用只在进入设置页与清除后各读一次。

---

## 第二批一起的验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error（Build & test job） |
| JVM 单元测试 | ✅ **823** 个用例（+19），0 失败 |
| 仪器测试 | ✅ **52** 张截图（新增 `09c-search-recent-rooms`、`15c-settings-cache`），逐张看过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `4d7c131` 三个 job 全绿（三件功能与补图在同一次推送里） |

新增的两张图都是为了补"功能做了但没人看得见"：`09c` 是历史行（`baseState()` 没有历史，
不补就永远不出现），`15c` 是缓存卡（`15-settings` 停在屏蔽词卡里、`15b` 只拍到这卡的最后一行）。

### 下一轮

- **密度测试进主题**：把 320dp 那批 fixture 包进 `LiveHubTheme`，按 CI 报出的实测值重标阈值。
  这是"断言在量它自己"的第二处，值得单独一轮。
- 后台刷新开关（固定 30 分钟、无开关、无 Wi-Fi 限制）与自动同步：都要动 `MainViewModel`，
  顺序做，不能并行。
- 媒体通知 + 前台服务仍然要真机在环。


---

## 第八十五轮迭代：密度/位置断言改在应用主题下量

第三批并行两件事之一（另一件是第八十六轮）。提交：`2dd65d7`（85）、`043563f`（86）、
`57d4c73`（修 CI 首红）。

### 缺陷是什么

第八十二轮查出来的盲区：那批 320dp"密度/位置"测试**没有一个装了 `LiveHubTheme`**——9 个里
7 个连 `MaterialTheme` 都没包（沿用 Compose 默认 `Typography()`），2 个包的是裸 M3。于是它们
量的是 M3 的 `bodySmall` 12sp，而应用是 13sp：阈值描述的是 fixture，不是产品。字号改动既不会
让它们红，它们也拦不住字号改动。

### 怎么修的

- 9 个文件统一成 `setContent { LiveHubTheme { Box(size(...)) { Screen(...) } } }`（与
  `LiveHubRoot` 同形）：`HomeCategoryDensityTest`（两个 setContent 入口都套）、
  `CardInformationDensityTest`、`FollowTagsTest`、`PlayerChromeTest`、`DanmakuListOrderTest`、
  `LongListReachabilityTest`、`SyncDialogSpaceTest`、`FollowFilterReachabilityTest`、
  `AggregateCategoryChipTest`。
- 每个文件写一句"为什么进主题"的注释（位置只有在该字阶下才有意义）。
- **阈值一条没动、断言一条没删**（逐文件计数前后一致）。理由有几何依据：这两套字阶在
  `labelLarge`(14/20)、`titleMedium`(16/24)、`labelMedium`、`labelSmall`、`bodyMedium` 上
  逐字段相同，只有 `bodySmall`（12/16 → 13/18）会推进布局，而它只出现在
  `SyncDialogSpaceTest` 的对话框注释与 `DanmakuListOrderTest` 的弹幕行里。

### 本轮验证

CI 一次通过（这两处都没有被 13sp 顶破）：

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 836 个用例（+13，全部来自第八十六轮），0 失败 |
| 仪器测试 | ✅ 52 张截图 |
| Release assembly（R8） | ✅ |

### 留下的

- 同类盲区还剩三处（都是新加的测试，只断言存在性/顺序，不量位置）：
  `RecentRoomsRowTest`、`CacheSettingsTest`、`BackgroundRefreshTest` 仍用裸 `MaterialTheme`。
  它们不受字阶影响，收进主题是"统一"而不是"修缺陷"，留到下一次碰它们时顺手做。
- 深色的 `themeMode` 路径仍没有 JVM 覆盖（这 9 个都用默认参数）。

---

## 第八十六轮迭代：后台刷新开关 + 仅 Wi-Fi

### 缺陷是什么

`FollowRefreshWorker` 固定每 30 分钟把每个关注房间的状态拉一遍：**没有开关、没有 Wi-Fi 限制**。
100 个关注 = 每 30 分钟 100 个请求；移动数据下照跑；用户既不知道、也关不掉。设置页没有任何
后台相关的东西。

### 怎么修的

- `UserSettings` 加 `backgroundRefresh = true` / `refreshOnWifiOnly = false`。两个默认值都是
  硬要求——旧记录缺字段时 `decode` 会整条回落成 `UserSettings()`，默认写错等于让升级重置设置。
- 判据抽成 `shouldRefresh(backgroundRefresh, wifiOnly, onWifi: Boolean?)`：`onWifi = null`
  （无活动网络 / VPN 隧道 / 查询抛异常）**放行**。刷新本来就在所有网络上跑过，把"判断不出来"
  读成"不是 Wi-Fi"会静默关掉这些用户的功能——失败要开不要闭。
- `doWork()` 里两种拒绝都返回 **`Result.success()`**：用户关掉、或用户要 Wi-Fi 但在移动数据，
  等下去不会变成相反答案；`retry` 只会按 backoff 反复重问还费电，而且 WorkManager 把 retry
  记成失败，一次"故意的跳过"会显示成坏掉的任务。
- 设置页新卡「后台刷新」（在「存储」之前）：两个 Switch，第一行关掉时第二行 **disabled 而不是
  隐藏**（选择被记住，重新打开就生效）。副标题里的 "每 30 分钟" 直接读
  `FollowRefreshWorker.INTERVAL_MINUTES`，避免说的和排的不一样。
- 关掉时同时 `cancel` 已入队的任务：只写偏好会让开关看着是关的、任务却还在跑。
- `LiveHubApplication` 只在开启时 `schedule`：否则用户关掉后重启，任务又回来了——开关会以
  唯一要紧的方式失效（电池与唤醒）。失败一律 `runCatching` + 默认开，读不到设置不该拦住启动。

### 两处新约定（值得沿用）

1. **`testTag` 首次进入产品代码**（`BACKGROUND_REFRESH_SWITCH_TAG` / `WIFI_ONLY_SWITCH_TAG`）：
   标签文字与 Switch 是两个不同的语义节点，`onNodeWithText` 打不到控件，而"关掉第一行时第二行
   是否 disabled"只能问控件本身。常量 `internal`，测试复用同一个而不是复制字符串。
2. **`UserPreferences.appContext`（internal）**：`AppContainer` 的 `applicationContext` 是
   private 且无 accessor，而开关要传 context 给 `WorkManager`。否决了
   `LiveHubApplication.instance` 那种进程级静态——Robolectric 里每个测试都会继承上一个测试的
   Application。

### 本轮验证

`BackgroundRefreshTest` 13 条：`shouldRefresh` 真值表（含 null 放行）、旧记录解码后两个新字段
取默认且 `themeMode` 没被顺带重置、设置页两个 Switch 与 disabled / enabled 两态、
「后台刷新卡在存储卡之前」、ViewModel 写偏好并**新建 `AppContainer` 后仍为 false**（真的落盘）。

### CI 首红：错在测试，不在代码

第一次推送 `Build & test` 红在：

```
both background refresh switches are on the settings page
The component ... contains '每 30 分钟检查一次关注列表里谁开播了' is not displayed!
```

`performScrollToNode(标题)` 一看到标题就不再滚，副标题还在折叠线下；`assertIsDisplayed` 对
"被折叠线裁掉"的节点就是失败。改法是**滚到副标题本身再断言**（与标题同一行的 Switch 改成在
标题可见时先断言）。这条与第七十五/七十六轮那条教训同类：**断言什么就先滚到什么**。
`57d4c73` 全绿。

### 没做到的（agent 主动列出的三处未测）

- `doWork()` 里那道 gate、`schedule/cancel` 的调用、`LiveHubApplication` 的启动开关都没有
  端到端测试：`WorkerParameters` 是 `@RestrictTo`（用它会撞 lint `RestrictedApi`），而
  `work-testing`（`WorkManagerTestInitHelper`）不在依赖里。可测的接缝（`shouldRefresh`）已全部
  钉住，`doWork` 里只剩"查网络 + 一行 if + return"。
- `ConnectivityManager` 的查询依赖平台，只在真机上才有真实取值。
- 后台刷新的 **30 分钟真机上是否按预期跑**，仍然要真机验证。

### 下一轮

- **自动同步**（必须两台设备都停在同步页）是待办清单最后一条功能项；它和后台刷新一样要动
  `MainViewModel`，所以只能单独一轮。
- 媒体通知 + 前台服务仍然要真机在环。
- 顺带记一条测量口径的问题：本轮三张关注页截图（`07b`/`07c`/`07d`）比上一轮多了 1–10 字节，
  内容看不出差别——**这几张渲染不是逐字节稳定的**，以后拿"逐字节未变"当证据时要避开它们。


---

## 第八十七轮迭代：自动同步（最后一条功能项）

第四批并行两件事之一（另一件是第八十八轮）。提交：`f6e9c01`（87）、`3d283c3`（88）。

### 缺陷是什么

两台设备**必须同时停在「同步」页**才可能同步：`SyncController` 的局域网服务端只在那一页开着时
bind 端口（`navigate()` 里 start、离开时 stop）。于是"再加一台设备"这件事要么两边约好一起开，
要么就永远同步不上——第四十轮修完"同步很慢"之后，剩下的就是这个使用前提。

### 为什么会这样

服务端生命周期当初是按"电池与攻击面"这条理由定的（那条理由本身没错），但实现上等于把
**什么时候该跑**写死在了**页面导航**里。没有地方表达"应用在前台、有已配对的设备、那就该跑"。

### 怎么修的

- **生命周期**：服务端现在在「应用前台 + 至少一个已配对设备 + 自动同步开着」时运行
  （`autoSyncWanted()`）。`MainActivity.onStart/onStop` 挂到
  `viewModel.onAppForeground()/onAppBackground()`。停服务放在 PiP 早退**之前**：缩略图是有人
  在看的画面，而"没人在看的端口"没有同样的辩护理由。
- **离页不再是停服务的同义词**：`stopSyncServer()`（关服务 + 收回服务拥有的一切）与
  `leaveSyncScreen()`（收回**页面**拥有的东西：配对码 + 发现）拆成两件事，服务端生死交给策略。
  配对码仍然只能在同步页签发（`PairingWindow` 的语义不变），`SyncController` 因此只多了
  `cancelPairing()`——凭据该由展示它的页面收回，而不是由服务端的生死顺带决定。
- **安静的一次交换**：`onAppForeground()` 里若 `shouldAutoSync` 允许就跑一次 `syncNow(silent)`。
  `silent` 只影响 `message`（弹 snackbar 的那条通道）：`syncing` 标志、设备列表、交换日志都一样，
  因为本来就是同一次交换。用户没点任何东西，不该有 toast。
- **节流**：`shouldAutoSync(enabled, peerCount, nowMillis, lastAutoSyncAtMillis)` 纯函数，
  5 分钟。时钟倒退按"刚刚同步过"处理（fail-safe：漏一次只是手点一下，信坏时间戳可能变成循环）。
  时间戳只放内存：这是节流不是记录，重启后多跑一次无害。
- **开关**：`UserSettings.autoSync = true` + `UiState.autoSyncEnabled` + `UiAction.SetAutoSync`，
  同步页新卡「自动同步」+ 副标题。**改了行为就改说法**：`SyncController`、`navigate()`、测试类
  三处 KDoc 里"只在同步页跑"的旧结论全部改写。
- **配对前的攻击面为零**：没有已配对设备时前台也不开端口；配对本身仍然是同步页显式 start。

### 本轮验证

`AutoSyncTest` 新增 12 条：`shouldAutoSync` 真值表 5 条（关掉 / 没设备 / 4:59 内 /
本进程首次 / 正好 5:00）、端口开合 3 条（前台开后台关 / 没配对不开 / 开关起落）、
页面交互 2 条（同步页在开关关掉时仍然监听——配对需要它；回到前台时重新签发配对码）、
**安静那次真的跑了一次交换**（有对端地址但连不上，等 `syncing` 落回 false 后断言
`message == null` 且 `syncLog` 非空——两条一起才有意义）、端到端节流 1 条（证明时间戳真被打了，
纯函数测不到这半）。

`SyncServerLifecycleTest` 重写：`leaving the sync screen stops the server` 拆成"有配对→不停 /
无配对→停"，并在类注释里写明**这是本轮有意反转的旧结论**；另加"离页仍然作废配对码"。

### 没做到的

- **UI 层没有测试**：新卡没有 compose 测试，也没加 testTag。它落在同步页折叠线附近，要
  `performScrollToNode` 才看全——这也是它放在 `ScopeCard` **之后**的原因：`SyncScopesTest`
  断言 `ScopeCard` 必须被组合，而 `LazyColumn` 不组合屏外 item。代价是要滑一下才看得到。
- **没有真对端**：整条链路测到"跑了一次交换、失败在连不上"，没测成功合并（要第二台设备）。
  两台真机同时在前台的收敛只能人工验。
- **`onAppForeground` 里 `start()` 仍在主线程 bind `ServerSocket`**（同步页路径本来也这样，
  只是现在更频繁）。要干净得把它挪到 IO，但那会改变 `enterSyncScreen` 的同步语义
  （`isRunning` 立刻为真被测试依赖），超出本轮范围。
- 两个我（agent）自己定的行为都可撤回：① 回到前台且停在同步页时**重新签发**配对码（因为
  退到后台已经撤了码，不重签页面会显示"点刷新匹配码"）；副作用是切出去再回来会换码，
  正好在换码瞬间在另一台设备输码会失败。② 把开关打开**不会**立刻同步一次，只有下次进前台
  或点「立即同步」。

- **新卡没有专门的截图，两次尝试都白拍了**：scrollToText = "自动同步" 得到的图与 13-sync
  **逐字节相同**（那个标题本来就在折叠线上，performScrollToNode 认为它已可见、没有滚动）；
  换成下方的「我的设备」又得到与 13b **逐字节相同**的图（ScrollToIndex 把目标顶到视口顶端，
  页尾一点就夹到最大滚动量）。两次的产物都是重复帧，撤掉了。结论：这张卡在 14-sync-empty
  （无配对设备、页面更短）里本就是完整的，够用作证据；真要单拍需要 harness 支持"滚到某处而不是
  滚到某个节点"。### 测试成本

每条"有配对设备的前台"用例都会真跑一次交换、失败在 `PeerLocator` 的 3 秒预算上，
`AutoSyncTest` 5 条 + `SyncServerLifecycleTest` 1 条 ≈ CI 多 18 秒。两个类的 `@After` 会同步
清空**配对列表**并 `awaitWrites()`——`UserSettings` 的重置清不掉 `keyPeers`，不清就会让
`MainViewModelTest` 里"peers 为空"的断言变成顺序相关的 flaky。

---

## 第八十八轮迭代：最后三个渲染测试收进应用主题

第八十五轮收了 9 个，剩下三个是后来新增的：`RecentRoomsRowTest`（83）、`CacheSettingsTest`
（84）、`BackgroundRefreshTest`（86）。它们只断言存在性与顺序，不受字阶影响——所以这**不是
修缺陷，是把口径统一**：让"每个渲染测试都在应用主题下跑"成为全仓一致的规则，以后新加的位置
断言自然量在真实字阶上。

断言数前后一致（7 / 12 / 29），阈值与文案一字未动。

---

## 第四批一起的验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error（Build & test job） |
| JVM 单元测试 | ✅ **849** 个用例（+13：自动同步 12 + 生命周期反转 1），0 失败 |
| 仪器测试 | ✅ **52** 张截图（无新增；自动同步卡在 `14-sync-empty` 里完整可见），逐张看过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `3d283c3` 三个 job 全绿（87+88 一次推送） |

截图：7 张变化（`13-sync`、`13b-sync-log`、`14-sync-empty`、`23c-sync-dark` 是因为新卡；
`07b`/`07c`/`07d` 是第八十六轮记过的**逐字节不稳定**那三张，与本轮无关）。

### 剩下的

待办清单里**功能项已经清空**。剩下三类：

1. **真机验证**（最大的一块）：自动同步要两台设备同时前台、后台刷新的 30 分钟节奏、PiP 三条
   路径、小窗切换、音频焦点、四局域网配对、四平台弹幕、平板列数。
2. **媒体通知 + 前台服务**（要真机在环；开播提醒按用户要求搁置）。
3. 两处可选的小尾巴：同步页那张新卡没有 UI 测试（见第八十七轮"没做到的"）；
   `onAppForeground` 的 `start()` 还在主线程。


---

## 第八十九轮迭代：同步收尾（bind 出主线程 + 自动同步卡的 UI 测试）

### 缺陷是什么

第八十七轮留下的两处：`SyncController.start()` 在**主线程**同步 bind `ServerSocket`，而它现在
每次回前台都会调；同步页那张新的「自动同步」卡零测试。

### 怎么修的

- **`startAsync()`**：bind 在 `Dispatchers.IO`，**地址在同一次跳里读回**（端口可能是临时端口，
  出了那一跳就过时）。`startMutex` 串行化 bind；`stopGeneration` 在跳**之前**捕获、在发布前的
  临界区校验——"前台 start 紧接着退后台"不会复活一个没人持有的 listener，而是把新 socket 关掉。
- **`MainViewModel`**：单飞 job + `awaitSyncServer()` 表达"什么时候可以读地址"；
  `UiState.localAddress` 成为唯一可信来源；`autoSyncIfDue` 先等服务器起来再交换（否则自动那次会以
  "同步服务未启动"空跑，而它没有 snackbar 可以解释）。
- **同步版 `start()` 保留**：instrumented 的 `SyncOffMainThreadTest` 依赖"调完就真"的语义，注释
  写明它为什么还在，免得下一个人以为是漏改。
- **卡片 UI 测试**（`SyncAutoCardTest` 3 条）：加 `internal` testTag，断言卡片与副标题够得着且
  bounds 在 320×640 内、Switch 跟随 `autoSyncEnabled`、点一下发出 `SetAutoSync(false)`（反向发 true）。

`AutoSyncTest` 里 5 处"调完立刻读 `isRunning`"改成 `awaitCondition`，**断言一条没删**。

### 没做到的

- **"bind 真的不在主线程"没有测试**。Robolectric 不开 StrictMode，而"调用后立刻
  `isRunning == false`"本身是竞态的。正解是在 instrumented 的 `SyncOffMainThreadTest` 里加一条
  （在 `runOnMainSync` 里调 `onAppForeground()`，断言不抛 `NetworkOnMainThreadException`），
  但那个文件不在本轮写作用域里——留给下一轮或真机。
- `UiState.localAddress` 的时序没有断言（需要容忍"没有局域网接口"这一情形，CI 上不稳）。

---

## 第九十轮迭代：大字号可见性（harness 加 fontScale）

审计里一直挂着"fontScale 从没验证过"，而第八十二轮刚把字阶调大。**JVM 测试量不了这件事**
（Robolectric 字宽是桩：两字标签的内在宽度 2.5px），真实字体只存在于仪器测试，所以入口是截图。

- `capture()` 新增 `fontScale: Float = 1f`，用
  `CompositionLocalProvider(LocalDensity provides Density(density, fontScale))` **局部**覆盖——
  不改模拟器全局显示设置（第三十五轮：改了它会让 38 张竖屏渲染全变）。
- **1f 时不提供任何 local**，所以既有 52 张图逐字节不变——这一条当轮就验证了：r90 与 r88 相比，
  52 张里只有 3 张变，而它们是第八十六轮记过的"逐字节不稳定"那三张（差 1–10 字节）。
- 四张 1.5×：`24-home`、`25-search`、`26-follow`、`27-settings`。1.5 是系统辅助功能里 stock UI
  的 large 档。

### 当轮就抓到两个缺陷

1. **`25-search-large-font` 直接让 instrumented job 红了**：
   `IllegalArgumentException: performMeasureAndLayout called during measure layout`。根因是第七十八
   轮写的平台行自动滚动——`snapshotFlow{layoutInfo}` 会在**产出快照的那次布局里**恢复，
   `scrollToItem` 于是请求"在测量中再测量"。**为什么现在才炸**：1.0× 下被选中的 chip 大多已在屏内，
   滚动是空操作；1.5× 下第五个 chip 才真的在屏外。也就是说**真机大字用户点开搜索页会崩**。
2. **`24-home-large-font` 里四个平台 tab 每个只剩一个字**（斗 / 虎 / 抖 / B）——第七十八轮同一个
   截断在放大字号后重现（那次是四个字的「哔哩哔哩」，这次是两个字的短名）。

---

## 第九十一轮迭代：修大字号下的两处（崩溃 + 截断）

### 崩溃：自动滚动不能在布局里请求测量

改成 `withFrameNanos { }` 之后再读 `layoutInfo`——帧回调跑在组合与测量之前，之后的
`scrollToItem` 是合法的测量请求。注释里写了这条因果，免得以后有人"优化"掉那一帧。
修完 `25-search-large-font` 通过，同时 `the restored platform is scrolled into view`（第七十八轮
那条 JVM 用例）仍然绿——滚动照旧发生，只是晚一帧。

### 截断：tab 标签用 `autoSize`

两个汉字在 24sp（1.5× 下的 `titleMedium`）要 48dp，而每个 tab 的内容宽度只有约 34dp。
改成 `autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 标题字阶)`：**放不下就缩，
缩到放得下为止**，下限是应用里最小的一级字号。取舍写在代码里：导航标签切掉一半比小一号难用得多。
修完 `24-home-large-font` 四个标签完整可读。

### 再看两处静态排查里最可疑的

- **`28-player-large-font`（操作行 关注/分享/弹幕）**：静态排查算出"距溢出约 24dp"，**实测没溢出**。
  标题按预期折两行、弹幕行正常。这条预测是错的，记下来。
- **`29-follow-special-large-font`（特别关注头像行）**：名字被省略号截成「一条…」「旭旭…」。
  这是全仓唯一一处"固定槽位里的名字"（头像 56dp、整行 86dp，1.5× 下文字行 24dp 正好顶格）。
  **接受**，理由：这一行是快捷入口，头像才是标识，名字只是辅助；要看全名可以点首页的「添加」
  打开选择面板（那里是全宽行）。若哪天要改，办法是给名字两行而不是加宽槽位。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ **852** 个用例（+3，全部来自第八十九轮的卡片 UI 测试），0 失败 |
| 仪器测试 | ✅ **58** 张截图（52 → +4 张 1.5× → +2 张），逐张看过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `d5987ac` 三个 job 全绿 |

### 留下的

- **1.0× 的 52 张图里，只有那三张"逐字节不稳定"的在变**，其余 49 张在 harness 改造后逐字节不变——
  `capture()` 的改动是安全的。
- 大字号只覆盖了 6 个屏幕（4 + 玩家 + 特别关注行），**弹幕列表、标签编辑面板、同步页、搜索空态**
  还没在 1.5× 下拍过；`fontScale` 参数已经就位，以后加一行即可。
- 2.0×（系统最大档）没拍。静态排查认为 `PrimaryTabRow` 的 48dp 与底部导航的 80dp 会在 2.0×
  顶满，但没有图。


---

## 第九十二轮迭代：同步加固（主线程调用 + 地址一致性）

第八十九轮把 bind 挪到 IO，并自己点名"线程归属没有测试"。这一轮补那一层，以及一条地址时序断言。

- **instrumented**（`SyncOffMainThreadTest`）：先 `stop()`（承重的一步——`setUp` 已经起了一个服务端，
  不先停的话 `startAsync` 会 early-return 返回旧地址，什么都证明不了），再从主线程调
  `startAsync()`，断言没抛异常、`isRunning` 为真、返回地址非空。
  **边界写进 KDoc**：Android 的主线程网络守卫覆盖 `connect`/`accept`，**未必覆盖 `ServerSocket.bind`**，
  所以这条绿了只证明"从主线程调用它、它成功了"；它**不是**线程归属的回归网（把 `withContext` 删掉
  这条照样绿）。线程归属仍只由结构保证。
- **JVM**（`AutoSyncTest`）：有配对设备 + 前台之后，先等 `isRunning`，再等
  `state.localAddress == controller.serverAddress.orEmpty()`。第二个等待不是放松断言：`startAsync`
  在 IO 跳里发布服务端、ViewModel 在**续体**里才写 state，中间隔着一次 dispatch；末尾仍是严格相等。

---

## 第九十三轮迭代：大字号续拍（首张 2.0×）

补四张：`30-search-idle-large-font`（带「最近看过」）、`31-sync-large-font`、
`32-follow-tag-editor-large-font`（用 `longClickText` 打开面板）、`33-home-huge-font`（**2.0×**）。

四张里三张都有东西：

1. **`31-sync`（1.5×）：同步动作行塌了** ——「关联设备」标签竖排成一字一行、刷新图标整个消失。
2. **`32-follow-tag-editor`（1.5×）：面板塌了** —— 固定 0.6 屏高的面板，头部两段说明在 1.5× 下
   变成 6 行，把 chip 列表压到 0 高度、把「取消关注」挤出面板——第七十九轮那个取关入口在大字号
   下不可达。
3. **`33-home-huge-font`（2.0×）：平台 tab 又只剩一个字**（斗/虎/抖/B）。第九十一轮的
   `autoSize` 下限是 11sp，2.0× 下就是 22dp 一个字，两个仍要 44dp 而 tab 只有约 36dp。
   **本轮接受**：四个字缩写成一个字仍能认出是哪个平台，且这是系统滑杆顶格。真要修得让 tab 行
   可滚（改设计），记在待办里。
4. `30-search-idle`（1.5×）没问题；卡片名字 7 个字以内不截断（`douyinRooms` 前四间最多 5 个字）。

---

## 第九十四轮迭代：同步动作行改 FlowRow

截图里那个塌掉的行追下去，发现**不只是大字号**：裸 `Row` + 三个定宽子项，按 Material token 约需
332dp，而 320dp 的渲染宽度减掉 `LazyColumn` 边距只剩 288dp —— **1.0× 就已经超 44dp**。
复核 `13-sync`：刷新图标从头到尾**不在屏上**，只是没人注意到（那个按钮一直点不到）。

改成 `FlowRow`：放不下就换行，每个动作保住自己的宽度与 48dp 目标。注释否决了两个替代方案——
横向滚动（动作被推到屏外 = 找不到）、缩字（正是"用户调大字号"的反面）。
新增两条 compose 测试（1.0× 与 1.5× 各一）：按钮在屏、标签用未合并树取文本节点比高度（竖排时
是四行高）、刷新按钮 ≥ **40dp**（`IconButton` 的 state layer；被压扁时正好是它变成 4dp）且点击
发出 `RefreshPeers`。

---

## 第九十五轮迭代：标签面板三段式

改成"固定标题行 / 可滚中段 / 固定底部"：中段装 chips 与两段说明，底部装「新标签」输入行与
「取消关注」行——**能滚的是说明与标签，不能滚的是输入与取关**（需要滚才能发现的危险按钮，比
需要滚才能翻的标签列表更糟）。chips 从 `LazyColumn` 换成可滚 `Column` 里的 `FlowRow`（可滚容器
里给不定高子项会抛）；面板 0.6f → 0.7f，注释给的是算式而不是感觉。

重拍之后发现**chips 仍不在首屏**（两段说明占满了中段），于是把 chips 挪到说明**之前**：面板存在
的理由是标签，说明是参考资料，该排在可选阅读的位置。1.0× 下两者都还在首屏，只是顺序变了。

四条取关测试一个字没改（都落在固定段）；另加一条「chips 在面板首屏」的断言——它在改动前也是
绿的，钉的是"以后别再加第三段说明把它顶下去"，真正的证据是重拍的那张图。

---

## 这一批的验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ **856** 个用例（+4：卡片行 2 + 面板 chips 1 + 地址一致性 1），0 失败 |
| 仪器测试 | ✅ **62** 张截图（+4 张：30/31/32/33），逐张看过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `9ca5d65` 三个 job 全绿 |

### 值得单独记的三件事

1. **大字号这条路线的产出比预期高**：三个真缺陷（搜索页崩溃、同步动作行在 1.0× 下就点不到刷新、
   标签面板在大字号下丢掉取关入口），全部是"读代码看不出来、只有渲染才知道"的类型。
2. **1.0× 也可能藏着缺陷**：同步动作行的溢出在 1.0× 就存在（44dp），一直没人发现，因为那行看起来
   "就是两个按钮"。这是"用 1.5× 拍图"倒过来修好了 1.0×。
3. **`autoSize` 有下限，2.0× 顶不住**：首页 tab 在 2.0× 仍会被切成一个字。接受（仍可辨认），
   真正的修法是让 tab 行可滚——那是设计改动，记在待办。

### 待办（这一批之后）

- 2.0× 下首页 tab 切成一个字：接受还是改成可滚 tab 行，未定。
- `SyncScreen` 的 2.0× 没拍；`FollowScreen` 面板确认态那一行（`确认取消关注` + `保留关注`）在
  2.0× 会溢出（agent 的算术，没拍图）。
- 真机清单不变（自动同步两台设备、后台刷新节奏、PiP、小窗、音频焦点、局域网配对、四平台弹幕）。


---

## 第九十六～九十七轮迭代：视觉一轮（卡片、区块标题、同步页层级）

用户提的是"页面要简洁好看一点、要有设计感一点"。这一轮挑的是三处**结构**上的问题，不是调色：

### 缺陷是什么

1. **卡片不是卡片。** 设置与同步两页的 `Card` 用的是 Material 的 filled Card，而它会去读
   `surfaceContainerHighest` —— 我们的 `ColorScheme` **从来没定义过这个 token**，于是回落到 M3
   基线 `#E6E0E9`：一个不属于任何品牌色的紫灰，并且与页面背景只差一档。结果是一列卡片看起来
   像"一张平铺的纸 + 浮在上面的字"。
2. **区块标题比它引出的卡片标题还小。** 设置页的「外观 / 弹幕 / 弹幕屏蔽词」是 `titleSmall`，
   而卡片里的「主题 / 显示弹幕」是 `titleMedium`：一个页面的目录比条目更轻，读起来像目录是条目
   的脚注。
3. **同步页三个按钮同权，还摆不平。** 立即同步（唯一会改数据的动作）、关联设备（设置）、刷新
   （杂务）排成一行；上一轮改成 `FlowRow` 之后不再挤坏，但留下了"48dp 图标单独一行"的孤儿。

### 怎么修的

- **两个容器 token 定成卡片底色**：`surfaceContainerLow`（`ElevatedCard` / `ModalBottomSheet`）与
  `surfaceContainerHighest`（filled `Card`）在浅色下都是纯白、深色下都沿 `surface` 抬一档。
  页面是冷白、卡片是白，卡片于是"坐在"页面上——和首页的房间卡片（`surface` over `background`）
  是同一套关系。**一处主题改动，全仓 Card 一起生效**。
- **抽出共用 `SectionHeader`**：12sp、`letterSpacing 0.8sp`、次要色、上 12 下 8。它故意比卡片标题
  更轻——眼睛先落在卡片标题上，只用 eyebrow 划组。设置与同步都改用它（这两页原本各写了一份，
  一个 `titleSmall` 一个 `titleMedium`，同样的活两种样子）。
- **同步页改成主次分明**：立即同步占满宽度（唯一的主操作），关联设备 `weight(1f)` 与刷新图标
  共享下一行。行内不再有"能被压到 0"的定宽子项，1.5× 下仍然是两行。

### 顺带修的一处连带

改主按钮为整宽之后，`SyncDialogSpaceTest` 的横屏用例红了：在 640×360 的窗口里，那个按钮被推到
折叠线下——节点被裁，`performClick` 注入的坐标落在窗口外，于是对话框没打开，失败显示成"找不到
dialog"而不是"点错了地方"。改成先 `performScrollToNode` 再点（这个文件量的是对话框几何，不是
按钮位置）。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ **856** 个用例，0 失败 |
| 仪器测试 | ✅ **62** 张截图；本轮改动只影响设置/同步两页共 11 张（含深色两张），首页/搜索/关注/播放逐字节不变 |
| Release assembly（R8） | ✅ |
| CI | ✅ `21a5f88` 三个 job 全绿 |

### 没做的 / 下一步（需要拍板的设计题）

- **首页头部还是两行一模一样的 chip**（分组「全部/网游/手游/娱乐」+ 分区「全部直播/英雄联盟/…」）。
  两行长得一样，看不出层级。方向是：分组改成"文字 + 下划线"的 tab（无填充底色），分区保留 chip。
  代价是分组行要从 32dp 变成 48dp（触控目标下限），头部高 +16dp——这正是第二十二轮花力气压下去
  的东西，所以需要先定"层级优先还是密度优先"。密度测试的三条阈值（190/220/260）有约 30dp 余量，
  大概率仍绿，但这是要用 CI 的实测值确认的。
- 卡片没有阴影（纯白平铺）。加 1dp 阴影会更"立"，但也会让列表看起来更碎；这一轮选择不加。
- 首页卡片的封面仍然有 LIVE/人气/分区三个角标（第八十轮去掉了 LIVE 的重复显示，人气与分区还在）。


---

## 第九十八轮迭代：下滑收起分区、上滑显示（附一次性能事故）

用户要求"页面简洁一点，下滑隐藏分区、上滑显示，其他也优化一下"。

### 做了什么

- **首页头部随滚动折叠**：只折分类树（分组行 + 分区行 + 第三级），**保留平台 tab**——切平台是顶层
  导航，不该跟着滚走。分包用 `AnimatedVisibility`（expand/shrink + fade，160ms）。
- **首页卡片不再画分区角标**：那是用户刚点过的那个 chip，一张截图里同样的信息出现两次。封面只剩
  人气与星标。关注页保留（那页没有分区 chip），搜索页本来就不画。新增 `showCategoryBadge` 参数。
- 截图 `01d-home-header-collapsed`：滚到第三行再拍，证明折叠后的样子。

### 事故：第一版实现让 instrumented 从 4 分钟变成 18 分钟

第一版用 `snapshotFlow { gridState.firstVisibleItemIndex to firstVisibleItemScrollOffset }` 判断
滚动方向。**这个量正是折叠自己会改变的东西**——收起头部让网格变高，高度变化又动到这两个数字，
判断依据和副作用互为因果。表现不是断言失败，而是整个仪器测试套件慢 4–5 倍，最后被时限砍掉。

**排查过程值得记下**：

1. 我先看到日志里一串 `Failed to find ColorBuffer`，又拉了一轮**绿的**日志对比（里面也有 16 条），
   断定"这是模拟器噪音、模拟器崩了"。**这个结论是错的。**
2. 真正定案的是**对照实验**：把上一个已知快的提交 `f2de3c3` 拉成一条分支，
   `workflow_dispatch` 在同一时间窗跑同一套 instrumented。结果：

   | 提交 | 折叠实现 | instrumented |
   | --- | --- | --- |
   | `f2de3c3` | 无此功能 | **4.0 min ✅** |
   | `75a403b` | `snapshotFlow` 读滚动位置 | **18.2 min ❌** |
   | `609fc78` | `NestedScrollConnection` 读手势增量 | **7.5 min ✅** |

3. 修法：`NestedScrollConnection.onPreScroll` 拿 `available.y`——一次拖动只会调用几次，而且它是
   **输入**，不是布局的结果，无法反向喂养自己。纯函数换成
   `categoriesVisibleAfterDrag(visible, deltaY, scrolledAway)`，6px 阈值低于任何机型的 touch slop。

### 这一轮学到的（已写进 runbook）

- **不要在"读布局"的地方写回布局**：任何"根据 X 决定要不要改变 X 的成因"的写法，在 Compose 里
  都是一个反馈环。手势增量、点击事件这类外部输入才是安全的判断依据。
- **归因于基础设施之前先做对照实验**：同一时刻、同一配置、只差一个变量的两次运行，比任何日志
  推理都硬。这次我差点把锅甩给 runner。
- 连带地，CI 也补了两道时限（见第九十七轮的 CI 改动后一轮）：instrumented job 25 分钟、套件本身
  900 秒封顶，超时会明确打印"这大概率是 runner flake"，而不是无声地挂一小时。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ **864** 个用例（新增折叠决策表 5 条、卡片分区 2 条，其余为前几轮累积），0 失败 |
| 仪器测试 | ✅ **63** 张截图（+`01d`），instrumented 7.5 分钟 |
| Release assembly（R8） | ✅ |
| CI | ✅ `609fc78` 三个 job 全绿 |

### 留下的

- `01-home` 与改动前**逐字节相同**：截图 fixture 的房间没有 `categoryName`，所以"首页不画分区角标"
  在这张图上看不出来（`CardInformationDensityTest` 用带分区的 fixture 钉住了它）。
- 折叠只在首页做了。关注页头部同样高（头像行 + 两行 chip），是下一个可以套用的地方。
- 用户提的"其他也优化"这条线上，还有两处没动：首页卡片封面的三个人气/分区角标是否继续简化、
  以及底部导航是否要更"安静"（现在是白底 + 分隔线）。


---

## 第九十九～一百轮迭代：颜色与芯片（用户："颜色、设计还是有问题"）

### 缺陷是什么

1. **底色带紫调。** `#F6F5F8` 页面、`#EDEAF1` 芯片底、`#E2DEE8` 边框——每一屏都有一层淡紫。
   配一个高饱和的品牌粉时这是双重伤害：粉色本该是屏幕上唯一饱和的东西，而到处"第二弱的紫"
   让整体读成"一个偏紫的主题"而不是"中性画布上的粉色强调"。
2. **占位封面是四个不相关的高饱和色**（深青、紫→玫瑰、青→绿、紫→粉）。网格里任意两张都可能
   撞在一起，一屏读成"一袋颜色"，品牌粉淹在里面。
3. **同一种控件有两种长相**：首页分组行选中是粉色药丸，分区行选中是粉色**+对勾**，未选中两边
   都描边。一屏十几到几十个描边药丸是"页面显得乱"的主要来源；两行同一棵树用两种语言，让两个
   层级看起来像两种控件。

### 怎么修的

- **灰改成逐字节中性**（R=G=B），层次只靠 1–3 点明度差 + 纯白卡片。品牌粉于是成为唯一彩色。
- **占位封面收成同族四色**（灰玫瑰 / 板岩蓝 / 暗梅 / 灰绿），明度与彩度接近：网格看起来是
  "一幅构图"，粉色角标压在上面仍然最响。
- **全仓一套 chip**：抽出 `LiveHubFilterChip`（填充 `surfaceVariant`、**无 border**、选中
  `primaryContainer`），17 处调用点全部换上；分区行的对勾删掉——填充+色相变化本身已经说清
  选中状态，图标是多余的第三人。

### 一处自己造的编译错（值得记）

用 PowerShell 给 import 去重时踩了 `@{}` **键大小写不敏感**的坑：
`import androidx.compose.ui.unit.Dp` 与 `...unit.dp` 被当成同一个键，先出现的 `Dp` 留下、`dp`
被丢掉，于是整列 `Unresolved reference dp`。跨大小写去重要用区分大小写的集合（`-ccontains`）。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ **864** 个用例，0 失败（改色不涉及断言：确认过全仓测试没有锁色值） |
| 仪器测试 | ✅ **63** 张截图全部重拍，逐张看过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `aef37be` 三个 job 全绿 |

### 留下的

- 关注页头部仍高（头像行 + 一行 chip），可以套用首页那套折叠。
- 设置页「添加屏蔽词」的输入框仍是最响的元素（`OutlinedTextField` 的描边）；可换填充式。
- 深色模式只做了同样的中性化，没有单独推敲（`23-home-dark` / `23b-settings-dark` 已重拍）。


---

## 第一百零二轮迭代：折叠抽成组件、关注页复用（用户："能用已有组件的尽量用"）

上一轮的折叠是写在 `HomeScreen` 里的。关注页的头部更高（标题 + 搜索框 + 特别关注头像行 + 两行
chip），同样该折——但不能抄第二份。

### 做了什么

- **`components/CollapsibleHeader.kt`**：`CollapsibleHeaderState`（一个布尔 + 一个
  `NestedScrollConnection`）、`rememberCollapsibleHeaderState(hasScrolled)`、
  `CollapsibleHeader(state){ ... }`、`Modifier.collapsibleHeaderScroll(state)`，以及纯函数
  `headerVisibleAfterDrag` 与它的 5 条决策表用例（`components/CollapsibleHeaderTest`）。
- **首页**改成用组件（行为不变，"什么算滚动过"的 lambda 传进去）。
- **关注页**：`rememberLazyGridState` 从 `FollowGrid` 提到页面级（头部要问"列表动过没有"），
  头部整体包进 `CollapsibleHeader`。
- **chip 语言统一**（上一轮）之后，这一轮没有再动视觉，只复用了已有组件。

### 顺带修的两处测试写法

1. **锚点不能拿 fixture 当锚点**：关注页的折叠用例原本断言「全部」chip，可关注页显示哪些 chip
   取决于列表内容（全是同一平台时平台行本来就不画）。改用只属于头部的「正在直播」副标题。
2. **半露的卡片不能当手势起点**：底部那张卡的圆心通常落在窗口外，注入的触摸点无效，失败会
   显示成"头部没回来"。展开手势改成从窗口中心往下拖。

### 截图 harness 的一个真缺口

`scrollToText` 走的是列表的**语义动作**（`scrollToItem`），**不产生嵌套滚动事件**——所以"靠滚动
折叠头部"的页面在语义滚动下什么都不折。`01d` 上一轮能折纯属运气（语义滚动先在 chip 行上试、
再落到网格上的副作用），`07f` 第一次拍就直接暴露了。

新增 `capture(swipeUpCount = n)`：从窗口中心往上真拖，手势与折叠动画期间放开时钟、之后冻结。
`01d` 与 `07f` 都改用它，两张图从此各只说明一件事。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ **866** 个用例（折叠决策表 5 + 两屏各两条手势用例），0 失败 |
| 仪器测试 | ✅ **64** 张截图（+`07f-follow-header-collapsed`） |
| Release assembly（R8） | ✅ |
| CI | ✅ `ce1306b` 三个 job 全绿 |

### 留下的

- 设置页「添加屏蔽词」的输入框仍是全页最响的元素（`OutlinedTextField` 描边）。
- 深色模式没有单独推敲。
- 播放页的清晰度/弹幕面板里还有 8 处 chip，现在也走同一个组件了，但没有专门的截图覆盖它们
  在大字号下的样子。

---

## 第一百零三轮迭代：官方组件收口（用户：「尽量使用官方组件，别自己写」）

上一轮把折叠头部抽成组件后，用户给了这一轮的题目：新应用应该 Compose-first、用
`androidx.compose.material3`，把动态色彩、色调表面、弹簧动效这些 MD3 特性用起来，
**尽量用官方组件，别自己写**。所以这一轮不是找功能 bug，而是把「我们自己写的、材料里
其实已经有了」的控件换回官方实现，并把主题系统缺的那两块补上。

### 缺陷是什么

1. **播放页有七个自造控件。** `PillButton`（`Box` + `clickable` 包一个 `Surface`）、
   `ControlFab`、`PictureButton`、全屏栏的返回与关注、弹幕的「开/关」两个 chip。三类后果：
   `Modifier.clickable` 不带 `Role.Button`（读屏只说"可双击"，不说"按钮"）；全屏关注星
   无论是否已关注都描述成「关注」（读屏会劝你关注一个已经关注的房间，而同一页的竖屏
   顶栏一直是对的）；同一个「显示弹幕」在设置页是 `Switch`、在播放页是两个 chip。
2. **设置页与同步页的「标题 + 说明 + 控件」行是手搭的 `Row`。** 六处复制同一套
   16dp padding + `Column` + `labelSmall` 算术，行高、内边距、字阶各自为政。
3. **关注页两处 a11y 缺陷。** 「选择特别关注」的选中态只有一个 18dp 对勾
   （`contentDescription = null`），读屏听不出哪些已选；特别关注头像的点击是裸
   `pointerInput`，读屏与开关访问**没有任何动作可触发**（既不能打开也不能上移下移）。
4. **主题只下发了 `ColorScheme` 与 `Typography`，没有 `Shapes`。** `MaterialTheme` 的第三个
   系统是空的，圆角散在 17 处字面量里；**Material You 只是一个不存在的开关**——第 99 轮把
   `dynamicColor` 字段删了，理由正是"它没接到主题上"。
5. **同步记录的成功/失败只靠颜色。** `↑`/`↓` 是 `Text`，失败是红 tint，读屏读不出失败。
6. 顺带：**清除缓存连点会清两次、发两条 snackbar**，中间没有任何"进行中"反馈。

### 怎么修的

- **播放页**：五个 pill 落到一个 `Button`（20dp 圆角 + `buttonColors` + `contentPadding`
  保留原视觉）；`ControlFab`/`PictureButton`/全屏栏返回 → `IconButton`（包住原来的
  38dp / 34dp 圆盘与白图标，像素基本不变）；全屏关注星 → `IconToggleButton`（描述随状态变
  关注 / 取消关注，选中态有了）；弹幕开/关 → 一个 `Switch`，与设置页同一个控件。
- **设置 / 同步**：卡片里的行改 `ListItem`，容器色显式透明
  （`ListItem` 自己填 `surface`，而 filled `Card` 是 `surfaceContainerHighest`——品牌配色下
  这两个 token 恰好同色、动态配色下不同，不覆盖就会在卡片里再画一层矩形）。说明文字仍用
  `labelSmall`：字阶是第 82 轮钉死的，这一轮**只换结构不换字阶**，截图因此只差行高与内边距。
  屏蔽词输入 → 填充式 `TextField`（第 99 轮记过描边是全页最响的元素）。
- **关注页**：选择行 → `ListItem` + `Modifier.toggleable(Role.Checkbox)` + 只读
  `Checkbox`（行拥有状态、勾选框只显示，读屏能听到已选中）；头像的同一节点补
  `role = Role.Button`、`onClick("打开直播间")`、`customActions` 上移/下移（复用拖动用的
  `onReorder`，只有真能移动的方向才给，不新造行为）。
- **主题**：新增 `LiveHubShapes`（6 / 10 / 12 / 20 / 28dp）交给 `MaterialTheme`；新增
  `dynamicColor`（默认关）：`dynamicLightColorScheme` / `dynamicDarkColorScheme`，
  Android 12 起可用，设置页开关 + 持久化，品牌配色仍是默认。SDK 判断写在分支里而不是藏在
  helper 后面——**lint 只认字面量比较**，藏在 helper 里会 `NewApi` 打红 `:app:lintDebug`。
- **同步记录**：箭头图标带 `contentDescription`，失败追加「，失败」——方向本来就在行文本里，
  只有失败是读屏拿不到的。
- **清除缓存**：`clearing` 守卫 + 按钮位置换 `CircularProgressIndicator`、`enabled = false`。

### 一处只有 CI 才能发现的错

本地没有编译器，第一次推送只报一处：`SemanticsProperties.CustomActions` 不存在。
compose-ui 1.12.1 把这个键放在 **`SemanticsActions`**（`AccessibilityKey`，merge policy 把
父子列表拼起来），`SemanticsProperties` 里只有 `Role` / `ToggleableState` 之类。改成
`config.getOrNull(SemanticsActions.CustomActions)`（键缺失时给空列表而不是抛异常）后全绿。
**这一轮的价值有一半来自这里**：`ListItem` 的合并语义、`expectValue(Role, …)`、
动态配色的资源读取、`Button`/`IconToggleButton` 的重载全都一次编译通过，说明"按 1.4.0
源码逐个核参数"这套做法是可靠的。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error（`TouchTargetSizeCheck` 仍是 unknown issue id 的旧告警，与本轮无关） |
| JVM 单元测试 | ✅ **887** 个用例，0 失败（866 → +21：主题 3、动态取色 3、播放控件 6、同步行 4、关注语义 4、ViewModel 1） |
| 仪器测试 | ✅ **64** 张截图全部重拍；**44 张有变化、20 张逐字节未变** |
| Release assembly（R8） | ✅ |
| CI | ✅ `762c4f7` 三个 job 全绿 |

截图逐张看过的结论：

- **播放页 13 张**：pill 由 34dp 变 40dp（M3 `Button` 的最小高度）、全屏星标 22→24dp、
  设置面板里弹幕由两个 chip 变一个开关。没有裁切、没有位置错位。
- **设置/同步 8 张**：卡片变成 M3 列表（行高 72dp、16dp 内边距、行间分隔线），
  动态取色行出现在外观卡底部，大字号（`27`）下说明文字折成三行而开关仍在行内。
- **关注 6 张**：选择面板的行变成 56dp 的 `ListItem` + 复选框，选中项红色标题 + 勾选；
  1.5× 下（`29`，非面板）头像与 chip 未变形。
- **搜索 12 张 + 大字号 2 张**：这批不是本轮的控件改动，而是 `Shapes` 生效后
  `AssistChip` 的圆角 8→10dp、输入框 4→6dp。**这是有意让主题接管形状的可见代价**，
  逐张确认只是圆角变化、没有布局位移。
- 首页/分类/卡片网格 20 张逐字节未变，证明 `shapes.medium` 保持 12dp、卡片没有被这一轮碰到。

### 留下的（按价值排，下轮可直接开工）

1. **播放页横屏设置抽屉退不出**（真缺陷，本轮没动）：`PlayerSettingsDrawer` 是手搭的
   scrim + `Surface`，系统返回键关不掉它——`BackHandler` 只在
   `fullscreen && !compact && !isLandscape` 时启用，而抽屉只在 `isLandscape` 时出现；
   scrim 也没有 dismiss 语义。改成 `ModalNavigationDrawer` + `ModalDrawerSheet` 能一次解决
   三条，代价是宽度/形状默认值与现在的 42% / 320dp 不同，且没有截图基线。
2. **`StreamerCard` 的 1dp 阴影画不出来**：`clip(CardShape)` 在 `Surface` 外面，阴影被裁掉。
   官方 `Card(onClick = …)` 能修，但 `Card` 没有 `onLongClick`，关注页的长按需要一个分支，
   且会动 20+ 张截图——单独立项。
3. **`StreamerCard` 的关注星**仍是 `IconButton` + 条件图标，可以换成 `IconToggleButton`
   （与全屏栏那次同样的收益），低风险，只是不在本轮四个文件里。
4. **搜索页没有用官方 `SearchBar`**：现在是 `OutlinedTextField` + chip 行。换成
   `DockedSearchBar` 是一次交互改版（焦点、IME、320dp 下的折叠），要单独一轮。
5. **`MatchingCodeDialog` 仍是 `Dialog` + `Surface`**：第 36/37 轮记录了理由
   （`AlertDialog` 的固有宽度测量 + 输入框导致 `AppNotIdle`），没有推翻依据前不动。
6. **填充式输入框的填色等于卡片色**：本项目的主题把 `surfaceContainerHighest` 映射成卡片色，
   所以「填充」在视觉上只剩一条下划线。要更明显就得给 `TextField` 覆盖 container token
   （`surfaceContainer`），属于视觉轮的活。
7. **动态配色下的观感没有渲染证据**：64 张截图全是品牌配色。打开 Material You 后的
   卡片/芯片/列表行对比度需要一次专门的截图（harness 支持传 `dynamicColor` 之后）。
8. 官方组件里本项目**没有用途**的：`NavigationRail` / `BottomAppBar` / `DatePicker` /
   `SearchBar` / `Badge` / `LinearProgressIndicator`。不为"用上"而加。

---

## 第一百零四轮迭代：视觉重塑（大标题 / 无框卡片 / 浮动导航）

用户的下一句是「界面弄简洁好看一点，需要有设计感的那种」，并给了一张参考图
（legado-with-MD3 的「书架」页，https://github.com/HapeLee/legado-with-MD3 ）：页面
左上一个很大的标题、右上搜索/更多图标、下面一行文字 Tab（选中项下划线），内容是
「封面 + 标题」的三列网格、**没有卡片容器**，底部是一条**浮起来的圆角导航**。

上一轮解决的是「控件用官方的」；这一轮解决的是「页面怎么排」。规则压缩成三条：
**一屏一个标题、封面就是卡片、导航浮起来。**

### 缺陷是什么

1. **每个页面的开头都不一样，而且没有一层是"页面名"。** 设置从「外观」这个小标签开始，
   同步直接从「本机」卡片开始，关注把页面名和计数焊成一句话（`关注  4/5 正在直播` 同一个
   基线），首页是平台 Tab、搜索是搜索框。切 Tab 之后眼睛每次都要重新找"这是哪一页"。
2. **卡片是三层套起来的盒子。** 16dp 圆角的 `Surface` + 6dp 内边距 + 12dp 圆角的封面，
   封面下面再一块文字区：一张 144dp 宽的卡片上有三个矩形、一个 1dp 阴影，而封面本身才是
   用户在看的东西。搜索结果更奇怪——同一件事（一个直播间）在网格里是白卡片、在列表里是
   灰色长条，两种语言。
3. **封面角上贴了三样东西**：LIVE 药丸、观众数黑色药丸、分区药丸，再加一个星标。
   观众数在 11sp 白字 + 黑色蒙版上，是整张卡片最难读的数字。
4. **底部导航是贴边的一条板**：上面一根 1dp 分割线，选中和未选中用同一种实心图标。

### 怎么修的

- **`components/PageHeader.kt`**：24sp `headlineSmall`（-0.4sp 字距）+ 12sp 弱化副标题，
  左右 16dp（关注页 12dp，跟它 12dp 的内容对齐）。关注/同步/设置 三页统一用它开头；
  **首页不加**——平台 Tab 行本身就是标题，加一行标题要 52dp，而第 22/78 轮把首页
  chrome 从 268dp 压到 100dp 才换来今天的三排卡片（`HomeCategoryDensityTest` 钉在
  190dp 这条线上）；搜索页同理，搜索框就是它的标题。
- **卡片去掉容器**：`StreamerCard` 从 `Surface + 内嵌封面 + 文字区` 改成
  `封面（满宽、圆角即卡片）+ 标题 + 元信息`，直接画在页面底色上。观众数从封面黑药丸
  移到元信息行（眼睛图标 + 11sp 弱化字），封面只剩 LIVE 与星标；角标改成 92% 的浅色
  药丸（LIVE 仍用品牌粉），星标两种状态共用同一块浅色圆片——原来是黑蒙版/白圆片两个
  长相。`StreamerSearchCard` 同步去掉灰底，与网格同一套语言。
- **底部导航浮动**：`Box(navigationBarsPadding + 12dp 左右/10dp 下) >
  Surface(26dp 圆角, surfaceContainer, 8dp 阴影) > NavigationBar(windowInsets=0)`；
  去掉那根分割线；未选中用 `Icons.Outlined.*`、选中用 `Icons.Filled.*`；标签 11→12sp。
- **设置/同步每行加 leading 图标**（22dp、onSurfaceVariant）：动态取色 Palette、
  显示弹幕 ChatBubbleOutline、屏蔽词 Block、后台刷新 Refresh、仅 Wi-Fi Wifi、图片缓存
  Storage、自动同步 Sync、本机 Smartphone、已配对 Devices、附近设备 Sensors。
- 顺手清掉 `HomeScreen` 里两个早就没人用的 import、`LiveHubRoot` 里浮动导航取代掉的
  `Column` / `HorizontalDivider`。

### 一次只有 CI 能发现的错

`LiveHubRoot` 从 `Column + NavigationBar` 改成 `Box + Surface + NavigationBar` 之后，
`fillMaxWidth` 成了新用到的 API，而它在这个文件里从没被导入过——三个 job 一起红在
`:app:lint` 的 `Unresolved reference 'fillMaxWidth'`。补一行导入即绿（`8098459`）。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ **891** 个用例，0 失败（887 → +4：`DesignLanguageTest`） |
| 仪器测试 | ✅ **64** 张截图全部重拍；**50 张变化、14 张逐字节未变** |
| Release assembly（R8） | ✅ |
| CI | ✅ `8098459` 三个 job 全绿 |

截图逐张看过的结论：

- **首页 12 张（含深色/1.5×/2.0×）**：卡片变成"封面 + 两行字"，一屏 6 张封面、信息层级
  清楚；浮动导航在 320dp 上 5 个标签都放得下（未选中描边、选中实心）。2.0× 下平台 Tab
  仍是单字（第 91 轮记录过的已知上限），卡片标题/元信息按 ellipsis 降级，导航没有溢出。
- **关注 6 张**：标题 24sp + 「4/5 正在直播」副标题，下面是头像行、chip 行、网格；
  1.5× 下标题不折行。
- **搜索 12 张**：结果行去掉灰底后与网格同一语言；空态/历史/最近看过没有回归。
- **同步/设置 8 张**：masthead + leading 图标；1.5× 下副标题仍能一行放下（同步那条
  「同一 Wi-Fi 下与已配对设备增量同步」是本轮最长的副标题，专门看过）。
- **播放页 10 张逐字节未变**：这一轮没碰播放器，正好证明改动范围是"浏览页"。
- 深色模式三张：封面、文字、浮动导航对比度正常，没有"白卡片残留"。

### 留下的

1. **首页没有大标题**（有意）：加一行 masthead 要 52dp，会推翻第 22/78 轮的密度工作。
   若哪天确认首页可以牺牲一排卡片，`PageHeader(title = "直播")` 放进 `CategoryTree`
   顶部即可（折叠时会跟着收起）。
2. **分类 chip 两行没动**：参考界面用的是文字 Tab，我们的分类是两级 chip。改成 Tab 会
   重开第 78 轮"分组收进 chip + 面板"的决定，且要重新量密度，单独立项。
3. **搜索页顶部没有标题**：搜索框本身就是标题，加一行 24sp 的「搜索」与它重复。
4. **占位封面仍是四色渐变 + 播放三角**：真实封面在截图 harness 里不可得；要不要把占位
   也做成参考图那种纯色 + 平台字标，需要真机看图再定。
5. **动态配色（Material You）下的新配色没有渲染证据**：50 张截图仍是品牌配色。
6. 播放页 chrome（pill 按钮、全屏栏、弹幕列表）这一轮没动，仍是第 103 轮之后的样式。

---

## 第一百零五～一百零七轮迭代：三处用户报告（关注排序+滑动+去搜索 / 全屏横屏 / 本地网络弹窗）

用户在 v0.21.0 之后连报三件事，并发了截图。三条都不是"设计偏好"，是**动不了**：

### 1. 关注页「特别关注」：不按开播排序、也划不动（105）

- **排序**：`special` 是 `specialKeys.mapNotNull { byKey[it] }`——纯手动顺序，于是一个没开播的
  置顶房间会排在开播的房间前面，而下面的网格是"开播优先"。改成
  `.sortedBy { if (it.isLive) 0 else 1 }`（稳定排序，组内仍是手动顺序）。
  已知代价写进了 KDoc：`FollowOrdering.moveWithin` 持久化的是**手动**顺序，所以把离线头像拖到
  开播头像之前会存下来、下一帧又被分组排回去——排序只对"组内"有意义。
- **划不动（真 bug）**：头像的手势是裸 `awaitEachGesture` + `awaitLongPressOrCancellation`。
  这个 API 在**两种**情况下都返回 null：提前抬手，以及"父级消费了移动"（正是这一行自己的
  横向滚动）。于是旧代码把每一次横扫都当成 tap，抬手时打开一个直播间——用户看到的就是
  "划不动"。改成官方 `clickable` + `detectDragGesturesAfterLongPress`：
  滚动赢了手势时拖动检测器自己取消，拖动消费了抬手时 `clickable` 自己取消。
  semantics 交回 `clickable`（role/onClick/ripple 由组件给），`customActions` 上移/下移保留。
  新增 `DesignLanguageTest` 一条：存入顺序是"离线在前"时，开播头像必须画在前面（此前
  所有夹具都恰好是开播在前，这条规则零覆盖）。

### 2. 关注页去掉搜索框（105）

用户："关注页面不需要搜索"。删除 `FollowSearchField`、`FOLLOW_SEARCH_THRESHOLD`、
`followQuery` 过滤、`UiState.followQuery`、`UiAction.SetFollowQuery`、`MainViewModel` 分支、
`FollowTagsTest` 的 reducer 行；**`FollowSearchTest` 整个删除**（功能没了，测试随之消失，
这是需求变更不是"为了绿删测试"）；`ScreenshotTest` 去掉 `07c-follow-search`（64 → 63 张）；
README 去掉"按名字/标题过滤"。

### 3. 播放页点全屏不自动横屏（106）

`playerFullscreen` 只按**窗口**判定：竖屏点全屏是把画面画满竖屏窗口并藏掉 chrome，窗口
根本没转。新增 `ui/player/PlayerOrientation.kt`：全屏按钮请求
`SCREEN_ORIENTATION_SENSOR_LANDSCAPE`，退出全屏 / 最小化 / 组合销毁时恢复
`SCREEN_ORIENTATION_UNSPECIFIED`；**物理旋转不锁定**（那条路本来就会全屏，锁住反而夺走
"转回来"）。`PlayerOrientationTest` 5 条：决策表 + 点「全屏」请求横屏、点「退出全屏」释放。
`PlayerScreen` 顺手改成 `internal`——CI 抓到 `public` 函数暴露 `internal` 的
`PlayerOrientation`（一次红灯，见验证表）。

### 4. 本地网络弹窗（107）

用户截图问「进应用的这个选择要连接的设备是干嘛的啊」。那是 **Android 16 的本地网络访问
权限**：应用第一次碰局域网（我们的同步服务端 / mDNS）时，系统自己弹的，不是我们的界面。
同步页「本机」卡片加了一段说明，把"系统会弹什么、为什么、拒绝会怎样"写在弹窗之前。
**只做了说明，没改触发时机**：目前只要已配对 + 自动同步开着，启动就会起服务端（第 87 轮的
决定），所以有配对设备的人一开应用就会看到弹窗。把它推迟到"用户第一次打开同步页"需要改
那套策略并重写 `SyncServerLifecycleTest` 的两个前提，留作下一轮。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error（第一次红灯：`PlayerScreen` public 暴露 internal 类型） |
| JVM 单元测试 | ✅ **892** 个用例，0 失败（891 − `FollowSearchTest` + `PlayerOrientationTest` 5 + 1） |
| 仪器测试 | ✅ **63** 张截图（`07c-follow-search` 随功能删除） |
| Release assembly（R8） | ✅ |
| CI | ✅ `a25b7b6` 三个 job 全绿 |

截图看过：`07-follow-list` 顶部没有搜索框、头像/标题/网格顺序正常；`13-sync` 多出的那段
说明在「本机」卡片里、折行正常；其余 61 张里只有关注/同步相关几张随文字变化。

### 留下的

1. **本地网络弹窗的时机**（见上）：要么推迟到同步页，要么在设置里给一个「允许局域网同步」
   的显式开关；两条都要改 `autoSyncWanted()` 与 `SyncServerLifecycleTest`。
2. **跨组拖动会被排序排回去**：如果用户真的需要"置顶一个没开播的"，得再设计（比如只对
   开播组排序、离线组保持手动，或者给"固定"与"排序"两个概念拆开）。
3. `07` 编号出现空档（07c 删除），没有重排——`07d` 在文档与大字号注释里被按名字引用。

---

## 第一百零八轮迭代：一次跨模块审计（六个方向并行，修掉五个真缺陷）

用户的题目是「审查代码和功能，看看还有什么可以优化调整的」，没有点名模块。这一轮的做法
是**并行派六个只读审计**（UI/状态层、Compose 界面、播放器与弹幕、同步与网络、四平台适配器、
持久化/构建/文档），每个都要求给出 `文件:行号` 证据、置信度、最小修法，并明确要求「先 grep
迭代记录，是历史刻意决定的不要报」。六份报告合计 60 余条，逐条复核后本轮只做**证据最硬、
影响用户最直接**的五项；其余的列在最后的「留下的」里。

### 缺陷是什么

1. **弹幕层在缓冲区满 200 条后永久停更**（最严重）。`DanmakuOverlay` 用 `consumedCount`
   做游标，而 ViewModel 的缓冲是 `(danmaku + new).takeLast(200)`：满了之后进一出一、长度
   恒定，于是 `messages.size < consumedCount` 永不成立、`drop(consumedCount)` 永远是空表。
   热门房间一两秒就满，此后全屏弹幕一条都不飞，界面没有任何错误——看起来就是没人发弹幕。
   竖屏弹幕列表同源：`LaunchedEffect(messages.size)` 的 key 不再变化，跟随失效；行 key 含
   `index`，缓冲滑动时每一行都被判定为新行（整屏重建）。
2. **换房间不清弹幕缓冲**。从小窗点开第二个房间不走 `closePlayer`，于是新房间的播放页与
   弹幕面板**顶着新主播名显示上一个房间的 200 条弹幕**；叠加上一条，新房间自己的弹幕也没
   地方进。
3. **有数据时刷新失败没有任何提示**。首页只在 `rooms` 为空时渲染 `error`，刷新失败后指示器
   收回、网格不动，与「这个分区没人播」完全同像素。更糟的是 `DismissMessage` 同时清
   `message` 和 `error`：任何一条无关的 snackbar（关注、退出登录、清缓存）到期，就把
   「加载失败」改写成空态，重试按钮随之消失。
4. **抖音分区空页冒充推荐流**。`rooms()` 把「分区正常返回空」与「分区请求失败」合成一个
   分支，两者都去拉匿名推荐 feed：安静分区显示推荐内容却挂着分区标签；翻到末页时这些
   推荐房间被**追加**到分区列表末尾，然后游标变 null 宣告到底。
5. **HTTP 两端的 `Content-Length` 没有上限**。服务端 `/pair`、`/ping` 在读 body 之前不做任何
   校验，`ByteArray(contentLength)` 直接按声明的长度分配——同网段任何主机发一个
   `Content-Length: 1400000000` 就能让进程 OOM；客户端在配对扫网段时同样照做，`readBytes()`
   分支更是无界。
6. **4xx 也被退避重试**。`NetworkException` 继承 `IOException`，而重试判定是「任何
   IOException 都重试」，于是 403（签名过期）、404、参数错都会退避重试三次：打开播放页时
   白等 0.9 秒，还多打两次整页请求。

### 怎么修的

- **弹幕身份**：给 `DanmakuMessage` 加 `seq`（collector 赋值、换房归零），`DanmakuOverlay`
  改为记住**上一份缓冲快照**并用 `newDanmakuSince` 求差集——有 `seq` 时按 `seq > lastSeen`
  判定，没有时回退到「上一份的尾部 == 这一份的头部」的内容重叠，测试夹具与截图 harness 因此
  不用改。列表 key 改用 `seq`，跟随的 key 改用最新一条。这个差集是纯函数，**先在本地用
  Python 等价跑过 11 条断言**（含满缓冲 1 进 1 出、换房归零、seq 与内容两条路径），
  其中「换房序号归零会被旧高水位吞掉」是写测试时才发现的边界，已一并覆盖。
- **换房清空**：`openRoom` 的 `copy` 补 `danmaku = emptyList()`（`closePlayer` 一直有，
  两条路径此前不对称）。
- **错误出口**：新增 `InlineErrorNotice`（复用 `ErrorState` 的图标与文案语言，一行高，
  带重试），首页在「有房间且有 error」时渲染它；`DismissMessage` 只清 `message`。
  失败条用 `surfaceContainerHigh` 而不是 `errorContainer`——本项目的配色从未设置
  `errorContainer`，读它会掉回 Material 基线的紫灰，正是 `Theme.kt` 里反复批评的那类事故。
- **抖音降级**：把「有答复」与「失败」拆开。空答复原样返回（并如实给出 cursor），只有请求
  真的失败才降级 feed。
- **HTTP 上限**：服务端超限直接 400 且**不分配**；客户端超限抛 `PROTOCOL`，无界分支改为
  限长读取。两端都取 4 MB（正常一片 500 条记录只有几十 KB）。
- **重试判定**：`NetworkException -> code >= 500 || code == 429`。`core:data` 此前**没有
  test 目录**，本轮新建并为整个策略补真值表。

### 踩的坑

1. **JUnit 断言顺序**：`:core` 与 `:platform` 是 JUnit5（message 在**最后**），`:app` 是
   JUnit4（message 在**第一位**）。我按 `:app` 的习惯把 message 写在最前，CI 直接报
   `None of the following candidates is applicable`。运行手册第四节专门警告过这个陷阱，本轮
   自己还是踩了——**新建测试文件的第一件事是看 import**。
2. **新测试抓到真缺陷**：「超限 body 应返回 400」第一次红在 `expected: <400> but was: <0>`
   ——不是测试写错，而是 `serve()` 解析失败的那个分支写完 400 就 `return`，而 flush 在方法
   末尾，缓冲随 socket 关闭被丢弃，客户端只看到「连接被关闭」。把 flush 收进 `writeResponse`
   后两条作答路径都覆盖。这条是**只有新测试才能发现**的一类：旧测试走的是方法末尾那条路。
3. **CI 连推会取消前一次 run**：本轮推了五次，中间两次 `Instrumented tests` 显示
   `cancelled`，那是 `concurrency: cancel-in-progress` 的正常行为，不是失败——判断依据是
   看 `runs` 列表里同一个 sha 是否被后续 push 取代。
4. 我自己第一版 `newDanmakuSince` 有取消窗口问题（`LaunchedEffect` 在 `withFrameMillis`
   处被取消时快照已推进，会丢消息）。回退成「动画建好之后再推进快照」：被取消时最多丢掉
   当下那批气泡，但绝不会把没画过的消息标记成已画。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（新增 `DanmakuDeltaTest` 8 条、`HomeRefreshFailureTest` + `InlineErrorNoticeTest` 5 条、`ResilientPlatformRepositoryRetryTest` 9 条、`DouyinPartitionFallbackTest` 4 条、`SyncHttpServerTest` 2 条，另有 ViewModel 2 条） |
| 仪器测试 | ✅ **64** 张截图（新增 `06c-home-error-with-rooms`） |
| Release assembly（R8） | ✅ |
| CI | ✅ `e58db2a` 三个 job 全绿 |

截图逐张看过的结论：

- `06c-home-error-with-rooms`：一条浅灰底的失败提示夹在分类行与网格之间，「重试」在右，
  旧数据（两排卡片）完整保留，没有挤掉网格。
- 与上一轮（`r105`）逐字节对比：**60 张未变**，3 张变化全部在同步页。用像素框定位，差异
  只在 147×13 的一个区域（占画面 0.34%）——那是「4 分 28 秒」这行实时倒计时，不是布局变化。
  这一条值得记下来：**同步页截图本来就不逐字节稳定**，判「未回归」要用像素框而不是哈希。

### 留下的（下一轮可直接开工，按价值排）

1. **四平台错误语义不统一**（审计中最系统的一条）：`PlatformException.kind` 定义了但全仓
   零读取，UI 与重试只看 `error.message`；`DouyuParser` 还有 `IllegalArgumentException`
   逃出适配器，界面上会出现英文 Java 异常。建议一次把 `kind` 变成真契约，`isRetryable`
   与 UI 都按它判定。
2. **`UserPreferences.update` 的读-改-写不在串行区内**：单线程只保证了落盘顺序，
   `transform(settings)` 与 `cached =` 发生在调用方线程。首次配对时两条线程可能各生成一个
   `selfSecret`，其中交出去的那个没落盘 → 对端此后每次请求 403。
3. **`SyncEngine.nextHlc()` / `logEntries()` 无锁**：UI 线程、WorkManager 线程与服务端连接
   线程同时读写，HLC 可能回退（后果是本机新编辑永远输给对端旧记录），日志列表可能
   `IndexOutOfBounds`。
4. **`SyncController.onPush` 丢弃 `applyPayload` 的拒绝结果却回 200**：对端拒收时
   `confirmPeer` 仍把水位抬高，墓碑被提前回收，旧记录会在下一次 pull 复活。
5. **Android 17（targetSdk 37）的 `ACCESS_LOCAL_NETWORK` 未声明也未运行时请求**：本地网络
   保护改为强制后，局域网同步整套（bind 服务端、裸 socket、mDNS）都会被拦，失败表现是超时
   与「不在线」，不会指向真因。这一条需要交叉验证官方文档后再动（本轮只读到二手来源）。
6. **播放页横屏设置抽屉关不掉**（第 103 轮已记，至今成立），并且这次读出了新的一层：
   `showSettings` 在小窗往返后会自己弹回来、转竖屏会变成 bottom sheet 自动弹出。
7. 首页有数据时**关注页**的刷新失败同样没有出口（本轮只补了首页）；`follows` 的失败路径
   还需要一层同样的 inline notice。
8. 读屏重复：底栏 5 个 tab 的图标 `contentDescription` 与 label 同文，TalkBack 会念两遍；
   卡片封面的 `contentDescription` 与下方标题也重复。两处都是一行改动，但需要有语义测试
   才敢改。
9. 抖音 `has_more` 缺失时仍用「映射后条数 >= 20」猜到底（实测分区每页 15 条），与第
   23/26/27 轮修过的是同一类缺陷，抖音没有跟进。

### 补充（同一轮，审计报告回来之后）

六个审计里的最后一份（状态层）在主体工作已经推送、CI 已经绿了之后才回来，其中一条必须
立刻修：**本轮新增的 `InlineErrorNotice` 让一条旧缺陷第一次变成用户可见的文本**。

`MainViewModel` 里有 7 处显式重抛 `CancellationException`，另有 5 处 `catch (Exception)`
把它一起吞掉（`loadCategories` / `loadRooms` / `openRoom` / `selectQuality` /
`startBilibiliLogin`）。每个可取消槽位都是「取消旧的 → 立刻启动新的并写
`loading = true, error = null`」，而被取消的协程要等到下一个挂起点才恢复——那时新请求的状态
已经写进去了，于是它把 state 覆盖成 `error = "Job was cancelled"`，同时把新请求的
`loading`/`refreshing` 一起关掉。以前这个字段没有渲染出口，所以只是"内部脏值"；本轮给首页
加了那条失败提示之后，它会变成**网格上方的一行英文 Kotlin 异常**。B 站扫码登录点「取消」是最
短的一条复现路径：卡片上直接显示 `Job was cancelled`。

五处各补三行，与已有七处一致。新增 `CancelledRequestStateTest` 钉住"被替换的加载不留失败、
真失败仍要上报"这一对不变量。

**这一节的测试写了三版才对，值得记下来**：

1. 第一版用「门控假适配器 + 断言取消后 error 为 null」。CI 三个用例全部
   `condition not met within 5000ms`。根因是门控把 `categories()` 也挡住了，而
   `MainViewModel` 构造时就要 `loadCategories` → 构造本身被挂起，测试永远等不到第一次请求。
2. 第二版只挡 `rooms()`，仍然超时：让协程在主线程上 `await()` 会把 Robolectric 的 looper
   一起卡住，`idle()` 推进不了它。真实适配器走 OkHttp 回调线程，**不会**占住调用方
   dispatcher——假件必须复现这一点，也就是把等待放到 `Dispatchers.IO` 上。
3. 第三版不再依赖时序：假适配器按次数失败/恢复，断言那条与调度无关的不变量（替换后状态干净 +
   真失败仍上报）。**教训**：测试替身要复刻的是"在哪个线程挂起"，不是"挂起多久"；用门控去
   制造竞态，往往只是把不确定性从产品代码搬进了测试。

另外两条同轮修正：`:app` 是 JUnit 4（message 在**第一位**），我在这条新测试里写反了一次；
两次都发生在**新建**测试文件时——运行手册那条"先看 import 再写断言"应当扩大到"新建文件
默认先确认 JUnit 版本"。

最终 CI：`f9e206e`（主体）与 `f01743b`（取消语义 + 测试）两次三个 job 全绿。


---

## 第一百零九轮迭代：并发写与共享可变状态（审计清单的前三条）

第一百零八轮留下的清单里，前三条都属于同一类：状态被多条线程读写，但只有一半被保护。
这一轮把三条都做掉，每条都配了能**区分新旧实现**的测试——这是本轮最花时间的部分。

### 缺陷是什么

1. **`UserPreferences.update` 的读-改-写不是原子的**。它只在单线程队列里落盘，也就是说
   保证的是「写盘顺序」，从未保证「读-改-写是一步」。两个调用方读到同一份底稿、各自算出
   整条记录、后发布的那份把前一份的字段冲掉，内存与磁盘一起丢。两条并发路径都在生产上
   真实可达：UI 线程（星标、四个弹幕滑块）与同步服务端的连接线程
   （`FollowRecordSet.persist`、`CredentialStore.persist` 都在 `SyncEngine.applyPayload`
   里）。用户在交换进行中点一次关注，就可能被交换抹掉，没有任何报错。
   `UserSettings` 是一条扁平记录，所以「丢一个字段」等于「丢一次操作」。
2. **`selfSecret` 的 TOCTOU**。旧写法把候选值生成在「读空 → 发布」之间，并且
   `return generated` 返回的是**本地候选**而不是落库值。两个调用方重叠时各自把自己的值
   交给对端、只有一个落盘，对端此后每次请求都是 403「未配对」，除了重新配对无解。
   调用点有四个：`/pair` 处理器（服务端连接线程）、transport 构造、`pairByCode`、扫网段。
3. **`SyncEngine` 的 `lastHlc` 与日志表没有锁**。`sequence` 的注释特意写了「服务端线程与
   客户端线程会同时访问它，所以用原子类型」——作者知道这里有跨线程访问，但另外两个字段
   没跟上。后果：两个并发 `nextHlc` 会发出同一个时间戳；更糟的是 `observeRemote` 与
   `nextHlc` 交错时，从旧底稿算出的结果会把时钟写**回退**，此后本机编辑带着比它要覆盖的
   记录更旧的时钟、合并时永远输，用户看到「我在手机上改了，同步过去没生效」。
   `logEntries()` 则在 `ArrayList` 一边 `add(0, …)` 一边 `toList()`，可能把
   `IndexOutOfBoundsException` 抛进同步页的渲染路径。
4. **拒收的 payload 被当成送达**。`SyncController.onPush` 丢弃
   `applyPayload(...)` 的返回值，`handlePush` 只 catch `ScopeDisabledException` 后一律回
   200。发送方因此记一条 success 并走到 `confirmPeer`，把对端水位抬到「本机最高 HLC」，
   随后 `SyncMerge.prune` 按这个水位丢掉墓碑——而墓碑是「删除」唯一的存在形式，它被丢掉
   之后，对端下一次 pull 回那些旧 live 记录，已取消的关注、已退出的登录就复活了。
   触发点是**两端版本不同**：`applyPayload` 在 `payload.schema > SCHEMA` 时拒绝，而这正是
   `SyncPayload.SCHEMA` 存在的理由。

### 怎么修的

- `UserPreferences.update` 把 transform + 发布 + 入队收进一把 `updateLock`；锁内入队保证
  队列顺序等于 transform 的应用顺序。两把「锁」职责不同且都需要：这把保证一次更新的
  原子性，`writeScope` 保证写盘顺序。
- 新增 `UserPreferences.selfSecretOrGenerate`：transform 不覆盖已有值，并**回读落库值**
  作为返回值。规则放在存储旁边而不是 `SyncController` 里，既好测也避免下一个人再写一遍。
  顺带修正 `SyncController` 那句「由 device id 派生」的过时注释（实际是随机 UUID），以及
  `UserPreferences` 类文档里「`saveTrustedPeers` 的调用方都在后台线程」的错误断言——
  `MainViewModel.unpair` 就在主线程，改为如实记录为已知成本。
- `SyncEngine` 用一把 `stateLock` 同时守 `lastHlc` 与 `log`（它们总是一起被动到），并把
  `record()` 从 `synchronized(log)` 改成同一把锁——**不能出现两把锁守同一份数据**，这是我
  改到一半自己引入又抓回来的问题。
- 新增 `PayloadRejectedException`，与 `ScopeDisabledException` 并列但语义相反：后者是
  「设置关着，什么都没发生，跳过」，前者是「我读懂了但存不下，算这次范围失败」。
  `handlePush` 捕获它并回 **409 Conflict**（不是 403：403 是配对失效，两件事该有不同文案），
  理由放进信封；客户端对非 2xx 原本只报「对方返回 HTTP 409」，改成优先采用信封里的理由，
  用户才看得到「对端版本过新 (schema=3)」这种能行动的信息。

### 测试怎么写才不是自欺

三条都涉及线程，而「写一个并发测试」最容易变成写一个**永远为真**的测试。做法统一为：
把注入点（`clock` 是构造参数，`transform`/`generate` 是 lambda）当作窗口撑开器，
让 race 成为常态而不是运气。

- `UserPreferencesConcurrencyTest`：8 个线程各写一个不同字段，transform 内 sleep 1ms。
  Python 等价模型确认：旧形状 **0/30** 次全部存活，新形状 **30/30**。
- `selfSecret` 那条更微妙。第一版模型把新旧都写成「读回落库值」，于是 0/200 vs 0/200——
  **两边都没问题，说明模型没测到缺陷**。真实旧代码返回的是本地候选（`return generated`），
  而候选是在「读空→发布」之间生成的。把 `generate` 里的窗口建模进去之后：旧
  **100/100** 会出现「对端持有本机从未存储的密钥」，新 **0/100**。测试里因此把
  `Thread.sleep(1)` 放进了 generator——它在旧形状里位于窗口中间，在新形状里位于锁内，
  所以只会串行化而不会死锁。
- `SyncEngineConcurrencyTest`：同一个思路，用「慢时钟」把 `nextHlc` 的读-改-写窗口撑开。
  三条用例：时间戳全不相同、远端时钟不会被并发本地 tick 抹掉、日志在写入中保持有界可读。
  第三条在 KDoc 里**如实标注为 smoke test**：未加锁的 `ArrayList` 复制通常是读到错位元素
  而不是抛异常，所以它证明不了锁的必要性——宁可写清楚，也不要让它冒充回归守卫。
- `SyncHttpServerTest` 两条：服务端对拒收回 409 且不落库；真实 transport 把拒收回成
  `PROTOCOL` 失败并带上原始理由（这正是 `confirmPeer` 不被执行的前提）。
  `SyncCoordinator` 那侧「失败的交换不确认任何水位」原本就有测试，未改。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（新增 `UserPreferencesConcurrencyTest` 3 条、`SyncEngineConcurrencyTest` 3 条、`SyncHttpServerTest` +2 条） |
| 仪器测试 | ✅ 64 张截图未变（本轮无 UI 改动） |
| Release assembly（R8） | ✅ |
| CI | ✅ `6011315`、`b9f5582`、`1f980db` 三次三个 job 全绿 |

### 补充：四处小的正确性修（同一批审计）

同一次审计还捞出四条便宜且明确的，一并做掉：

1. **`FollowRefreshWorker` 吞掉 `CancellationException`**（有真实后果）。`runCatching { liveStatus(…) }.getOrNull()`
   把「这个 worker 被 WorkManager 取消了」变成「这个房间失败」，于是一次被取消的运行会**继续**
   把关注列表逐个走完、每个都发一次网络请求，最后还返回 `Result.retry()`。改成重抛。
2. **`syncNow` 没有单飞守卫**（结构事实）。`syncing` 是 UI 的真相并且它是在协程**内部**置位的，
   所以它挡不住入口：按钮与前台自动同步是两个调用方，第二个在第一个置位之前就通过了检查。
   两次交换会共享同一个 `SyncEngine` 与单连接的 HTTP 服务端，互相排队到 socket 超时；先结束
   的那次会把 `syncing` 清掉，按钮在一次仍在进行的交换之上重新变亮。新增 `syncInFlight`
   在调用方线程同步置位（所有调用方都在主线程），`syncing` 仍负责渲染。`finally` 里
   **先释放守卫再清 `syncing`**——反过来会留下「界面说完成了、却仍然拒绝启动」的窗口。
3. **同步页首帧把 `…:0` 当地址显示**。`SyncController.serverAddress` 自己的 KDoc 写明
   「只有 bind 落地之后才有意义」，而 `enterSyncScreen` 是在发起异步 bind 的下一行就读它，
   此时端口字段还是初值 0，于是页面先把「192.168.1.23:0」画出来，再被续体替换。新增
   `addressIfListening()` 用 `isRunning` 守卫；`refreshPeers` 同一处读法一并改掉。
   `SyncServerLifecycleTest` 新增一条：`onAction` 之后**不排空 looper**直接断言
   `localAddress` 不以 `:0` 结尾——那正是页面会画的那一帧。
4. **`loadSubCategories` 仍用 `runCatching{}.getOrDefault()`**，与其余十三处不一致。改掉，
   但**要更正审计给出的理由**：它说「同名分类点两次会让三级 chip 行闪一下」，实际上
   `selectCategory` 本来就会同步把 `subCategories` 清空，而 key 守卫又挡住跨分类写入，
   所以吞掉取消在**当前行为下没有可见后果**——是两个机制在无意中掩盖了它。这条因此记为
   一致性修，不是缺陷修，也没有配测试（无法构造出可区分的断言）。

顺带更正同一处文档错误：`UserPreferences` 的类 KDoc 原本断言「`saveTrustedPeers` 与
`savePeerAddresses` 的调用方都在后台 dispatcher」，而 `MainViewModel.unpair` 就在主线程
（一次点击里三次阻塞往返）。已改为如实记录为已知成本，并写清修法方向。

### 踩的坑

- **推送通道**：这一轮 HTTPS 直连又断了两次（`curl 28` 超时、随后 `Recv failure: Connection
  reset`），而同一条链路用 `Invoke-WebRequest` 是 200，代理端口 31181 也已经不在了。
  按第六十一轮的记录直接走 SSH（`git push git@github.com:SilkKirk/LiveHub.git main`），
  一次成功。**不要再在这上面反复换 `sslBackend`**——手册里那条结论仍然成立。
- `Edit` 落完后 `SyncHttpServer.kt` 多了一个行尾空行（原文件是单换行结尾），已修掉。
  这类「编辑工具引入的格式漂移」不会让编译失败，但会让 diff 噪声变大。
- **我把审计的一条结论照单全收了**：`loadSubCategories` 那条「chip 行会闪一下」听起来合理，
  读 `selectCategory` 才发现它本来就会同步清空。教训是审计报告里的「用户可见后果」也要
  自己走一遍代码路径，否则记录里会留下一个不存在的缺陷。

### 留下的（下一轮候选，按价值排）

1. **四平台错误语义不统一**：`PlatformException.kind` 定义了但全仓零读取，UI 与重试只看
   `error.message`；`DouyuParser` 还有 `IllegalArgumentException` 逃出适配器，界面上会出现
   英文 Java 异常。一次把 `kind` 变成真契约、`isRetryable` 与 UI 都按它判定。
2. **Android 17（targetSdk 37）的 `ACCESS_LOCAL_NETWORK`** 既没声明也没运行时请求。需要先
   用官方文档核实（本机抓取失败），再决定是否加声明与运行时请求。
3. **主线程上的阻塞磁盘操作**：`LiveHubApplication.onCreate` 的 `runBlocking` 设置读取、
   `MainViewModel.unpair` 的三次阻塞往返、`refreshPeers` 的 `trustedPeers()`、
   二维码渲染的 512×512 逐像素循环。
4. 发提示更值一提的一条：**发现无设备时的文案**已在本轮改掉（原文让用户「手动填写对方
   地址」，界面上没有这个入口）。
5. 死代码与未用依赖清单（`DouyinCategories`、`BilibiliCategories.HOT_ID`、
   `RecordCollections`、`parseManualAddress`、`UiAction.ToggleTheme`、`platform:bilibili`
   的 zxing、`:app` 的两个 `lifecycle-*-compose`）。
6. README 三处与代码相反（功能表「离开同步页即停止服务」早在第 87 轮反转、签名说明、
   workflow 列表缺 `release.yml`）。


---

## 第一百一十轮迭代：英文异常泄漏、读屏重复、README 三处与代码相反

第一百零九轮清单里挑出的三条低风险项，共同点是「代码/文档说的话与事实不符」。这一轮
没有新增 UI，64 张截图与上一轮**逐字节相同**——这本身就是改动范围的证据。

### 缺陷是什么

1. **JDK 的英文异常会被原样显示在界面上**。`Crypto.urlDecodeOnce` 的注释写着
   「invalid escapes are kept verbatim rather than throwing」，代码却是裸的
   `URLDecoder.decode`。参考项目（`HuyaStreamUrlResolverAndroid.urlDecodeOnce`）确实是
   `runCatching{}.getOrDefault(s)` —— 我们照抄了注释，没照抄行为。后果不是理论上的：
   `URLDecoder` 对「`%` 后面不是两位十六进制」抛 `IllegalArgumentException`，它**不是**
   `PlatformException`，于是没有任何一层给它归类：从 `HuyaSigner` 逃出去、穿过重试策略
   （未知异常视为不可重试）、到 `MainViewModel` 的 catch，而那里把 `error.message` 原样显示。
2. **读屏把名字念两遍**（两处，各一行）。设置页与同步页早就因为 `ListItem` 会合并子节点
   而不给图标写 `contentDescription`，但全 app 最高频的两个控件没跟上：
   底栏五个 tab（图标与 label 同文，念成「首页，首页，已选择」）、每张房间卡（封面
   `contentDescription = 标题`，而标题 `Text` 就在同一个 `combinedClickable` 合并节点里）。
3. **README 三处与代码相反**：功能表「离开同步页即停止服务」（第 87 轮已反转）、workflow
   列表漏了 `release.yml`、「否则 release 变体不签名」（实际回落到 debug 密钥）。

### 怎么修的

- `urlDecodeOnce` 改为 `runCatching { … }.getOrDefault(value)`，并把 KDoc 写成真实理由：
  保留原串是把签名降级成「算错」而不是「说不清」，与参考实现一致。
- 两处 `contentDescription = null`，各写清为什么（合并节点 + 相邻文本已有同名字）。
- README 三处按实际行为改写。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（新增 `CryptoUrlDecodeTest` 5 条、`AccessibilityNamingTest` 3 条） |
| 仪器测试 | ✅ **64 张截图与上一轮逐字节相同**（本轮只有语义与异常类型的改动） |
| Release assembly（R8） | ✅ |
| CI | ✅ `5355a00` 三个 job 全绿 |

`CryptoUrlDecodeTest` 的断言值不是凭记忆写的：本机有 JDK，直接跑了 `URLDecoder.decode`
确认这五个输入的真实行为——`%zz` / `100%` / `stream%2` 三者都抛
`IllegalArgumentException`，异常原文就是
`URLDecoder: Illegal hex characters in escape (%) pattern - not a hexadecimal digit: "z" = 122`，
即那句话本来会出现在中文界面上。`a+b` 会被解成 `a b`（URLDecoder 的表单语义，不是 URI 语义），
也一并钉住。

`AccessibilityNamingTest` 的断言是「**没有任何**节点把这段文字当描述」，因为缺陷是**重复命名**：
两种实现里都有一个名字正确的节点，只有数描述才看得出差别。另加一条反向守卫——关注星必须
保留描述，它是那个控件唯一的名字来源。

### 踩的坑

- **我又照单全收了审计的一条结论**：审计说「release workflow 会拒绝发布 debug 签名的包」，
  我照着写进 README，读 `release.yml` 才发现那句判断只在 `variant == release` 时生效，
  而没有签名 secrets 时 workflow 走的是 `assembleDebug`（`.debug` 后缀、独立包名），
  根本不进那个分支。已按实际行为改写。
  第一百零九轮也踩过同一类（`loadSubCategories` 的「chip 行会闪」）。**教训固化下来**：
  审计给出的「用户可见后果」必须自己走一遍代码路径再写进记录，否则文档里会留下不存在的缺陷。
- 本轮有一次 CI 报 `Instrumented tests: cancelled`，那是我在前一次运行未结束时又推了一个
  提交，`concurrency: cancel-in-progress` 的正常行为。判断依据仍是 `runs` 列表里同一 sha
  是否被后续 push 取代——不是失败。

### 留下的（下一轮候选，按价值排）

1. **四平台错误语义收口**（本轮只做了最表层的 `urlDecodeOnce`）：`PlatformException.kind`
   仍无人读取，`DouyuParser` 的两处 `IllegalArgumentException` 仍未被归类，`isRetryable`
   还是 instanceof 链而不是按 `kind` 判定。
2. **Android 17（targetSdk 37）的 `ACCESS_LOCAL_NETWORK`**：需要先用官方文档核实。
3. **主线程阻塞**：`LiveHubApplication.onCreate` 的 `runBlocking`、`MainViewModel.unpair`
   的三次阻塞往返、`refreshPeers`、二维码 512×512 渲染。
4. **大屏/大字号盲区**：2.0× 下 `SpecialFollowRow` 的 86dp 槽位会裁掉名字、
   `MatchingCodeDialog` 的 280dp 固定列会超出窗口且不滚；截图只到 1.5×。
5. 死代码与未用依赖（`DouyinCategories`、`BilibiliCategories.HOT_ID`、`RecordCollections`、
   `parseManualAddress`、`UiAction.ToggleTheme`、`platform:bilibili` 的 zxing、
   `:app` 的两个 `lifecycle-*-compose`）。
6. 发布工程质量：`mapping.txt` 从未归档（线上的 R8 崩溃无法还原）、`release.yml` 不跑
   lint/test、tag 发布没有质量门。


---

## 第一百一十一轮迭代：把主线程上的磁盘与 CPU 工作挪走

第一百一十轮清单第 3 条。这一类缺陷没有崩溃、没有错误文案，症状只是「点一下要等一下」，
所以它活了很久：`trustedPeers()` 从第 60 轮修 `deviceId` 时就被点名过，但当时只修了
`deviceId`。

### 缺陷是什么

1. **`trustedPeers()` 与 `peerAddresses()` 每次调用都做一次阻塞 DataStore 读**。它们在
   热路径上：
   - `SyncEngine` 一次交换里问好几次；
   - `SyncHttpServer.peerById` 在**每个**已认证请求上问一次（服务端线程，所以不是卡顿，
     而是每请求一次磁盘往返）；
   - `PeerAddressBook` 通过 `onChange` 回调重读地址簿；
   - `MainViewModel.refreshPeers` 在**主线程**上问——每次进同步页、每次配对后、每次解除
     配对后。主线程这一处是唯一用户可见的。
2. **`unpair` 在一次点击里做三次阻塞往返**：写 peer 表、写地址簿、再读回来。
3. **哔哩哔哩二维码在主线程渲染**：`requestQrCode()` 是挂起的，但渲染不是——ZXing 编码之后
   逐格填 512×512 = 262,144 个 int 并分配 1MB bitmap，全部落在响应点击的那一帧，而卡片此时
   正显示「正在获取二维码…」。

### 怎么修的

- 两个 peer 读取改成「首次读盘、之后走缓存」，与第 60 轮的 `deviceId` 同一套写法：写入方
  （`saveTrustedPeers` / `savePeerAddresses`）负责把缓存重新发布，存的是 `toList()` 副本——
  `SyncEngine` 有 `existing + peer` 这类拼表的习惯，不复制的话调用方一个 `clear()` 就能悄悄
  改写所有人的视图。
- `unpair` 整体放进 `Dispatchers.IO`。`_state` 是 `StateFlow`，从后台线程发布是安全的。
- 二维码渲染改成 `withContext(Dispatchers.Default)`。已核对 `QrCodeRenderer` 只用
  `Bitmap.createBitmap` / `setPixels` / `asImageBitmap`，没有 Canvas 或 View，可以离开主线程。

### 故意没做的一处（重要）

`LiveHubApplication.onCreate` 里那次 `runBlocking` 读取看起来是同一个问题，但**单独改它是
错的**：`MainViewModel.init` 里有 `val settings = preferences.settings`，同样是主线程同步读，
而 Application 那次读正是给它预热缓存的。把 Application 挪到 IO，只会让 ViewModel 变成第一个
读者、自己在主线程上阻塞，还可能和 IO 线程同时读一次。

所以「启动时读一次盘」是现有设计的显式前提（`UiState` 同步由 `preferences.settings` 构建，
整个 app 都依赖这一点，KDoc 里写着），要动它得先决定「首帧是否允许依赖设置」。这一条从
「待修缺陷」改记为「设计问题，需要先做取舍」，写进清单。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（新增 `PeerListCacheTest` 5 条；`MainViewModelTest` 的解除配对用例改写） |
| 仪器测试 | ✅ **64 张截图与上一轮逐字节相同**（只动线程与缓存） |
| Release assembly（R8） | ✅ |
| CI | ✅ `2c3735c` 三个 job 全绿 |

**顺手修掉一条假测试**：`MainViewModelTest` 里原本唯一一条解除配对的断言叫
`unpairing an unknown device is harmless`，它从**空的** peer 列表出发，所以无论 `unpair`
做什么都会通过——包括什么都不做。改成先真的配一台设备、再解除、并断言状态与存储都清空。
`setUp` 也补了 peer 列表归零：它有自己的 DataStore key，漏掉的话上一个用例留下的设备会让
下一个用例里 `autoSyncWanted` 意外为真、启动 LAN 服务端。

### 踩的坑

- **这台机器的网络这一轮很不稳**：`ci.py wait` 报了一次 `WinError 10061`（连接被拒），
  `ci.py shots` 报了一次 `WinError 10054`（连接被重置），`git push` 之前也断过两次。
  三次都是**工具侧的传输失败，不是 CI 失败**，重试即成功。判断依据是错误出现在
  `urlopen`/`ConnectionReset` 这一层，而不是 check-run 的结论。
- `git push` 现在稳定走 SSH（`git push git@github.com:SilkKirk/LiveHub.git main`）。
  HTTPS 直连在这台机器上时好时坏，而 SSH 一次没失败过。

### 留下的（下一轮候选，按价值排）

1. **四平台错误语义收口**：`PlatformException.kind` 仍无人读取；`DouyuParser` 的两处
   `IllegalArgumentException` 未归类；`isRetryable` 还是 instanceof 链而不是按 `kind`。
   这是审计里最系统的一条，也是唯一还需要动 4 个 platform 模块的。
2. **Android 17（targetSdk 37）的 `ACCESS_LOCAL_NETWORK`**：需要先用官方文档核实，再决定
   是否加声明与运行时请求。
3. **启动期设置读取**（见上）：需要先做「首帧是否允许依赖设置」的取舍，不是单点修改。
4. **大屏/大字号盲区**：2.0× 下 `SpecialFollowRow` 的 86dp 槽位会裁掉名字、
   `MatchingCodeDialog` 的 280dp 固定列会超出窗口且不滚；截图只到 1.5×。
5. 死代码与未用依赖（`DouyinCategories`、`BilibiliCategories.HOT_ID`、`RecordCollections`、
   `parseManualAddress`、`UiAction.ToggleTheme`、`platform:bilibili` 的 zxing、
   `:app` 的两个 `lifecycle-*-compose`）。
6. 发布工程质量：`mapping.txt` 从未归档（线上 R8 崩溃无法还原）、`release.yml` 不跑
   lint/test、tag 发布没有质量门。
7. 截图可静默丢失：`ScreenshotTest` 写盘包在 `runCatching` 里、`adb pull ... || true`、
   上传步骤对空目录只给 warning——三层都不设卡，整轮仍可绿。


---

## 第一百一十二轮迭代：错误语义收口（kind 变成真契约）

第一百一十一轮清单第 1 条，也是审计里最系统的一条。`PlatformException.kind` 从加进来那天
起就**没有任何一处读取**（全仓 grep 为 0），于是「该不该重试」「该显示什么」全靠
`isRetryable` 里的 instanceof 链和各个调用点自己认 `error.message`——四个平台对同一件事
给出四种表达。

### 缺陷是什么

1. **原始异常直接穿透到界面**。非 `PlatformException` 的异常不匹配任何一类，被当成「未知、
   不可重试」，而 `MainViewModel` 各处 `error.message ?: "兜底"` 的写法让兜底永远用不上——
   界面显示的是原文。本机实测确证过两句：`Failed to connect to /151.101.1.6:443`（OkHttp）
   与 `URLDecoder: Illegal hex characters in escape (%) pattern…`（JDK，上一轮已修源头）。
2. **HTTP 状态码与「连不上」被混为一谈**。`NetworkException` 继承 `IOException`，所以
   「IO 一律算网络故障」的规则会让一个 403（签名过期）提示用户去检查 Wi-Fi。
3. **`isRetryable` 是 instanceof 链**，与 `kind` 是两套并行的事实来源，任何一边改动都会漂移。
4. **`DouyuParser` 有三处抛 `IllegalArgumentException`**（`betard` 一处、`play` 两处），
   它们本来就属于「平台给了读不懂的东西」，却不在任何分类里。

### 怎么修的

- `Kind` 新增 `NETWORK`，配套新增 `PlatformNetworkException`（默认文案「网络连接失败，
  请检查网络后重试」）。它和 `OFFLINE` 是两件事：一个是「房间没开播」，一个是「根本连不上」。
- `withRetry` 决定重试时改为**按 kind** 判定；`NetworkException`（HTTP 状态码）与裸
  `IOException` 保留为两条显式规则，因为它们属于重试策略自己的词汇。
- 新增 `classified()`，凡最终抛出的异常都进这套词汇。四条边界各有理由：
  1. `PlatformException` 原样透传（适配器是有意抛的，中文、kind 正确）；
  2. `CancellationException` 原样透传。**这是分类步骤里最容易踩的坑**：它既不是
     PlatformException 也不是 IOException，「其余一律包装」会把每个被取代的请求变成一个
     可上报的错误——正是第一百零八轮在 ViewModel 修掉的缺陷往下一层重演；
  3. `Error` 原样透传。OOM / 断言失败不是请求结果，包成 Exception 会让致命错误看起来可重试；
  4. `NetworkException` →「平台返回了 HTTP 403，请稍后重试」（**不是**网络故障，见上）。
- 未分类异常 → `PlatformProtocolException`，文案「平台返回了无法处理的数据」，
  **但中文原文保留**（见下）。
- `DouyuParser` 三处改为 `PlatformProtocolException`，平台自己的话（`play` 的 `未开播`）
  仍然留在消息里。

### 一次被 CI 纠正的设计

第一版 `classified()` 对未分类异常一律用通用文案，CI 立刻抓到代价：`CancelledRequestStateTest`
的假适配器抛 `RuntimeException("网络断了")`，那句本该出现在界面上的中文被换成了
「平台返回了无法处理的数据」。

判据改成**语言**：这个项目对用户说的话都是中文，而 JDK / OkHttp 的异常消息都是英文。所以
消息里含中文就保留（App 写的、具体的、可行动的），不含就换成通用文案并把原文放进 `cause`。
这样 `not a JSON object` 与 `URLDecoder: …` 仍被替换，而适配器的措辞留下来。新增一条测试
钉住这条判据的两侧。

### 顺手把「断言参数顺序」做成了 CI 守卫

这一轮我为同一个错误花了**四次** CI 周期（每次 14 分钟）：两套断言 API 的 message 位置相反，
而 `assertEquals("msg", 1, count)` 在 Jupiter 文件里**能编译**，只在运行时炸，报的
`expected: <msg> but was: <…>` 读起来像真的断言失败而不是笔误。

`.github/scripts/check_assert_order.py` 接进 `verify` job（放在 lint 之前）。规则刻意窄
以避免误报：

- `assertTrue/assertFalse/assertNull/assertNotNull` 两参、首参是**裸字符串字面量** → 必错；
- `assertEquals` 三参以上、首参是裸字面量且末参不是 → 只能是 `(message, expected, actual)`。

「裸字面量」是严格匹配整串 `"…"`，不是「以引号开头」——第一版后者把
`assertTrue("S15" in names, "expected …")` 这种完全正确的写法误报了。第二版又被**尾随逗号**
骗了（Kotlin 允许尾逗号，切分留下的空片段被当成第三个参数），一次性误报 10 处既有测试。
多行断言因此必须按**括号配平**切参数，不能按行匹配——我第四次踩的就是多行写法。

本地双向验证过：当前树 0 误报；造一个含三种错误写法的临时文件，三条全部被抓到，而同文件里
三种正确写法没有被误报。CI 日志里能看到它跑了：`assertion argument order: ok`。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（`ResilientPlatformRepositoryRetryTest` 9 → 16 条，`DouyuParserTest` 两条改为断言类型与 kind） |
| 仪器测试 | ✅ 64 张截图全部重新渲染成功 |
| Release assembly（R8） | ✅ |
| CI | ✅ `eb887a2` 三个 job 全绿（此前 `2333342` / `12867e4` 红灯，原因都是断言顺序，已修） |
| 新增 CI 守卫 | ✅ `assertion argument order: ok`（日志可查） |

本轮没有改动任何 Compose 代码，也没有改截图 fixture 里的任何字符串，所以没有重下截图做
逐字节比对——像素不可能变化，仪器测试的 64 张仍然全部渲染成功即是证据。

### 留下的（下一轮候选，按价值排）

1. **适配器内部还在拼 `error.message`**：`DouyuAdapter.roomDetail` 那句
   `"斗鱼房间信息获取失败: ${error.message}"` 会把英文尾巴带进中文句子。现在它已经是
   PlatformException，不再走 `classified`，所以那句话原样到界面。要做干净得逐个适配器审
   一遍消息拼接，是独立一轮的量。
2. **抖音把网络失败报成「该直播间可能未开播」**：`DouyinApi.request()` 用 `runCatching`
   把 `IOException` 与「空 body」当成同一件事。修法是在 `request()` 里把 IO 抛出去，
   只让 HTTP 200 + 空 body 触发 cookie 重协商。风险集中在抖音的 cookie 重协商路径。
3. **Android 17（targetSdk 37）的 `ACCESS_LOCAL_NETWORK`**：需要先用官方文档核实。
4. **大屏/大字号盲区**：2.0× 下 `SpecialFollowRow` 的 86dp 槽位会裁掉名字、
   `MatchingCodeDialog` 的 280dp 固定列会超出窗口且不滚；截图只到 1.5×。
5. 死代码与未用依赖（`DouyinCategories`、`BilibiliCategories.HOT_ID`、`RecordCollections`、
   `parseManualAddress`、`UiAction.ToggleTheme`、`platform:bilibili` 的 zxing、
   `:app` 的两个 `lifecycle-*-compose`）。
6. 发布工程质量：`mapping.txt` 从未归档、`release.yml` 不跑 lint/test、截图可静默丢失。


---

## 第一百一十三轮迭代：抖音的网络失败不再被报成「该直播间可能未开播」

第一百一十二轮清单第 2 条。这是审计报告里唯一一条「用户会照着错误提示去查错东西」的缺陷。

### 缺陷是什么

`DouyinApi.enterRoom` 把 HTTP 调用包在 `runCatching { … }.getOrNull()` 里，而**空 body 正是
这个接口表示「cookie 过期」的信号**。两个完全不同的原因塌成同一个值：

- 网络断了 → `Result.failure` → `getOrNull()` = null → `.orEmpty()` = `""` → 走「cookie 过期」
  的补救（再发一次，同样失败）→ body 仍是空 → 解析失败 → `root = null` → 最终 `return null`；
- `roomInfo` 把 null 翻译成 `PlatformProtocolException("抖音直播间信息获取失败，该直播间可能
  未开播")` → 播放页对着一台没有网络的手机说「主播没开播」。

同一个 `runCatching` 还吞掉了另外两种形状，也一并变成「可能未开播」：

- 根本不是 JSON 的答复（WAF 挑战页、强制门户）；
- 任何不是「查无此房」的非零 `status_code`——登录墙、风控、参数错，全都被说成主播没开播。

### 怎么修的

1. **`request()` 改为抛，不再返回 `Result`**。重试那段只针对「空答复」，不针对「请求失败」
   ——这个区别就是这次修改的全部要点，KDoc 里写清了。
2. **body 解析不再包 `runCatching`**：读不懂的答复抛 `PlatformProtocolException`。房间不存在
   的信号是结构良好的 JSON 里的 `status_code = 4001038`，不是「解析不出来」。
3. **`status_code` 分两类**：新增具名常量 `STATUS_ROOM_NOT_FOUND = 4001038`，它仍返回 null
   （搜索据此说「没有找到」）；其余非零抛
   `PlatformProtocolException("抖音拒绝了这次房间请求 (status=2483)")`。

### 一处会让上面全部失效的地方

改完 `DouyinApi` 才发现：**四个适配器的 `roomDetail` 都把任何 `Exception`（含 `IOException`）
包成 `PlatformProtocolException("X房间信息获取失败: ${error.message}")`**。两层后果：

- 界面上是「抖音房间信息获取失败: Failed to connect to /1.2.3.4:443」——中文前缀 + 英文尾巴，
  正是上一轮刚清掉的那类文本；
- 而且它把网络故障标成 `Kind.PROTOCOL`，于是**从不重试**（`isRetryable` 只对 NETWORK 与
  IO 放行）。

四个平台各加一条 `IOException` 分支原样重抛，交给 `ResilientPlatformRepository` 归成可重试
的 `PlatformNetworkException`。这是「四平台错误语义一致」的第一块实际落地。

顺带记一笔：`roomDetail` 在生产代码里**没有调用方**（ViewModel 用的是 `playback`，后者自带
房间信息）。所以这条修复今天是防御性的——但它正是审计里「同一件事四种表达」的典型样本，
且一旦接上就会立刻生效。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（新增 `DouyinRoomErrorTest` 4 条） |
| 仪器测试 | ✅ 64 张截图全部重新渲染成功 |
| Release assembly（R8） | ✅ |
| CI | ✅ `ebf06a3` 三个 job 全绿，**首次推送即绿** |

新增的四条：
- 传输失败不是「未开播」——断言抛 `IOException`，且消息里**没有**「未开播」字样；
- 非 JSON 答复是 `PlatformProtocolException`（`Kind.PROTOCOL`）；
- 非 4001038 的拒绝要**带上状态码**（`2483` 出现在消息里）；
- 4001038 仍然是「没有找到」（通过 `search` 断言，因为 null 的契约在那里）。

**首次即绿**值得一提：上一轮把断言参数顺序做成了 CI 守卫，这一轮我在推送前先跑
`python .github/scripts/check_assert_order.py`，它在我手上拦下了一次（新测试文件同样是
JUnit5）。前四轮我为这个错误花了四次 CI 周期，这一轮为零。

### 留下的（下一轮候选，按价值排）

1. **其余适配器的消息拼接**：`DouyuAdapter`/`HuyaAdapter`/`BilibiliAdapter` 的
   `roomDetail` 之外的 catch 仍会把 `error.message` 拼进中文句子；`BilibiliAdapter` 的弹幕
   失败分支同样是「中文前缀 + 英文尾巴」。逐个审一遍是一轮的量。
2. **`DouyinApi.cookieHeader()` 的协商仍是 `runCatching`**：那一处是合理的（拿不到就回退到
   `FALLBACK_COOKIE`，请求总要有 cookie），但它同样吞掉取消——与「取消不是失败」的规则不一致。
3. **Android 17（targetSdk 37）的 `ACCESS_LOCAL_NETWORK`**：需要先用官方文档核实。
4. **大屏/大字号盲区**：2.0× 下 `SpecialFollowRow` 的 86dp 槽位会裁掉名字、
   `MatchingCodeDialog` 的 280dp 固定列会超出窗口且不滚；截图只到 1.5×。
5. 死代码与未用依赖（`DouyinCategories`、`BilibiliCategories.HOT_ID`、`RecordCollections`、
   `parseManualAddress`、`UiAction.ToggleTheme`、`platform:bilibili` 的 zxing、
   `:app` 的两个 `lifecycle-*-compose`）。
6. 发布工程质量：`mapping.txt` 从未归档、`release.yml` 不跑 lint/test、截图可静默丢失。


---

## 第一百一十四轮迭代：接入 Android 17 的本地网络权限

第一百一十三轮清单第 3 条，也是这一轮审计里唯一一处「头条功能在新系统上整体失效」的缺陷。
前两轮我一直把它押后，理由是「需要先用官方文档核实」——这一轮核实了，所以做了。

### 核实到的事实

[Android Developers 的本地网络权限文档](https://developer.android.com/privacy-and-security/local-network-permission)
（`developer.android.google.cn` 镜像可读，`developer.android.com` 在本机抓取失败）与
[Android 17 行为变更](https://developer.android.google.cn/about/versions/17/behavior-changes-17)：

- 从 **Android 17（API 37）** 起，对 `targetSdk ≥ 37` 的应用**强制**「本地网络保护」；
- 受影响的调用面包括：出站 TCP、入站连接、UDP 单播/组播/广播、`.local` 解析，以及
  `NsdManager` 这类框架类；
- 必须先声明并**运行时请求** `ACCESS_LOCAL_NETWORK`；
- 未授权时这些流量不是「被拒绝」，而是**被丢弃**——表现为超时。

这个应用的整套同步正好全部落在这个面上：`ServerSocket` 的 bind、传输层的裸 socket、网段
扫描、mDNS 发现。而这份 manifest 之前连声明都没有。所以今天的行为会是：在一台网络完全正常
的 Android 17 手机上，同步页说「对方拒绝连接」「不在线」，用户无从得知真正原因。

### 改动

1. **`AndroidManifest.xml`** 声明 `ACCESS_LOCAL_NETWORK`，注释写清为什么没有 `maxSdkVersion`
   （37 以下不存在该权限、未知权限名会被忽略、运行时请求由 SDK 判断把关）。
2. **新增 `LocalNetworkAccess`**：`enforced(sdk)` / `blocked(sdk, granted)` 两条纯规则。权限名
   用字面量而不是 `Manifest.permission.…`——那个常量只在 API 37 的 stub 里存在。
3. **`MainViewModel` 在 `startSyncServer()` 与 `startDiscovery()` 入口过闸**。被挡时置起
   `UiState.localNetworkBlocked`，**不 bind、不跑发现轮询**——否则会空等一整个发现窗口然后报
   「没有发现其他设备」，又是一条关于网络的错误结论。
4. **`MainActivity`** 注册 `RequestPermission` 契约，观察到标志就弹一次系统对话框（每个进程
   一次，避免反复打扰）；结果交给 `onLocalNetworkPermissionResult`——授权后立即拉起刚被挡下的
   服务与发现；拒绝则保留标志、给出可读说明。
5. **`SyncScreen`** 在被挡时改说「没有本地网络权限，同步无法使用……」，并把「立即同步」与
   「关联设备」**置灰**（刷新图标保持可用：重读已存设备列表不碰网络）。
6. **新增截图 `13d-sync-no-local-network`**，让这段措辞和置灰状态可被评审。

### 一个刻意的设计取舍：把 sdk 与授权状态注入进来

Robolectric 在这里跑的是 API 34，该权限根本不存在。如果写成硬编码的
`Build.VERSION.SDK_INT >= 37`，那么「API 37 且未授权」这条分支**既测不到、也永远不会有人真的
跑过**——正是这个项目最怕的那种盲区。所以 `MainViewModel` 的构造参数里加了两个默认值分别为
`Build.VERSION.SDK_INT` 与 `true` 的 lambda：生产行为不变，测试可以把 37 那条分支驱动起来。

### 顺带发现：截图并不是逐字节稳定的

加了截图之后做常规的逐字节比对，8 张关注页截图报了变化——但这一轮没有碰过任何关注页代码。
用 Pillow 算差异包围盒：

| 截图 | 包围盒 | 差异像素 | 最大通道差 |
| --- | --- | --- | --- |
| `07-follow-list` | 26,254 → 30,258 | 4 | 1 |
| `07d-follow-tags` | 26,306 → 30,310 | 4 | 1 |
| `32-follow-tag-editor-large-font` | 5,166 → 313,169 | 2 | 1 |

也就是说：几个像素、单个通道差 **1/255**，是抗锯齿边缘的栅格化舍入噪声，不是语义变化。
`13d` 才是本轮真正的变化（按钮置灰），已逐像素看过确认。

**这条要记下来**：前几轮「64 张逐字节相同」是**概率性证据**，不是不变量。之前认为只有同步页
（活动倒计时）不稳定，现在知道关注页的抗锯齿边缘同样可能在两次运行之间差 1。往后判断视觉回归
应当看包围盒与通道差，哈希相同只能当作「强提示」。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（新增 `LocalNetworkAccessTest` 3 条 + `LocalNetworkGateTest` 4 条 + `SyncRowsTest` 2 条） |
| 仪器测试 | ✅ 65 张截图（新增 `13d`），`13d` 已逐像素确认：红字说明 + 两个按钮置灰 + 刷新可用 |
| Release assembly（R8） | ✅ |
| CI | ✅ `16cecb8`、`2c4fe1e`、`09cdc03` 三次全绿，均**首次推送即通过** |

### 留下的（下一轮候选，按价值排）

1. **其余适配器的消息拼接**：`BilibiliAdapter` 的弹幕失败分支仍是「中文前缀 + 英文尾巴」，
   `DouyuAdapter`/`HuyaAdapter` 的其余 catch 也还在拼 `error.message`。
2. **`DouyinApi.cookieHeader()` 的协商仍吞掉取消**：回退到 `FALLBACK_COOKIE` 是合理的，但它
   也是 `runCatching`，与「取消不是失败」的规则不一致。
3. **大屏/大字号盲区**：2.0× 下 `SpecialFollowRow` 的 86dp 槽位会裁掉名字、
   `MatchingCodeDialog` 的 280dp 固定列会超出窗口且不滚；截图只到 1.5×。
4. **死代码与未用依赖**：`DouyinCategories`、`BilibiliCategories.HOT_ID`、`RecordCollections`、
   `parseManualAddress`、`UiAction.ToggleTheme`、`platform:bilibili` 的 zxing、
   `:app` 的两个 `lifecycle-*-compose`。
5. **发布工程质量**：`mapping.txt` 从未归档、`release.yml` 不跑 lint/test、截图可静默丢失。
6. **截图稳定性**（本轮新增的一条）：可以给 `capture()` 加一个「允许 N 个像素、通道差 ≤1」
   的比较器，把「逐字节」换成「像素级」，否则每次比对都要人工解释噪声。


---

## 第一百一十五轮迭代：一条被证伪的 2.0× 判断，与适配器兜底文案

这一轮的计划是第一百一十四轮清单第 3 条（2.0× 大字号盲区）。结果做成了一半修、一条纠错。

### 纠错：特别关注在 2.0× 下并没有被裁掉

审计的说法是：`SpecialFollowRow` 的槽位是固定 `86dp`，而「56dp 圆环 + 6dp 间隙 +
`labelSmall` 的 32dp 行高 = 94 > 86」，所以 2.0× 下名字会被裁。算术是对的，**前提是错的**。

我按这个判断改了槽位高度（从主题推导行高，86dp 保留下限），并写了一条断言
「名字节点高度 ≥ 31dp」。CI 报回来 **28dp**——正好是 6dp 间隙 + 22dp 行框，也就是
**有效行框等于字号（11sp×2），不是 `lineHeight`（16sp×2）**。按 94dp 的算法改槽位，对
2.0× 是空操作。

然后用新截的 `34-follow-special-huge-font` 直接看：名字是 **`一…`**——**省略号在**。省略号
只在「拿到了完整一行、宽度不够」时才画；被高度裁掉的文字不会画省略号。两处独立测量一致：

| 证据 | 结果 |
| --- | --- |
| fontScale=2.0 下渲染该行 | 名字节点 **28dp**（一整行），槽位有余量 |
| 截图 `34-follow-special-huge-font` | 名字渲染为 `一…`，**是省略不是裁切** |

所以：**槽位高度的改动已撤回，那条按猜测阈值写的断言已删除**，截图保留下来并把注释改成测到的
事实——这里的限制是**水平**方向的（槽位 56dp 宽），与 `29-follow-special-large-font` 在 1.5×
记录的是同一件事（那里约三个字，这里一个字）；这是被接受的取舍：这一行是靠头像认的，名字是
冗余标签，而 `contentDescription` 里带着完整名字供读屏使用。

保留这张截图正是因为判断错了：下一个评审者应该能直接**看见**「省略」和「裁切」的区别，而不是
重新用算术推一遍。

### 完成：适配器兜底错误不再拼接库的英文原文

四个 `roomDetail` 的 catch-all 与 `BilibiliAdapter` 的弹幕失败分支都在拼
`"中文前缀: ${error.message}"`。能走到这些分支的是适配器**没预料到**的异常，它的 message 就是
异常类自己的话——`IndexOutOfBoundsException: Index 3 out of bounds for length 3`，英文、描述
代码而不是用户的处境。用户看到「斗鱼房间信息获取失败: Index 3 out of bounds…」。

五处改为只保留中文前缀，`cause` 照旧带上（排查要用）。这补上了第一百一十三轮 `IOException`
分支之后的另一半：那一轮让网络故障走对了路径，这一轮把剩下的兜底文案也收干净。

### 未做：对话框那半，本轮主动放弃

`MatchingCodeDialog` 是固定 **280dp 宽**、没有高度上限的面板，2.0× 下内容超出窗口会把「取消」
挤到屏幕外。两个理由让这一条必须单独一轮：

1. **它会改变 `SyncDialogSpaceTest` 的前提。** 那个测试的立论就是「body 不滚，所以最后一行必须
   在窗口内」；给 body 加滚动等于换掉被测命题，不是修一个 bug。
2. **同一个改法有过失败记录。** `SyncDialogSpaceTest` 的文件头记着：加 `verticalScroll` 曾让
   Robolectric 空转 60 秒不 idle，改动因此被回退、问题留作开放。

一次失败的尝试会让整个 test job 超时，而本机没有 Android SDK 无法先复现。所以正确的动作是把它
写成一条有前提条件的任务（要有界高度的排布 + 选择器改造 + 「不重新引入空转」的证明），而不是
在别的轮次里顺手带上。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（本轮净删除一条按错误前提写的测试） |
| 仪器测试 | ✅ 66 张截图（新增 `34-follow-special-huge-font`） |
| Release assembly（R8） | ✅ |
| CI | ✅ `681fc74`、`261f6be` 全绿（`12332df`、`a779093` 为纠错前的红灯，见上） |

### 教训

这是本会话第三次照单全收审计结论后被推翻（前两次是 `loadSubCategories` 的「chip 行会闪」与
`release.yml` 的「会拒绝发布 debug 签名」）。三次的形状完全一样：**审计给的是算术，我当成了
测量**。以后凡是「某个尺寸装不下某个内容」的判断，第一件事是把它渲染出来看，而不是先改代码。
这一轮的代价除了两次红灯，还有一次被 CI 抓到的 28dp——那个数字本来可以是第一步。

### 留下的（下一轮候选，按价值排）

1. **`MatchingCodeDialog` 的 2.0× 溢出**（见上，需要前提条件）。
2. **`DouyinApi.cookieHeader()` 的协商仍吞掉取消**：回退到 `FALLBACK_COOKIE` 是合理的，但它
   也是 `runCatching`，与「取消不是失败」的规则不一致。
3. **死代码与未用依赖**：`DouyinCategories`、`BilibiliCategories.HOT_ID`、`RecordCollections`、
   `parseManualAddress`、`UiAction.ToggleTheme`、`platform:bilibili` 的 zxing、
   `:app` 的两个 `lifecycle-*-compose`。
4. **发布工程质量**：`mapping.txt` 从未归档、`release.yml` 不跑 lint/test。
5. **截图比较器**：给 `capture()` 换成「允许 N 个像素、通道差 ≤1」的判定，把人工解释噪声变成
   机械判定（第一百一十四轮已量化过噪声：4 个像素、单通道差 1）。
6. **2.0× 的其余页面**：目前只有首页与关注页有 2.0× 渲染，同步页、搜索页、播放页都停在 1.5×。


---

## 第一百一十六轮迭代：发布流程与截图链路的两处「静默」

第一百一十五轮清单第 4 条，外加同一族里的另一条。共同点：**流程对「什么也没发生」不设卡**。

### 一、发布 workflow：归档 R8 mapping，加一道质量门

`release.yml` 是仓库里唯一会发布产物的流程，之前做两件不该做的事：

1. **不归档 `mapping.txt`**。它是唯一能把混淆后的崩溃栈还原的东西，而且**版本相关**——一份
   mapping 只对应它构建出来的那个 APK。没有它，只有 R8 才会触发的那个崩溃（`proguard-rules.pro`
   里记着的那次，也是 `app/build.gradle.kts` 在无 keystore 时回落到 debug 密钥的原因）在线上
   无法定位。
   现在它与 APK 一起发布在同一个 Release 页面——需要它的人正是拿着那个 APK 崩溃报告的人。
   `release` 变体若没产出 mapping 就直接报错失败（`isMinifyEnabled = true`，没有 mapping 说明
   配置坏了）；`debug` 变体不混淆，但同样生成一个说明文件，让每个 tag 的产物列表形状一致，
   省得有人去分辨「没有 mapping」是「不需要」还是「丢了」。
2. **发布前不跑任何检查**。tag 可以打在一个 CI 红灯的提交上，这边什么都没看。新增
   `Quality gate`：`lintDebug` + `copyRobolectricRuntime` + `test`。任务名照抄 `ci.yml` 而不是
   自己编；`copyRobolectricRuntime` 会把 Robolectric 需要的 `android-all` jar 预置好，少了它
   每个用例都要在运行期下载，慢机器上会因为与代码无关的原因失败。它放在
   「Ensure Android SDK 37.2」**之后**——那一步才导出 `ANDROID_SDK_ROOT` 并安装
   `platforms;android-37.2`，而 lint 一启动就要解析平台。

**必须如实记下：这条改动无法用 CI 验证。** `release.yml` 只由 tag 或 `workflow_dispatch`
触发，两者都会真的产生一个 GitHub Release。本轮能做的只有三项——YAML 能解析（用 PyYAML 验过）、
步骤顺序对（checkout → 标签解析 → JDK → Gradle → SDK → **质量门** → 签名 → 构建 → 校验 →
收集 APK → **收集 mapping** → 发布）、gradle 任务名与 `ci.yml` 逐字一致。第一次真正执行要等
下一个 tag。

### 二、截图链路：三层都容忍「什么也没有」

审计指出：`capture()` 的写盘包在 `runCatching` 里、`adb pull` 以 `|| true` 收尾、上传步骤对空
目录只给 warning。合起来是**一份空的产物目录 + 一个绿色的勾**，而评审者无法把它和「界面没有
变化」区分开。

堵住其中两层：

1. **`capture()` 的写盘（根因）**。两个输出目录仍然各写一次（CI 从共享 Download 目录取，本地
   跑可能只到得了应用自己的目录），但只要**一个都没写成**就断言失败，并把每个目录的失败原因
   拼进消息。顺带检查 `compress` 之后的文件长度——`compress` 返回 false 不会抛异常，空文件
   也是一次丢失。
2. **拉取的计数**。`emulator_suite.sh` 打印 `screenshots_pulled=N`，并且在**其它一切都通过、
   而 N 为 0 时**以 1 退出。只在别处都通过时才断言：真失败时截图缺失是症状，该报的是那个
   失败码。
3. **上传步骤保持 `warn`**，本轮不改并写明理由：那一步是 `if: always()`，用例真的失败时本来
   就可能没有截图；改成 `error` 会让一次失败变成两条错误，把根因埋掉。根因已由第 1 层堵住。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `release.yml` 解析 | ✅ PyYAML 解析通过，12 个 step，顺序已逐项核对 |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿 |
| 仪器测试 | ✅ 66 张截图；**新脚本真的跑了**——日志里 `instrumented=0 smoke=0` 之后是 `screenshots_pulled=66`，检查通过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `99a07a6` 三个 job 全绿（`da27271` 只含 workflow 改动，无法被 CI 覆盖，见上） |
| 本地 shell 语法检查 | ❌ **做不到**：这台机器没有可用的 bash/WSL。改由 CI 实际执行来验证（已完成） |

### 剩下的（下一轮候选，按价值排）

1. **`MatchingCodeDialog` 的 2.0× 溢出**（前两轮记录的前提条件仍然成立）。
2. **`DouyinApi.cookieHeader()` 的协商仍吞掉取消**：回退到 `FALLBACK_COOKIE` 是合理的，但它
   也是 `runCatching`，与「取消不是失败」的规则不一致。
3. **死代码与未用依赖**：`DouyinCategories`、`BilibiliCategories.HOT_ID`、`RecordCollections`、
   `parseManualAddress`、`UiAction.ToggleTheme`、`platform:bilibili` 的 zxing、
   `:app` 的两个 `lifecycle-*-compose`。
4. **截图比较器**：换成「允许 N 个像素、通道差 ≤1」的判定（噪声已在第一百一十四轮量化）。
5. **2.0× 覆盖面**：只有首页、关注页有 2.0× 渲染；同步页、搜索页、播放页停在 1.5×。
6. **`mapping.txt` 的另一半**：`ci.yml` 的 release-assembly job 也产出混淆包，但没有归档
   mapping。价值低于发布路径（没人会安装那个产物），记在这里备查。


---

## 第一百一十七轮迭代：请求层的 lenient 兜底不再吞掉取消

第一百一十六轮清单第 2 条，做的时候发现它不是一处而是一类——四平台共 **26 处**。本轮还有
一次「我改错了、CI 抓住、回退」，以及它带出来的一条真问题。

### 缺陷是什么

`runCatching` 捕获 `Throwable`，而 `CancellationException` 正是其中一个。四个平台模块里几乎
每个网络调用都套在 lenient 形状里（`runCatching { … }.getOrNull()`、`?: 兜底`、
`getOrDefault(…)`），所以吞掉取消不只是丢掉一个错误——它会**替一个已经不存在的调用者去跑
兜底**。三条真实后果：

- `DouyinAdapter.rooms`：分区请求被取消 → `answered = null` → 继续请求推荐 feed（一次多余的
  往返，代表的还是用户早已离开的界面）；
- `DouyinApi.cookieHeader`：被取消的协商被当成「没有 cookie」→ 返回出厂字面量 → 调用方拿着
  一个不可能工作的 cookie 继续发请求；
- 抖音弹幕重连循环：取消后继续重连。

### 怎么修的

新增 `core/network/RunCatchingCancellable.kt`：与 `runCatching` 行为完全一致，只把
`CancellationException` 重抛。放在 `core:network` 是因为四个平台模块都已依赖它，而这条规则的
每一处用例都是请求。这样每个站点是**一词改动**，而不是重写一个 `try`——正因为如此才能把
26 处一次改完，而不是挑三处、留一堆不一致。

**判据（写进了 KDoc）**：只改「lambda 里可能有挂起调用」的站点。纯解析/解码的 `runCatching`
（`parseObject`、`parseToJsonElement`、protobuf 解码、`String(bytes, GBK)`、`socket.close`）
保持原样——那里没有东西可取消。改完后仓里还剩 23 处裸 `runCatching`，全部属于这一类。

### 测试

- `RunCatchingCancellableTest` 四条：成功、普通失败被捕获、**取消被重抛**、`Error` 仍被捕获。
  断言成对是必要的——「把一切都重抛」也能通过取消那条，却会悄悄破坏四个模块的全部兜底。
- `DouyinCancellationTest` 三条：取消 `rooms()` 时**只发一个请求**且抛取消、被取消的 cookie
  协商不被当成「没有 cookie」、**普通失败仍然兜底**。第一条特意同时断言异常与请求数：旧行为是
  **发两个请求并返回一个空页**，只断言异常不足以区分两种实现。

### 两次自我纠错

**一、提交信息说「四个模块」，实际只改了三个。** `a1e5e98` 写着「四个模块里 14 处」，做完全仓
复核才发现**虎牙整个模块没动**、斗鱼还漏了两处签名脚本请求，而实际数字是 19 不是 14。
`059e293` 补齐 7 处，最终 26 处。教训与第一百一十五轮同源：**提交信息里的数字与范围也是断言，
要么数过，要么别写**——这次复核只是一条 grep。

**二、我把判据用反了方向，CI 抓住，已回退。** `b2ba6c8` 把 `SyncController` 里包住
`current.call(...)` 的 `runCatching` 也换了，编译失败：

```
SyncController.kt:545 Suspension functions can only be called within coroutine body
```

我按「请求型 ⇒ 挂起」推断，读完签名才发现反了：`PeerLocator.locate` 是 `suspend`，但它的
`probe` 参数是**非挂起**的 `(DiscoveredPeer) -> Long?`；而 `LanSyncTransport.call` 是**阻塞**
函数（裸 `Socket` + `connect` + `soTimeout`）。`LanSyncHttpTransport.call` 虽然标了 `suspend`，
函数体只是转调这个阻塞版本。原来那句 `runCatching` 能编译，正因为这里根本没有挂起点。
`0c72643` 已回退。

**这次绕路捞出一条真问题**：地址探测在非挂起的 `probe` 里做阻塞 socket 往返，每个候选最多
阻塞 connect+soTimeout，而且协程取消打断不了它。修法是 `probe` 改成
`suspend (DiscoveredPeer) -> Long?` 并把阻塞调用放进 `withContext(Dispatchers.IO)`——独立一轮
的量，已记入待办。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（新增 `RunCatchingCancellableTest` 4 条 + `DouyinCancellationTest` 3 条） |
| 仪器测试 | ✅ 66 张截图，`screenshots_pulled` 检查通过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `a1e5e98`、`059e293` 全绿；`b2ba6c8` 红（编译错误，见上）；`0c72643` 回退后全绿 |
| 全仓复核 | ✅ platform 侧 26 处已转换，剩余 23 处逐条核对为非挂起；`app/src/main` 侧 23 处同样核对过，无挂起站点 |

### 剩下的（下一轮候选，按价值排）

1. **地址探测在非挂起回调里做阻塞 socket 往返**（本轮绕路发现，见上）：需要把
   `PeerLocator.locate` 的 `probe` 改成挂起，并把 `LanSyncTransport.call` 的阻塞调用搬进
   `Dispatchers.IO`。`LanSyncHttpTransport.call` 标着 `suspend` 却在做阻塞 I/O，是同一处病的
   另一半。
2. **`MatchingCodeDialog` 的 2.0× 溢出**：需要先解决 `SyncDialogSpaceTest` 的被测命题
   （立论是「body 不滚」）与历史上那次 Robolectric 空转。
3. **死代码与未用依赖**：`DouyinCategories`、`BilibiliCategories.HOT_ID`、`RecordCollections`、
   `parseManualAddress`、`UiAction.ToggleTheme`、`platform:bilibili` 的 zxing、
   `:app` 的两个 `lifecycle-*-compose`。
4. **截图比较器**：换成「允许 N 个像素、通道差 ≤1」的判定（噪声已在第一百一十四轮量化）。
5. **2.0× 覆盖面**：只有首页、关注页有 2.0× 渲染；同步页、搜索页、播放页停在 1.5×。
6. **`ci.yml` 的 release-assembly 产物也没归档 mapping**（价值低，备查）。


---

## 第一百一十八轮迭代：撤回一条误判，把它的两半钉成测试

上一轮我在记录里留下了一条「真问题」：地址探测在非挂起的回调里做阻塞 socket 往返，取消
打断不了它。这一轮去修它，读完代码发现**两半都错了**，于是本轮改为撤回 + 补上两条本该存在的
测试。

### 错在哪

1. **`PeerLocator` 本来就是按阻塞设计的，而且跑在 IO 上。** 类 KDoc 原文写着「[probe] is
   blocking and is called on [dispatcher]」，`dispatcher` 默认 `Dispatchers.IO`，探测是在
   `locate` 自己 `launch` 的子协程里执行的。上一轮我只看了 `probe` 参数的类型
   （`(DiscoveredPeer) -> Long?`，非挂起）就断定它「在调用者线程上阻塞」——类型不带
   `suspend` 恰恰是这个设计的一部分：阻塞的 connect 无法被取消，把它写成 suspend 只会暗示
   它可取消。
2. **`LanSyncHttpTransport.call` 标着 `suspend` 而函数体阻塞，这一点是对的，但调用方已经在
   IO 上。** `SyncController.syncNow` 整体包在 `withContext(Dispatchers.IO)` 里，KDoc 写明了
   理由正是「阻塞 socket 调用在主线程会抛 `NetworkOnMainThreadException`」；而
   `SyncOffMainThreadTest` 已经证实了从 UI 线程调用不越界。

所以这不是缺陷。**这是本会话第四次「先下结论再读代码」翻车，也是第一次翻的是我自己的结论**，
不是审计的。

### 本轮做了什么

把那条误判转成两条没有被钉住的不变量（`PeerLocatorTest` 从 4 条到 6 条）：

1. **探测永不在调用者线程上运行。** 按线程对象身份断言，不按线程名——名字是约定，身份才是
   要紧的事。这一条值得钉，因为把默认 dispatcher 改掉、或把 probe 改成内联调用，都能编译、
   能通过该文件其余所有用例，**只在真的有对端可找的设备上坏掉**。
2. **探测永远等不到答复时按预算放弃。** `overallBudgetMillis` 是为「连接既不成功也不失败」的
   网络存在的（过滤型路由、半开 NAT 表项）。阻塞的探测无法取消，所以预算是 `locate` 的承诺、
   不是探测的承诺。值得钉的理由：**「预算到点返回」和「探测都跑完了」在观测上是同一件事**，
   只有把 10 秒的探测塞进 300ms 的预算里才区分得开。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（`PeerLocatorTest` 4 → 6 条；300ms 预算那条**没有**出现时序抖动） |
| 仪器测试 | ✅ 66 张截图，`screenshots_pulled` 检查通过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `54c935c`、`a4d3121` 全绿（中间一次 `ci.py wait` 撞上 `WinError 10061`，重试即成功，属于传输层） |

### 教训

上一轮我写「这次绕路捞出一条真问题」，语气是确定的，而它只是**从签名推断出来的**。签名的
权威性远低于实现：`probe` 不带 `suspend` 不等于它在主线程上跑，`suspend` 修饰符也不保证
函数不阻塞——这两条都是我自己在别的轮次里写进注释的结论，却在这一轮忘了先读注释。

规矩补一条：**凡是「某处在错误的线程上做阻塞 I/O」这一类的判断，先去读那个函数/类的实现与
KDoc，再去读调用方的 dispatcher；三者缺一不许下结论**。

### 剩下的（下一轮候选，按价值排）

1. **死代码与未用依赖**：`DouyinCategories`、`BilibiliCategories.HOT_ID`、`RecordCollections`、
   `parseManualAddress`、`UiAction.ToggleTheme`、`platform:bilibili` 的 zxing、
   `:app` 的两个 `lifecycle-*-compose`。
2. **`MatchingCodeDialog` 的 2.0× 溢出**：需要先解决 `SyncDialogSpaceTest` 的被测命题
   （立论是「body 不滚」）与历史上那次 Robolectric 空转。
3. **截图比较器**：换成「允许 N 个像素、通道差 ≤1」的判定（噪声已在第一百一十四轮量化）。
4. **2.0× 覆盖面**：只有首页、关注页有 2.0× 渲染；同步页、搜索页、播放页停在 1.5×。
5. **`ci.yml` 的 release-assembly 产物也没归档 mapping**（价值低，备查）。


---

## 第一百一十九轮迭代：删死代码与依赖，并修掉它暴露的一处关停竞态

第一百一十六轮清单第 3 条。删除本身没有可断言的运行时行为，靠 CI 编译全部模块验证；
中途一次红灯反而暴露了一处真的生产缺陷。

### 一、删掉三处死代码与两个未用依赖

每一条都先 grep 过全仓（含测试源码集），确认没有读取者：

| 删掉的东西 | 证据 |
| --- | --- |
| `platform/douyin/DouyinCategories.kt`（54 行） | 真实分区表是 assets JSON，由 `DouyinCategoryCatalog` 解析；该 object 只有自己的声明 |
| `core/sync/RecordCollections.kt`（78 行） | 同上，只有自己的声明 |
| `PeerAddressBook.parseManualAddress` | 界面从来没有「手动填写地址」入口（第一百一十轮改提示文案时确认过）；连 `InetAddress` 的 import 一起删 |
| `platform:bilibili` 的 `libs.zxing.core` | 该模块里出现的 `qrcode` 全是 B 站 passport API 路径与一个本地 `QrCode` 数据类；`com.google.zxing` 引用为 0，二维码是 `:app` 的 `QrCodeRenderer` 画的 |
| `:app` 的 `lifecycle-runtime-compose` + `lifecycle-viewmodel-compose` | `collectAsStateWithLifecycle`、`LocalLifecycleOwner`、`androidx.lifecycle.*compose` 引用全部为 0；ViewModel 走 `ViewModelProvider(this, factory)` |

顺手记一笔 `parseManualAddress` 内部的痕迹：它最后一行是
`if (InetAddress.getByName(trimmed) != null) A else A`——两个分支完全相同，而 `getByName`
要么返回非 null 要么抛异常，条件永远为真。这函数从来没被认真跑过。

**清单里两项经核实不能按「死代码」处理，需要更正**：

- `BilibiliCategories.HOT_ID`：生产代码无读取者，但 `BilibiliCategoriesTest` 有两处用
  它——一处断言常量等于 `"0:0"`（没价值），一处拿它跑 `idsOf` 解析（有价值）。删它要连带
  改测试，那是「改测试」而不是「删死代码」。
- `UiAction.ToggleTheme`：`MainViewModel` 有处理分支、`MainViewModelTest` 有三条用例。
  它可能只是**界面上没有发出者**，那是「UI 缺一个入口」，同样是另一件事。

### 二、CI 红了：`stop()` 之后还服务了一个请求

删死代码那一提交红灯，失败的是 `core:sync` 的
`stopping the server makes it unreachable`（断言 `stop()` 之后的请求必须失败，偶尔成功）。
**根因在生产代码，不在测试**：

`stop()` 把 `running` 置 false 并 `close()` 监听 socket。但关闭一个「另一线程正阻塞在
`accept()`」的 socket 时，内核要么让 `accept` 抛 `SocketException`（常见），要么**把刚好撞
上来的连接交给它**。后一种情况下 `accept` 返回了一个客户端，循环随后照旧
`serve(client)`——于是在已经请求关停之后又服务了一个请求。

这与 `SyncOffMainThreadTest` 里记录的现象同源（`close()` 之后 connect 探针仍能落地），但那次
记录把它归为「不是 `stop()` 的 bug」。**它不是：关停的语义是「从此刻起不再服务」，而当时的
实现是「再多服务一个」。**

修法：`accept()` 之后先检查 `running`，为 false 就直接关掉这个客户端并退出循环。

对这样一个「前台一变就停服务」的应用来说，这条竞态的真实后果是：解除配对之后，一个晚到一瞬
的对端请求仍然会得到回应。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（`3e4043a` 红，`060b54d` 修复后全绿，含那条曾经偶发的用例） |
| 仪器测试 | ✅ 66 张截图，`screenshots_pulled` 检查通过 |
| Release assembly（R8） | ✅ |
| CI | ✅ `3e4043a` 红（见上）；`060b54d` 修复后三个 job 全绿 |
| 删除依据 | ✅ 五项逐个 grep 过全仓（含测试源码集），无读取者 |

### 剩下的（下一轮候选，按价值排）

1. **`MatchingCodeDialog` 的 2.0× 溢出**：需要先解决 `SyncDialogSpaceTest` 的被测命题
   （立论是「body 不滚」）与历史上那次 Robolectric 空转。
2. **截图比较器**：换成「允许 N 个像素、通道差 ≤1」的判定（噪声已在第一百一十四轮量化）。
3. **2.0× 覆盖面**：只有首页、关注页有 2.0× 渲染；同步页、搜索页、播放页停在 1.5×。
4. **`UiAction.ToggleTheme` 是否需要 UI 入口**（本轮核实出的事实，需要产品判断）。
5. **`ci.yml` 的 release-assembly 产物也没归档 mapping**（价值低，备查）。


---

## 第一百二十轮迭代：截图比较器——把人工判断变成可重复的判定

第一百一十九轮清单第 2 条。前几轮我一直用「逐字节相同」当「界面没变」的证据，而第一百一十四
轮已经量化出这个说法值多少：**同一份代码两次运行**，八张关注页截图里有四张在抗锯齿边缘差
1/255（最多 14 个像素）。字节相同是**强提示**，不是不变量——「0 张变化」是概率，不是证明。
而每次我都是手工跑一遍 Pillow 算包围盒，再把结论抄进记录。

### 做了什么

`.github/scripts/compare_screenshots.py`：

- `changed` 只在「差异像素 > `--max-pixels`」**或**「任一通道差 > `--max-delta`」时成立，其余
  报 `noise` 并附具体数字——评审者看到的是**被容忍了什么**，而不是被告诉「没有变化」；
- 默认 **64px / 通道 2**：观察到的噪声最多 14px、通道 1，留四倍余量；而真实变化（本轮验证用例
  是按钮置灰）是 **12658px / 通道 161**，两个阈值不可能互相混淆；
- 新增渲染只列出、不判失败（加渲染是有意的改动）；缺文件与变化都判失败；退出码 0/1。

### 一个刻意的结构：判定与解码分开

`stats` 与 `classify` 是纯函数，`--self-test` 用合成像素在**正反两个方向**断言（容差内通过、
容差外失败、以及「一片浅差异靠像素数也算变化」），Pillow 改成惰性导入。

这样做的直接原因很实际：CI 上 `pip install pillow` 会被 Ubuntu 24.04 的 PEP 668
（externally-managed-environment）拦住。分开之后，CI 不需要任何图像库就能**每次都验证判定
本身**——而这正是最不该漂移的部分：一个「什么都算噪声」的比较器比字节哈希更糟。

### 本轮验证

| 路径 | 结果 |
| --- | --- |
| `--self-test`（有 Pillow） | ✅ ok |
| `--self-test`（`python -S`，无 site-packages 因而无 Pillow） | ✅ ok |
| 真实对比 r114 vs r114b | ✅ 1 changed（`13d`，12658px/delta 161，包围盒正好是那两个按钮）+ 8 within noise，退出码 1 |
| 真实对比 r111 vs r114 | ✅ 0 changed + 1 new，退出码 0 |
| self-test 反向验证 | ✅ 把比较器改成「什么都算噪声」，立刻报两条 FAILED（`colour change`、`layout`）——证明它不是空转 |
| CI | ✅ `b8e3e47` 三个 job 全绿；日志里可见 `compare_screenshots self-test: ok` |

顺带一个观察：`r111 → r114` 的对比是 **0 noise**，而 `r114 → r114b` 是 8 张噪声。同一台
runner、同一份渲染代码，两次结果不同——进一步说明这是栅格化的偶发舍入，不是某个页面的固有
属性。

### 剩下的（下一轮候选，按价值排）

1. **`MatchingCodeDialog` 的 2.0× 溢出**：需要先解决 `SyncDialogSpaceTest` 的被测命题
   （立论是「body 不滚」）与历史上那次 Robolectric 空转。这是清单里最后一个用户可见的缺陷。
2. **2.0× 覆盖面**：只有首页、关注页有 2.0× 渲染；同步页、搜索页、播放页停在 1.5×。现在有了
   比较器，加渲染的评审成本低了。
3. **`UiAction.ToggleTheme` 是否需要 UI 入口**（需产品判断）。
4. **`ci.yml` 的 release-assembly 产物也没归档 mapping**（价值低，备查）。
5. **把比较器接成 CI 的基线对比**：需要一个稳定基线（仓库内的 PNG 会带来二进制变更噪声，
   拉上一次运行的 artifact 需要 token）。目前它是「人手里的工具」，不是自动门禁。


---

## 第一百二十一轮迭代：关联设备对话框在 2.0× 下不再把按钮推到屏幕外

清单里最后一个用户可见缺陷。前两轮我一直在绕开它，理由是「要先解决 `SyncDialogSpaceTest` 的
被测命题」与「历史上加 `verticalScroll` 让 Robolectric 空转过 60 秒」。这一轮把两个理由都读完
了，发现它们都成立但都不构成阻挡。

### 缺陷

对话框的**宽度**是固定的（那是 `AlertDialog` 内在测量 hang 的绕法，KDoc 里写着），但**高度**
跟着内容走。2.0× 下标题、说明、输入框、本机码那行和两个按钮加起来超过窗口，`Surface` 就比窗口
高——取消与关联被排在对话框自身下边界之外：**仍在语义树里**（`assertExists` 会通过），渲染出来
还被裁一半，但落在任何窗口之外，唯一出路是返回手势。

### 修法

`Surface` 加 `heightIn(max = 窗口高度 × 0.9)`（用窗口比例而不是 dp 常量——固定数字正是短屏上
会坏的东西），内容**整体**可滚。

**为什么滚整个内容而不是「body 可滚 + 按钮钉底」**：后者更好用，但「带 `weight` 又可滚的子项」
正是历史上那次空转的形状。需要一次滑动才能点到的按钮，远好过点不到的按钮。

**关于那 60 秒空转的真因**：`SyncDialogSpaceTest` 自己的 KDoc 已经写明了更好的解释——
`pairingCodeSecondsLeft > 0` 时 `SyncScreen` 的倒计时 `LaunchedEffect` 会 `delay(1_000)` 循环，
永远不 idle。第三十七轮的双向排查也证实「带 weight 的滚动列」在同一个窗口里是**能 idle 的**。
所以那一轮把锅记在 `verticalScroll` 头上，很可能记错了对象。

### 测试：4 条 → 5 条

- 两条原有断言改成「先 `performScrollTo` 再断言在对话框内」——body 可滚之后，「最后一行在框
  内」是关于**滚动位置**的说法，不再是关于首帧的；
- 新增 `the dialog keeps its actions reachable at 2x`：断言对话框不高于窗口，且取消/关联
  `performScrollTo` 后 `assertIsDisplayed`。

新增那条的核心是**「可达」不等于「存在」**：`assertExists` 分不出这两种情况，而缺陷恰恰是
「存在但不可达」。旧形状下这条用例的两半都会红——前半 `heightDp <= 470` 直接失败，后半
`performScrollTo` 找不到可滚祖先会抛。

### 我自己制造并修掉的一次错误

更新测试文件时我用脚本「重排 import」，脚本把 `package` 行当成正文挪到了 import 之后 ——
Kotlin 直接一片 `Syntax error: Expecting a top level declaration`。按
`package → import → 正文` 重新拼装修好（`6dfe9c6`），并顺手把类 KDoc 改成现在的实情：它原本
还写着「body 不滚」和「加 scroll 导致空转所以回退」，而这一轮恰恰加了滚动。

又一条同类教训：**用脚本改源码结构时，先想清楚哪些行是「头」哪些是「正文」**；这次是把
`package` 归错了类，代价一次红灯。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿，`SyncDialogSpaceTest` 5 条（含 2.0× 那条） |
| **Robolectric 空转** | ✅ **没有发生**：`Instrumented tests` 与 `Build & test` 用时正常 |
| 截图 | ✅ 用新比较器对比 r114b：0 changed / 0 missing / 1 new（`34`）——对话框更改对已渲染页面像素中性，符合预期 |
| CI | ✅ `b55d801` 红（我的 import 排序错误）、`6dfe9c6` 修好后全绿 |
| Release assembly（R8） | ✅ |

**没有加「对话框在 2.0× 下」的截图**，理由值得记：渲染对话框需要按文本点击（harness 只有
`clickDescription` / `longClickText`），而 2.0× 下「关联设备」按钮本身已滚出视野；即使点到了，
对话框里必定有两个可滚容器，`scrollToText` 用 `hasScrollAction()` 定位会歧义。一张拍不出按钮的
图会被误读成「还是坏的」，不如不拍。**这一轮的证据是测试，不是渲染**——这一点必须写在记录里，
否则下一个评审者会以为漏了。

### 剩下的（下一轮候选，按价值排）

1. **harness 支持「按文本点击 + 指定可滚容器」**：这样上面那张对话框渲染才拍得有意义。属于
   测试工具改进，价值中等。
2. **2.0× 覆盖面**：只有首页、关注页有 2.0× 渲染；同步页、搜索页、播放页停在 1.5×。
3. **`UiAction.ToggleTheme` 是否需要 UI 入口**（需产品判断）。
4. **`ci.yml` 的 release-assembly 产物也没归档 mapping**（价值低，备查）。
5. **把比较器接成 CI 基线门禁**：需要稳定基线（仓库内 PNG 会带来二进制噪声，拉上次 artifact
   需要 token）。目前它是「人手里的工具」。


---

## 第一百二十二轮迭代：补三张 2.0× 渲染，并修掉搜索行在 2.0× 下的名字丢失

清单第 2 条（2.0× 覆盖面）。此前只有首页与特别关注条有 2.0× 渲染，同步、搜索、播放三个页面
停在 1.5×。这一轮补上三张，结果是两个页面没问题、一个有真缺陷。

### 三张新渲染与它们的判决

| 渲染 | 判决 |
| --- | --- |
| `35-sync-huge-font` | ✅ 可以。六位码清晰，副标题按预期省略，底栏五个标签**完整**（放大看确认不是被裁）；卡片文字被底栏压住是滚动列表的常态 |
| `36-search-huge-font` | ❌ **真缺陷**：主播名被压成一个省略号——`…` 与 `旭…` |
| `37-player-huge-font` | ✅ 可以。返回/设置/刷新/全屏四个图标、名字+人数一行、两行标题换行、已关注/分享/弹幕一行、弹幕列表都正常 |

### 缺陷与修法

搜索行的「名字 + 观看数」原来是一个 `Row`：观看数保持固有宽度，名字用
`weight(1f, fill = false)` 让位。320dp 下那片文字区只有约 120dp，2.0× 时「眼睛图标 + 12.9万」
就要 100dp，名字只剩 11dp。

名字是这一行**唯一说明「谁在直播」**的信息，观看数是次要的，所以让次要的换行：
`Row` → `FlowRow`，放不下时观看数独占第二行。

`itemVerticalAlignment` 显式写成 `CenterVertically`——`FlowRow` 默认 Top，而 `Row` 原来居中，
不写这一句会让「仍然一行」的那些行整体上移一两个像素。

### 比较器当场否掉了我的一个说法

提交信息里我写「1.0× 下两者仍在同一行」，并说「这处改动是否只影响 2.0×，由比较器对 r122
验证」。比较器给出 **3 changed**：

```
CHANGED  11c-search-bilibili.png: 22430px  (1.0×)
CHANGED  25-search-large-font.png: 18385px (1.5×)
CHANGED  36-search-huge-font.png:  41025px (2.0×)
```

逐张看过之后判定是**净改善**，并据此更正了注释：

- 1.5× 下「嘉然今天吃什么」原本被截成 **「嘉然…」（七个字只剩两个）**，现在完整显示、观看数
  换到第二行；
- 1.0× 下同一行也一样（`11c` 里的「嘉然今天吃什么」），代价是那一行高 16dp；
- 2.0× 下「一条小团团」「旭旭宝宝」完整显示，`◎12.9万` 独占一行。

所以这不是「只在大字号下换行」的分支，而是「**放不下就换行**」，1.0× 遇到长名字同样生效。
注释已按实情重写（`2c51970`）。

这是**新比较器第一次当场抓住我的错误结论**——上一轮做它的理由，这一轮就兑现了。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿 |
| 仪器测试 | ✅ 69 张渲染（本轮 +3：`35`/`36`/`37`） |
| 比较器 | ✅ r122 → r123 报 3 changed，逐张复核后确认是改善；其余 66 张 0 changed |
| CI | ✅ `acbba55`、`f7f0298`、`2c51970` 三次全绿 |
| Release assembly（R8） | ✅ |

### 剩下的（下一轮候选，按价值排）

1. **harness 支持「按文本点击 + 指定可滚容器」**：这样「关联设备对话框在 2.0×」才拍得出有意义的
   渲染（上一轮记过为什么跳过）。
2. **底栏在 2.0× 下的实测数据**：本轮靠放大截图确认标签完整，值得换成一条断言（`NavigationBar`
   的固定高度在 1.5× 时曾在平台 tab 上出过问题）。
3. **`UiAction.ToggleTheme` 是否需要 UI 入口**（需产品判断，仍未定）。
4. **`ci.yml` 的 release-assembly 产物也没归档 mapping**（价值低，备查）。
5. **把比较器接成 CI 基线门禁**：需要稳定基线与 token。


---

## 第一百二十三轮迭代：切换直播间时，正在飞的弹幕属于上一个房间

用户报告：**「切换直播间但弹幕没有切换，上一个直播间的弹幕显示在当前直播间了」**。这是本会话
第一次由真实报告驱动的修复，而不是审计清单。

### 根因

房间切换时该做的两件事都做了：`openRoom` 会把 `UiState.danmaku` 清空，overlay 也早已拒绝
「重新动画」旧条目（`newDanmakuSince` 的 seq 回退检测，第一百零八轮加的）。漏掉的是第三件事
——**overlay 自己已经放到屏幕上的标签没人清**。

`flying` 是 overlay 自己的 `mutableStateListOf`，而 `animatedSoFar` 记录的是「已经动画过
什么」。两者不是一回事，房间切换时只刷新了后者。三个后果出自同一条遗漏：

1. 旧房间的弹幕继续横穿新房间，直到各自飞完（最长约 8 秒）——正是报告看到的；
2. `laneAvailableAt` 仍被这些标签占着，`chooseLane` 对新房间的头几条返回 `null`；
3. 而 `animatedSoFar` 是在整批动画**之后**才推进的，于是那些「没被排上队」的消息被标记成
   已动画却从未显示——**永久丢失**。这一条比报告的症状更糟，而且没人能看见。

### 修法

`DanmakuMessage` 本来就自带 `roomKey`（收集器打的），所以不需要新参数：以「流」为键加一个
`LaunchedEffect`，在房间变化时 `flying.clear()` 并把泳道时间表归零。

键取 `messages.lastOrNull()?.roomKey`：缓冲区被清空到新房间第一条到达之间那个 `null` 也是一次
变化，所以清空恰好发生在需要它的时刻。**不按 `messages` 做键**——那条 effect 每条消息都会
重跑，在那里清会把泳道调度每次到达都抹掉。

### 测试

`DanmakuOverlayRoomSwitchTest`：冻结时钟手动推帧，先让「上一条」真的进入 `flying`（断言
`assertExists`，不用 `assertIsDisplayed`——新放的标签停在右边界外被裁掉，那是另一回事），
再模拟「缓冲区清空 → 新房间第一条」，断言旧标签消失、新标签出现。

**这条测试确实有判别力**，不需要再跑一次反向验证：`flying` 里的条目只有两条出路——被清空，
或动画跑完（`onFinished`）。时钟冻结且只推进 4 帧，8 秒的飞行不可能结束，所以修复前
「上一条」必然还在。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（新增 `DanmakuOverlayRoomSwitchTest`） |
| 仪器测试 | ✅ 69 张渲染，无变化（overlay 不参与静态渲染） |
| Release assembly（R8） | ✅ |
| CI | ✅ `51a458d` 三个 job 全绿，首次推送即通过 |

### 一个观察

这条缺陷在审计清单里**从未出现过**，尽管它就在 `DanmakuOverlay` 里，而我在第一百零八轮正是
为这个文件写过 `newDanmakuSince` 和 8 条测试。当时的注意力全在「哪些消息算新的」，没有问
「哪些消息该消失」——状态机的**出边**从没被检查过。

写记住这一点：**只看「新数据怎么进来」的测试，看不见「旧数据怎么出去」**。

### 剩下的（下一轮候选，按价值排）

1. **`DanmakuPanel`（竖屏列表）的同类检查**：它读 `state.danmaku`，切换房间后列表被清空，但
   `rememberLazyListState()` 的滚动位置会从上一个房间带过来。清空后只有一条消息时位置会被夹紧，
   看起来正常——但没有测试钉住"切换房间后列表从尾部重新开始"。属于同一处「出边」盲区。
2. **harness 支持「按文本点击 + 指定可滚容器」**：这样「关联设备对话框在 2.0×」才拍得出有意义的
   渲染。
3. **底栏在 2.0× 下的实测数据**换成断言。
4. **`UiAction.ToggleTheme` 是否需要 UI 入口**（仍需产品判断）。
5. `ci.yml` 的 release-assembly 产物没归档 mapping（价值低）。


---

## 第一百二十四轮迭代：删掉没有任何界面发出的 `ToggleTheme`

用户问「这个有啥用吗，没用就删掉」。查清之后确认：**没用**。

### 它是什么，为什么没用

`UiAction.ToggleTheme` 是「点一下循环 跟随系统 → 深色 → 浅色 → 跟随系统」的单按钮动作，
注释里写着这是照参考客户端的做法。但设置页早就是**三选一的选择器**，发的是
`SetThemeMode(mode)`（`SettingsScreen.kt:134`）。全仓 grep 的结果：`ToggleTheme` 只有两处
引用——`MainViewModel` 的处理分支，和 `MainViewModelTest` 里的一条用例，**没有任何界面发出
它**。它属于旧设计（单按钮切换）的遗留物，而它当年促成的三态设计现在已经由选择器表达。

### 删了什么

1. `UiAction.ToggleTheme` 的声明；
2. `MainViewModel` 里那段 `when` 分支（含它那句「像参考客户端那样循环」的注释）；
3. 循环测试 `theme toggle cycles through all three modes and persists`。

**覆盖不减**：删除前确认 `an explicit theme choice is persisted` 已经覆盖 `SetThemeMode` 的
持久化；循环测试里仍有价值的部分——三种模式各自以独立名字（`system`/`dark`/`light`）落盘，
所以选择器的位置能熬过重启——改写成针对 `SetThemeMode` 的 `every theme choice is persisted
under its own name`（循环三种模式，断言 state 与 store 两半）。

顺带把 `SetThemeMode` 的文档从「设置主题**循环**位置」改成「显式设置主题」：循环已经没有
实体了，留着这句就是又一处文档与代码相反。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 全仓 grep | ✅ 除新写的那句说明性注释外，`ToggleTheme` 已无引用 |
| `:app:lintDebug` | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（删除一条、改写一条，净覆盖不减） |
| 仪器测试 | ✅ 69 张渲染，无变化（主题由状态驱动，删除一个未发出的动作不动渲染） |
| Release assembly（R8） | ✅ |
| CI | ✅ `1d28629` 三个 job 全绿 |

### 一条被撤回的下轮计划

上一轮我把「`DanmakuPanel` 切换房间后滚动位置的同类检查」列为下一项。这一轮先核实了：房间切换
时缓冲区被清空，列表只剩一条消息，`LazyColumn` 会把越界的旧位置夹紧到 0，而 `atBottom` 是从
布局推导的（`lastVisible >= totalItems - 2`），夹紧之后自然为真——**没有可达的缺陷**。写一条
无法失败的测试只是摆设，所以撤回该计划并记在这里，免得下一轮又去翻同一块地。

### 剩下的（下一轮候选，按价值排）

1. **harness 支持「按文本点击」**：这样「关联设备对话框在 2.0×」才拍得出有意义的渲染（第
   一百二十一轮的修复目前只有测试证据）。本轮试到一半撤回了，因为与删除动作混在一起不聚焦。
2. **底栏在 2.0× 下的实测数据**换成断言（第一百二十二轮靠放大截图确认过标签完整）。
3. **`ci.yml` 的 release-assembly 产物也没归档 mapping**（价值低，备查）。
4. **把比较器接成 CI 基线门禁**：需要稳定基线与 token。


---

## 第一百二十五轮迭代：试图给对话框补一张 2.0× 渲染，三次失败后撤回

第一百二十四轮清单第 1 项。目标是把第一百二十一轮的对话框修复从「只有测试证据」补成「也有
渲染」。结论是**做不到，至少不是这样做到**，本轮以一次撤回结束。

### 三次尝试与各自的失败

| # | 做法 | 结果 |
| --- | --- | --- |
| 1 | 冻结时钟下调 `performScrollToNode` 再点击 | instrumented **撞 900s 上限**（退出码 124），只写出 28 张渲染；release smoke 也跟着失败（模拟器被拖死） |
| 2 | 放开时钟滚动+点击，之后重新冻结 | 70 张渲染全部写出，但 `38` 是**纯色 703 字节**——正是本文件历史上 `17-player` 那张空白图的签名 |
| 3 | 点击后保持时钟自由 | 仍然是纯色 |

第 1 次的诊断是对的，而且是这个文件早就写明的：`scrollToText` 那段注释说「冻结时钟下滚动
是可能永远不返回的抓帧」，因为惰性列表的滚动落在帧边界上，`waitForIdle` 没有时钟可推进。
把 `clickText` 改成同样的顺序后，900s 超时消失、70 张渲染齐全。

第 2、3 次说明**根因不在时钟**。最可能的解释是根节点选错：对话框是另一个窗口，而 `capture` 用
`composeRule.onRoot()` 取根，两窗口组合下它拿到的那个根没有内容，于是 `captureToImage` 得到纯色
图——被文件里既有的「单色即空白」断言拦下（这条断言本身就写对了）。

**但这条解释还没被证实，而且有一个反例**：`32-follow-tag-editor-large-font` 拍的是关注页的长按
面板，那也是一个独立 surface（`ModalBottomSheet`），它渲染得好好的。所以「第二窗口」这个说法
不够，真正的区别还没找到——可能在于 `Dialog` 与 `ModalBottomSheet` 的宿主方式不同，也可能在于
`onRoot()` 在两种情况下选中了不同的根。下一轮要做的第一件事是把这个区别测出来，而不是直接改
`capture`。

### 为什么撤回而不是继续

要让这张渲染成立，得先改 harness：`capture` 需要能指定根（按 tag，或在 `isRoot()` 列表里挑
目标窗口）。那是 harness 自身的一次改造，而这张渲染**不是承重证据**——第一百二十一轮的修复
有测试（`the dialog keeps its actions reachable at 2x`），渲染只是补充说明。按本项目已经用过
几次的规矩：**不为非承重证据反复烧 CI 周期**。

撤回范围：`clickText` 参数、它的应用块、`38-sync-matching-code-huge-font` 这条渲染。其余
（三张 2.0× 渲染、搜索行 `FlowRow` 修复）不受影响。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 撤回后 CI | ✅ `83d73da` 三个 job 全绿（`b0c716e`/`406586a` 为第 2、3 次尝试的红灯） |
| 渲染张数 | ✅ 回到 69 张，与前几轮一致 |
| `:app:lintDebug` / 单测 / R8 | ✅ 全绿 |
| 净代码改动 | 零——本轮唯一的产出是这份诊断 |

### 教训

第 1 次的错误（冻结时钟做滚动）**本来可以避免**：同一个文件里就有一段注释解释了为什么不能。
我当时是把 `scrollToText` 的写法当成「另一种参数」，没有读它的注释。第 2、3 次则是把
「首帧没画出来」当成时钟问题，而它其实是**根节点选错**。

下一次动这张渲染，第一步应该是：先用实验确认 `onRoot()` 在「页面 + Dialog」与「页面 +
ModalBottomSheet」两种组合下分别选中哪个根（后者已知能拍成功），再决定 `capture` 要不要加
「指定根」的能力。**先解释差别，再改工具。**

### 剩下的（下一轮候选，按价值排）

1. **`capture` 与第二窗口**（上面那条诊断的直接续作）：先测出 `Dialog` 与
   `ModalBottomSheet` 在 `onRoot()` 下的差别，再让任何弹出表面都能进渲染。价值不止这一张。
2. **底栏在 2.0× 下的实测数据**换成断言（第一百二十二轮靠放大截图确认过标签完整）。
3. **`ci.yml` 的 release-assembly 产物也没归档 mapping**（价值低，备查）。
4. **把比较器接成 CI 基线门禁**：需要稳定基线与 token。

---

## 第一百二十六轮迭代：审查发现的一处静默数据丢失，与同步服务的四个边界

用户要求「审查代码和功能，看看还有什么可以优化调整的」。通读之后，显式缺陷大多已在前面百轮
里修掉；剩下的集中在两类：**并发**，和**只增不减的资源**。

### 关注列表的读-改-写没有锁

`FollowStore` 的 `toggle` / `toggleSpecial` / `setTags` / `updateSnapshot` / `reorder` 是同一个形状：
读 `records()`、算出新表、整表写回。`FollowStore` 与 `FollowRecordSet` 里**没有任何锁**
（grep `synchronized` / `Mutex` / `Atomic`，零命中）。

两个写者分属不同线程，都不是假设出来的：

* **UI 线程**——点星标、改标签、拖动排序；
* **同步服务的连接线程**——`SyncEngine.applyPayload` → `FollowSyncTarget.apply`。

后写者用自己读到的旧底稿覆盖先写者，整个变更从内存和磁盘一起消失。用户看到的是
「点了星标没反应」。同一轮里 `CredentialStore` 是同一个 bug 的第二个实例（登录状态）。

值得记的是：`UserPreferences.update` **早就为同一类 bug 加过 `updateLock`**，注释也把原因写透了。
但锁加在最后一步，而读-改-写的前两步在锁外。同一个推理、同一个 bug 类别，修了一个没修另一个。

### 更靠上的一处：合并的底稿也不稳

给 `FollowRecordSet` 加锁之后，写测试时才发现在 `SyncEngine.applyPayload` 里
`snapshot()` 到 `apply()` 之间同样是裸露的。**`apply` 本身原子并不够——合并所依据的底稿也必须稳定**，
否则一份从旧底稿算出的合并结果会覆盖掉中间发生的本地修改。

所以 `SyncTarget` 加了 `locked()`，让「读 → 合并 → 写」整体进入目标的锁。

第一版测试直接调 `apply(fromPeer)` 并断言「只有房间 2 是变更」，CI 报
`expected:<1> but was:<2>`。**错的是断言**：`apply` 接收的是**已合并**的集合，直接喂原始 payload
会绕过合并。改成走真实的 `applyPayload` 后通过。

### 四个边界

| 位置 | 问题 | 改法 |
| --- | --- | --- |
| `SyncHttpServer` | 每连接一线程且无上限；局域网内并发连接可打到 `pthread_create` 失败 | 4 个许可，超出直接 `close()` |
| `LanSyncTransport.readLine` | 无长度上限（服务端有）。配对扫描会把码发给整个 /24，任一台机器回一个不含换行的流就能 OOM | 与服务端同样 8 KB |
| `TtlCache` | `entries` 与 `inFlight` 都只增不减（`inFlight` 按 key 永久留一个 `Mutex`，生产者抛异常时连 TTL 都救不了） | LRU 上限 256；`inFlight` 按引用计数，最后一个等待者离开才移除 |
| `buildPullPayload` | 每次请求构造**全部**分片再丢掉，消耗 N 个 sequence 才发 1 片 | 只编码请求的那一片 |

另外两处凭据处理：六位配对码改用 `SecureRandom`（它是配对的唯一凭据，普通 PRNG 可预测）；
`sharedSecret` 比较改用 `MessageDigest.isEqual`（常数时间）。

以及两处收紧：删掉 `proguard-rules.pro` 的 `-keep class com.livehub.platform.** { *; }`
（四个适配器全是直接 `new`，assets 里两个 JS 包也不引用 `Packages` / `Java.type`；
release CI 当场验证通过）；lint 从 `:app:lintDebug` 改为全模块 `lintDebug`
（`core:sync` 与 `platform:*` 此前**完全没跑过** lint）。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（新增 `FollowStoreConcurrencyTest`、`TtlCache` LRU 与 inFlight 泄漏、分片序号） |
| 仪器测试 | ✅ |
| Release assembly（R8，已删 `-keep`） | ✅ |
| CI | ✅ `b9e92eb` 三个 job 全绿 |

### 剩下的（下一轮候选）

1. **`app/build.gradle.kts` 里的 `error += "TouchTargetSizeCheck"`**（下面一轮处理）。
2. `MainViewModel` 的 2159 行：切法是同步相关的 8 个方法连同 `syncInFlight` /
   `syncServerJob` / `lastAutoSyncAtMillis` 一起抽出，但这是重构不是修复，应单独一轮。
3. `PictureInPictureIssue` lint 警告：建议补 `setAutoEnterEnabled` 与 `setSourceRectHint`。

---

## 第一百二十七轮迭代：那条「48dp 守卫」是假的，而运行时两种度量都救不了它

第一百二十六轮审查时注意到一条警告：`UnknownIssueId: Unknown issue id "TouchTargetSizeCheck"`。
顺着查下去，`app/build.gradle.kts` 里那行 `lint { error += "TouchTargetSizeCheck" }` 的注释写着
「Compose 自己的 lint 检查知道这条规则」，承诺守卫本项目栽过两次的那条线。**这个承诺是假的。**

查证（不猜）：

* CI 一直在报 `UnknownIssueId`，即 Gradle lint 不认识这个 id；
* 在 `androidx/androidx` 全仓搜该 id 是 **0 命中**，而同一次搜索里真实存在的
  `UnrememberedMutableState` 是 **15 命中**（说明搜索本身有效）；
* 它其实是 Android Studio **visual lint** 与 Google **Accessibility Test Framework** 里的
  分析器名字——也就是真正会打印 "Touch target size too small" 的那些工具，不是 lint 的 issue id。

所以那行配置十轮以来一个字都没拦过。它守护的正是第六十一轮（`size(32.dp)`）与
第六十五轮（`size(48.dp).padding(8.dp)`）栽过的线。

### 三次尝试，两种运行时度量，全部失败

| # | 度量 | 结果 |
| --- | --- | --- |
| 1 | `boundsInRoot`（布局尺寸） | **12 处误报**：Material 的 `FilterChip` 布局 36dp、`Switch` 52x32dp，都是设计尺寸而触摸范围是 48dp |
| 2 | `touchBoundsInRoot`（触摸尺寸） | 五个页面全过——但「测试的测试」那条用例失败：**32dp 的 IconButton 也报 48dp** |
| 3 | `touchBoundsInRoot` + 手写 `clickable` 探测 | 仍然失败：**手写的 32dp clickable 也报 48dp** |

第 3 次给出了定论：Compose 会把**任何**带点击语义节点的 `touchBoundsInRoot` 规范化到最小触摸尺寸，
它恒等于 48dp。作为度量它永远不可能失败——那条运行时测试是**真空的**，无论代码怎么写都通过。
（这也修正了一个旧认识：那两个历史 bug 其实是**视觉**尺寸问题，不是可点击性问题——
Material 本来就把它们都撑到了 48dp 可点击。原注释把它们记成触摸尺寸问题，也不准确。）

### 改法：守卫写成源码检查

删掉真空的测试，改为 `.github/scripts/check_touch_targets.py`，逐条检查 `IconButton`：

1. 必须传 `modifier`（Material 默认 state layer 只有 40dp）；
2. `modifier` 里的字面量 `size` 必须 ≥48dp；
3. `modifier` 里不许有 `padding`（第六十五轮那种：外层 48dp、padding 里的 clickable 只有 32dp）。

接在 `check_assert_order.py` 之后、编译之前。与它同样的定位：**一个已经犯过两次、在源码里便宜可查、
但无法表述成运行时属性的错误**。

它顺带找出六处没有显式尺寸的 `IconButton`（Material 默认 40dp）：首页「刷新」、搜索页
「清空」「搜索」、同步页「刷新」「解除关联」「重新扫描」。Material 让它们可点，所以这不算不可用，
但项目另外八处都是 48dp，相邻页面上两种按钮尺寸不是任何人的决定，已统一。

用两种历史形状做对照验证过：`size(32.dp)` 与 `size(48.dp).padding(8.dp)` 都被抓到；
`size(48.dp)`、`align(...).size(48.dp)`、命名常量、多行写法全部通过。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 新脚本本地对照 | ✅ 两种历史形状被抓，四种合法写法放行 |
| `lintDebug`（全模块） | ✅ 0 error，`UnknownIssueId` 警告消失 |
| JVM 单元测试 | ✅ |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `ac77a30` 三个 job 全绿 |

### 教训

**「测试的测试」这条用例三次否决了我的方案，而且是唯一一个做到这件事的东西。** 第 2、3 次
它直接报「扫描没找到任何违规」——如果没有它，第 2 次的真空测试会带着全绿的 CI 通过，
并成为下一个十年的假守卫，与 `TouchTargetSizeCheck` 那行一模一样。

具体到方法：**给度量写断言之前，先用一个已知的坏输入验证它会失败。** 这一轮我在猜「哪种尺寸属性
是对的」上花了三次 CI，而如果第一次就把「故意做小」的样本放进测试，两次能省掉。

另一条：查清一个 id / API 是否存在，要用**有对照的**搜索。第一轮 web 搜索给出的答案互相矛盾，
而「在 androidx 里搜到 0 命中、同一个搜索里搜已知存在的 id 有 15 命中」是决定性的。

### 剩下的（下一轮候选，按价值排）

1. **`PictureInPictureIssue`**：lint 建议补 `setAutoEnterEnabled(true)` 与 `setSourceRectHint(...)`。
2. **`MainViewModel` 拆分**（见第一百二十六轮第 2 条）：重构性质，单独一轮做。
3. **`ci.yml` 的 release-assembly 产物没归档 mapping**（价值低，备查）。
4. **把比较器接成 CI 基线门禁**：需要稳定基线与 token。

---

## 第一百二十八轮迭代：播放器两处「首次组合的值」，mDNS 一处键空间错配

从遗留清单开始，但两条都被**自己的查证推翻**了，先记这两条，因为它们改变了清单：

* **`core:data` 覆盖不薄**。我在第一百二十六轮的审查里记了「只有 1 个测试文件」，
  实际那 1 个文件里有 18 条用例，把 `withRetry` / `isRetryable` / `classified` 的每个分支
  都钉了（4xx 不重试、429 重试、取消原样抛出、中文消息保留……）。当时只数了文件数。
* **mapping 已经归档了**。`release.yml` 早就在收 R8 mapping，缺了就报错失败，并把它附到
  GitHub Release。只有 CI 那个**不发布**的 release job 没归档，而记录里多次注明那一个
  「价值低（没人会安装那个产物）」。

于是转向通读播放器。

### 一、暂停中切换清晰度，画面会自己播起来

`LivePlayer` 的 `LaunchedEffect(url, isHls)` 无条件 `player.play()`。而 `paused` 是
`state.playerPaused`，切换清晰度或线路时**只有 url 变**：这个 effect 重跑，
`LaunchedEffect(paused)` 却因为 key 没动而不重跑。

于是用户暂停 → 切清晰度 → 画面立刻开始播，而 `PlayerScreen.kt:497` 的角标条件
（`!compact && paused && effectiveVariant != null`）还写着「已暂停 · 双击继续」。
画面与角标互相矛盾。

改法：装载新 URL 后按 `paused` 决定 pause 还是 play。

### 二、`onFatalError` 拿到的是首次组合的 variant

监听器挂在 `LaunchedEffect(player)` 上，而 `player` 是无 key 的 `remember`，所以监听器
**只注册一次**，闭包持有首次组合传入的 lambda。文件里已经为此把 `attempt` 套了
`rememberUpdatedState` 并写了原因，但两个回调没套。

调用点那个 lambda 不是稳定引用，它捕获了 `variant`：

    onFatalError = { error ->
      if (error.startsWith("http://") && !variant.url.startsWith("http://")) …
    }

切换清晰度后，监听器手里的仍是旧 variant，于是「要不要走 http 降级」是用**上一个流**判断的。
这正是 `PlaybackAttempt` 当初引入时要消灭的那类张冠李戴，只在外层又出现一次。
改法：两个回调同样走 `rememberUpdatedState`。

### 三、mDNS：拿两种不同的标识符做比较

注册时实例名是 `LiveHub-<deviceId>`，TXT 里另有人类可读的 `deviceName`（「Xiaomi 13」）。
`onServiceResolved` 把后者存进 `DiscoveredPeer.deviceName`，而 `onServiceLost` 却用

    managers.entries.removeAll { it.value.deviceName == info.serviceName }

比较「Xiaomi 13」与「LiveHub-12345」——两个不同的键空间，**永不相等**。结果 `managers`
只增不减，`known()` 一直报告已经离开的设备。

它只在一种情况下「看起来能用」：TXT 缺 `deviceName` 时，解析路径会拿 `serviceName` 兜底当
显示名，那时两边才碰巧相同。改法：从实例名取回 deviceId 再按 key 移除，前缀提成常量。

### 四、后台刷新：一个房间一次写入 → 一次写入

`FollowRefreshWorker` 逐房间调用 `updateSnapshot`，而每次 `persist` 都会**重编码整个设置记录**
并交给 DataStore。一百个关注 = 每轮一百次全量编码 + 一百次写，每三十分钟一次。

这与 `recentRooms` 封顶的理由是同一个（注释原话「every other settings write re-encodes it」），
那边封长度，这边封次数。新增 `FollowStore.updateSnapshots`，一次 mutate 应用全部；
`updateSnapshot`（单房间）改为委托给它，规则只有一份实现。

顺带修掉一处隐性问题：原先用 `filterNot { … } + updated` 重写会把记录搬到列表末尾，现在是
`copy`，位置稳定。

### 我又犯了一次键空间的错

新加的批量用例里断言 `store.records().any { it.key == gone.key && it.deleted }`，CI 报失败。
错的是测试：`gone.key` 是 **Streamer** 键（`douyu:3`），记录键是 `room:douyu:3`。

**这与我这一轮刚在 `onServiceLost` 里修掉的，是同一类错误。** 同一个概念在一份代码里有两套
键表示，代价是每次都要想一遍用的是哪套。短期改法是把区别写进注释；真要消除得让记录键不再
与 `Streamer.key` 长得相似。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（新增批量刷新的两条边界） |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `e160f94` 三个 job 全绿 |

### 剩下的（下一轮候选，按价值排）

1. **`PictureInPictureIssue`**：仍然不做。它是设备行为，模拟器截图测不出，盲改会拿 README 的
   主功能冒险。要做就先在真机上确认当前显式 `enterPictureInPictureMode` 的转场到底有多差。
2. **`MainViewModel` 拆分**（见第一百二十六轮第 2 条）：重构性质，单独一轮做。
3. **同步页「可配对设备」不会消失**：`PeerDiscovery` 的 `Flow` 只发「发现」不发「离开」，
   所以设备走掉后仍留在列表里，直到 `SyncController.stop()`。要修得改接口（加一个 lost 事件），
   不只是修 `onServiceLost`。
4. **把比较器接成 CI 基线门禁**：需要稳定基线与 token。

---

## 第一百二十九轮迭代：http 降级的地址会盖掉新选的线路

上一轮清单第 3 项（可配对设备不消失）要改 `PeerDiscovery` 的接口才能修，收益是「离开页面前
列表偏旧」；先放下，转去看别处，结果在播放器里找到一处会**播错内容**的缺陷。

### 一、降级之后换线路，画面还是旧的

`PlayerScreen` 的 `httpFallbackUrl` 只按房间 `remember`：

    var httpFallbackUrl by remember(state.room?.key) { mutableStateOf<String?>(null) }
    val effectiveVariant = variant?.let { current ->
      httpFallbackUrl?.let { fallback -> current.copy(url = fallback) } ?: current
    }

它记录的是「解析出的地址在 TLS 上过不去，改用同一个地址的 http 形式」那次降级。切换清晰度或
线路时 `selectQuality` 会换掉 `selectedVariant`，但这个降级值不重置，于是**新的 variant 被旧
variant 的降级 URL 覆盖**：界面上新线路的 chip 已经选中，实际仍在播上一条。

可达性：虎牙同时是「需要 http 降级」（其 CDN 主机名里的下划线过不了 TLS SNI）与「有线路轴」
（`preferredLine` 是它的 CDN 轴）的那个平台，所以「降级之后换线路」在真实使用里走得到。

改法：`remember` 的 key 加上 `variant?.url`。降级本身不改变 `variant`，所以降级结果留得住；
真正的切换才会重置——那正是旧 URL 失效的时刻。

### 二、三处把「取消」记成「失败」

`MainViewModel` 里三处 `runCatching` 包了**可挂起**的调用，会吞掉 `CancellationException`：

| 调用 | 吞掉取消的后果 |
| --- | --- |
| `syncController.pairByCode` | 配对要扫十秒网段，用户离开屏幕即取消；状态里留下「配对失败」 |
| `syncController.syncNow` | 把「离开应用」记成「同步失败」 |
| `bilibiliAuth.poll` | 把「用户按了取消」记成「这轮轮询没结果」 |

这正是 `RunCatchingCancellable` 的文档写明要避免的写法（「it runs the fallback on behalf of
nobody」），项目里其他六十余处已经遵守它。三处改为 `runCatchingCancellable`；`finally` 仍在
两条路径上释放标志位，所以取消不会把按钮卡住。

### 三、这一轮读过但没改的

* **`DanmakuOverlay`**：车道在帧时钟上排队、房间切换清空、真空风险（快照在动画创建*之后*
  推进）都已有注释与对应处理。唯一小瑕疵是拖动「显示区域」时已飞出的弹幕仍停在旧车道，
  但它们不会被裁剪、最多八秒就自然消失，**不值得改**。
* **`SettingsScreen` 的图片缓存**：`Dispatchers.IO` + 针对「块内没有挂起点」的 `runCatching`
  有注释说明，正确。
* **风险模式扫描**：主源码 `GlobalScope` 0 处、`!!` 强制解包 0 处；4 处 `Thread(...)` 全是命名
  守护线程，其中同步服务的两处本轮已有并发上限；2 处 `lateinit` 都是 Android 标准写法
  （Application 的 container、Activity 的 viewModel）且各有注释。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿 |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `2127380` 三个 job 全绿 |

### 关于「还要不要继续改」

到这里，通读已经覆盖了 `core:*`、`platform:*`、`:app` 的全部主源码与主要测试，逐轮修掉的都是
可复现的具体缺陷。**剩下的两类都不该盲改**：

* **需要设备验证的**：PiP 转场（见上）。
* **结构性的**：`MainViewModel` 的 2159 行。它要拆的是同步相关的约二十个方法与六个字段，
  接近七百行；调用方是 `onAction`，拆完对外行为不变，所以测试能兜住，但它**不是缺陷**，
  是一次纯粹的重构。第一百二十六轮记过切法（同步面整体抽出，连同 `syncInFlight` /
  `syncServerJob` / `lastAutoSyncAtMillis` / `appForeground` / `discoveryJob` /
  `pairingCountdownJob`），那应该是一次明确决定要做的重构轮，而不是审查的副产品。

在没有新缺陷可修的情况下继续「顺手优化」，风险大于收益：这个仓库的注释密度说明每一处
折中都是想过之后写下的，改动它的理由应当是发现它错了，而不是它还能换个写法。

### 剩下的（下一轮候选，按价值排）

1. **`MainViewModel` 拆分**：明确决定后再做，见上。
2. **`PictureInPictureIssue`**：先在真机上量一次转场，再决定。
3. **同步页「可配对设备」不会消失**：改 `PeerDiscovery` 接口，加 lost 事件。
4. **把比较器接成 CI 基线门禁**：需要稳定基线与 token。

---

## 第一百三十轮迭代：同步面整块搬出 `MainViewModel`（一次明确决定的重构）

前两轮的「剩下的」里都写着同一件事，但都压着没做：`MainViewModel` 的同步面该拆，而它不是
缺陷。这一轮用户明确说了「按那个切法做」，于是它成了这一轮唯一的事。

### 切法兑现成数字

上一轮记的是「约二十个方法与六个字段，接近七百行」。实际量出来：

| 项目 | 数量 |
| --- | --- |
| 搬走的方法 | 21 个 |
| 搬走的字段 | 6 个（`syncInFlight`、`syncServerJob`、`lastAutoSyncAtMillis`、`appForeground`、`discoveryJob`、`pairingCountdownJob`） |
| 一并搬走的 | `shouldAutoSync`、`AUTO_SYNC_MIN_INTERVAL_MILLIS`、两个发现轮询常量 |
| 搬走的行数 | **568**（含 KDoc） |
| `MainViewModel` | 2280 → **1719** 行（净减 561） |
| 新文件 `SyncSurface.kt` | **706** 行 |

「接近七百行」偏大了，量出来是 568。这不影响当初的决定，但记录里出现过两个数，就该说清哪个
是数出来的。

### 这一刀为什么切得干净

三条边界是量的，不是感觉的：

1. **字段的读者全在搬走的代码里。** 六个字段逐个 grep，唯一的例外是 `onCleared`——它现在
   调 `sync.shutdown()`，里面的三行与原收尾逐条对应（取消倒计时、取消发现、停服务器）。
2. **状态只有一个。** `_state` 以构造参数传进 `SyncSurface`（类里叫 `state`），不是复制。
   两份 `UiState` 会是 bug，不是架构。
3. **生命周期不变。** `viewModelScope` 作为 `scope` 传入，所以所有协程仍然随
   `ViewModelStore.clear()` 一起结束；线程约定也没动（入口都在主线程，`unpair` 仍先 hop 到
   `Dispatchers.IO` 再发布状态）。

### 「行为不变」是怎么核对的

不是靠读一遍觉得像。搬完之后跑了一个脚本，把原文件的每一条非空行拿去新文件里对：

| 检查 | 结果 |
| --- | --- |
| 原文件非空行 | 2170 |
| 在新文件里找不到逐字副本的行 | **50** |
| 这 50 行 | 7 行是注释（类与构造器的旧句、`[navigate]` 与 `[leaveSyncScreen]` 的跨类引用、两处删掉的分区标题），43 行是同一批机械替换：`_state` → `state`、`viewModelScope.launch` → `scope.launch`、`private fun` → `fun`（8 个方法现在由 ViewModel 调用）、9 处 `sync.` 转发、`SetAutoSync` 的三行折进 `setAutoSync()` |

另外逐条确认了两处**顺序**没有动，因为顺序在这里就是行为：

- 离开同步页：仍然「先 `leaveSyncScreen()`（此时 `state.screen` 还是 `Sync`）、再改 screen」；
- 进入同步页：仍然「先改 screen、再 `enterSyncScreen()`」。

`autoSyncWanted` 与 `applyAutoSyncPolicy` 都读 `state.screen`，把顺序写反就是另一个行为，而
现有测试对这两条只有间接覆盖。

搬运本身由脚本按行号切片完成，每一片都断言首行与末行——第一次跑就中止了，因为我按「每个函数
以 `  }` 结尾」写了断言，而 `addressIfListening` 是单表达式函数，没有那个 `}`。断言拦住的是
我，不是文件。

### 补一条此前一条都没有的守卫

`onCleared` 的收尾（取消倒计时与发现、停服务器）此前没有任何测试：它只能由
`ViewModelStore.clear()` 触发，而测试里从来没有建过一个 store。这一轮恰好把它挪进了
`SyncSurface.shutdown()`，于是补了 `clearing the ViewModel takes the server down`：把
`MainViewModel` 放进真的 `ViewModelStore`，用 `ViewModelProvider` 取出来，然后 `store.clear()`。
`onCleared` 是 `protected`（Kotlin 的 override 默认继承基类可见性），这条路径是唯一不需要
改产品代码可见性就能走到它的办法。

### 搬代码时读到的一句错注释

`UserPreferences` 的类注释写着「`MainViewModel.unpair` 不在后台 dispatcher，所以解除配对要在
主线程做一次阻塞读和两次阻塞写」。从 `2c3735c`（把三处主线程工作挪走）起这句话就不成立了：
`unpair` 整段都在 `Dispatchers.IO` 里。改成如实描述——不阻塞主线程是**调用点**的属性，不是
`saveTrustedPeers` / `savePeerAddresses` 这两个方法的属性。

这不是本轮改出来的缺陷，但它就在搬走那段代码的注释旁边，且已经错了若干轮，记在这里。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 逐行核对（2170 行，50 行预期差） | ✅ |
| `assert-order`、`touch-targets` 源码检查 | ✅ 本地通过 |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ 全绿（新增 1 条 `onCleared` 守卫） |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `eddfcd7` 三个 job 全绿 |

### 记在案上的

- **重构也要有度量。** 「搬了多少、留下多少、原文件的每一行去了哪」三个数都是脚本给的；
  这个规模上，目测只能证明「看起来对」。
- **记录里的估算会变成下一轮的依据。** 「接近七百行」让这一轮的预期偏大，实际 568。候选
  清单里的数字应当当场量。
- **切完仍是 1719 行。** 这一轮没有把「文件小了」说成「变简单了」：搜索、关注、播放各自
  仍是一刀，而且同样要先有明确决定，不能当审查的副产品。

### 剩下的（下一轮候选，按价值排）

1. **`PictureInPictureIssue`**：仍要真机量一次转场，见第一百二十九轮。
2. **同步页「可配对设备」不会消失**：改 `PeerDiscovery` 接口，加 lost 事件。
3. **把比较器接成 CI 基线门禁**：需要稳定基线与 token。
4. **`MainViewModel` 的下一步**：搜索（`submitSearch` 一族）、关注（`refreshFollowStatus`
   一族）、播放（`openRoom` / `selectQuality` / 弹幕）各是一刀，每一刀都要先有「明确决定」。

---

## 第一百三十一轮迭代：折叠头部从「定时收起」改成「跟手收起」

用户在真机上试刚发的 v0.22.0，贴在关注页的反馈是：「下滑时突然上面的收起来，感觉滑动很快」。

### 缺陷：折叠比手快

第九十八轮引入、第一百零二轮抽成组件的这个折叠是二值的：`onPreScroll` 里任何一次拖过 6px 就把
`visible` 置 false，`AnimatedVisibility` 再用 160ms 把整块头部收掉。两件事叠在一起：

1. **触发太早**：6px 远低于触摸阈值，手指刚动就折——这是「突然」。
2. **速度不是手的**：关注页头部在真机上约 200dp，160ms 收完约 1250dp/s；那 160ms 里列表本身
   还在按手指（或惯性）滚动，两段位移相加，就是「滑得很快」。

### 改法：折叠的距离 = 手势的距离

- 状态从布尔变成 `collapsedPx`（0 = 展开，越接近测到的高度越收起），`onPreScroll` 按 delta
  累加，并把**用掉的那部分返回给列表**（消费）。一像素手势要么折头部、要么滚列表，不会同时
  发生——这是「跟手」的全部含义。
- `CollapsibleHeader` 的高度 = 测到的高度 − `collapsedPx`；内容按同一距离 `graphicsLayer`
  上移并被 `clipToBounds` 裁掉，看起来是滑进顶边而不是被压扁。
- 完全收起后不再组合内容：语义树里没有它的文字（两屏原有的「折起来」断言照旧成立）。
- `hasScrolled` 仍只给「收起」把关；展开不设门槛，否则折起的头部在列表回到顶部后回不来。

### 这个改法自己先摔了一跤

第一版量高度用的是 `Modifier.height(fullHeight)`。外层此时只有 `remaining` 高，`height` 会被
父约束夹到 `remaining`；`onSizeChanged` 把夹过的值写回 `fullHeight`，下一帧又少一截——60dp
的拖动会把整块头部折完。

抓到它的不是手势用例，而是这一轮新加的组件用例：`expected:<140.0> but was:<0.0>`。改成
`requiredHeight`（忽略父约束）后，内层始终按完整高度测量。

这是本轮最值得记的一条。**我两次都把手势当成嫌疑人，真正错的是产品代码里的一次自反馈。**

| 轮次 | 我当时的判断 | 实际原因 |
| --- | --- | --- |
| 红 1 | 「拖动末尾的 fling 把剩下的头部折完了」 | 自反馈：量到的是被裁过的高度 |
| 红 2 | 「停 500ms 还不够，速度仍非零」 | 同上（停多久都没用） |
| 红 3 | 换成直接驱动 `onPreScroll` —— 数字第一次开口说话：`140 vs 0` | 定位到 `height` 被父约束夹住 |

判决依据应当是**数字**，不是对失败模式的猜测。手势用例里混着 slop、fling 与时钟，数字对不上
时很难判断是谁的错；组件用例把这三样都拿掉，剩下的就是代码。

### 决策表

`headerVisibleAfterDrag`（布尔进、布尔出）换成 `collapsedAfterDrag`（像素进、像素出），8 条：
向上拖 40px → 折 40；已折 180 再拖 80 → 200（夹在高度）；已折 165 向下拖 40 → 125；已折 10
向下拖 40 → 0（夹在展开）；列表没动过 → 不折；列表在顶部向下拖 → 照常展开；零增量 → 不变；
还没测到高度 → 不动。

### 用例

- 两屏各两条手势用例：拖动改成从窗口中心到顶部（320dp）。折叠按比例之后，对着单张卡片拖只会
  折卡片那么高，测的就不是接线了。
- 组件用例：200dp 头部 + `LazyColumn`，直接 `onPreScroll(-60dp)`，断言消费量正好 60dp、头部
  高度正好少 60dp、内容仍在语义树里。

### 截图

`01d-home-header-collapsed` 与 `07f-follow-header-collapsed` 变了：同一个手势现在先折头部、
再滚列表，列表偏移少了头部那么高。69 张全部下载、哈希表逐行看过，两张变化的打开确认过——折叠后
网格贴在顶边、没有空隙、没有半截头部。除此之外没有意外的重复。

顺带发现一处**不属于本轮**的：`16-settings-logged-in` 与 `15-settings` 逐字节相同。查过
fixture（只设了 `bilibiliLogin.loggedIn = true`，没有滚动），登录卡片在首屏折叠线以下，所以
这张「已登录」的渲染其实什么都没证明。留作候选，修法是给它加 `scrollToText`。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 纯函数决策表 | ✅ 8 条 |
| 手势用例（两屏 × 折起/展开） | ✅ |
| 组件用例（消费量 / 高度 / 内容仍在） | ✅ |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `9c1f753` 三个 job 全绿 |

（`da4ad4a`、`29d8799` 是同一轮的两次红灯，均已被 `9c1f753` 取代。）

### 记在案上的

- **「突然」和「很快」是同一个 bug 的两个面**：触发阈值与动画时长各自看都合理（6px 防误触、
  160ms 在 Material 范围内），合在一起却让内容比手快四倍。判断标准应当是「位移是否由手势
  给出」，而不是这两个参数各自「像不像」。
- **组件级用例比手势用例更会说话**：它拿掉了 slop、fling 与时钟，失败时剩下的是代码。
- 第九十八轮的教训（不要从布局反推）仍然成立：新实现读的是 `delta` 与自己维护的
  `collapsedPx`，从不读 `firstVisibleItemIndex`。

### 剩下的（下一轮候选，按价值排）

1. **折叠手感仍要真机确认**：能自动化的都自动化了，但「跟手」是触觉。
2. **`16-settings-logged-in` 没有证明任何东西**：加 `scrollToText` 滚到登录卡片。
3. **`PictureInPictureIssue`**：仍要真机量一次转场。
4. **同步页「可配对设备」不会消失**：改 `PeerDiscovery` 接口，加 lost 事件。
5. **把比较器接成 CI 基线门禁**：需要稳定基线与 token。

---

## 第一百三十二轮迭代：小窗与画中画，两个开关

用户：「添加小窗和画中画设置项，还有其他各种优化」。这一轮做前半句——两个开关各自改变一个
已有的决定——后半句按证据挑，见末尾。

### 两个开关

| 设置 | 默认 | 关掉之后 | 生效点 |
| --- | --- | --- | --- |
| 小窗播放 | 开 | 离开播放页即停止播放 | `MainViewModel.minimizePlayer` |
| 画中画 | 开 | 离开应用不再缩成系统小窗 | `PictureInPicture.shouldEnter` + `MainActivity` |

默认都是「开」，因为那就是加开关之前的行为：默认关会在升级时把功能从所有已安装设备上悄悄
拿掉，而这两件事（角落继续播、离开应用继续播）都是用户主动选的观看行为。

### 画中画不是加一个布尔

第一百二十六/一百二十九轮的记录里写着「盲改 `setAutoEnterEnabled` 会进一个空白 PiP 窗口」，
这一轮按那条记录做：

- `setAutoEnterEnabled` 是**模式**，平台会记住。只 arm 不 disarm，房间关掉之后再按 Home 仍会
  进一个空白小窗。所以 `shouldEnter` 把开关也算进去，`MainActivity` 在 `lifecycleScope` 里
  收集它，**每次翻转都重设参数**——开房、关房、解码失败、开关关掉四条路都会走到。
- API 31+ 由系统进入，`onUserLeaveHint` 在 armed 时直接返回（两条路同时开只会互相抢）；
  26–30 没有这个参数，仍走 `onUserLeaveHint`。
- 补上 lint 一直报的 `setSourceRectHint`：`PlayerScreen` 用 `onGloballyPositioned` 把画面在
  窗口里的矩形报给 Activity（竖屏 / 全屏 / 小窗三种布局各不相同），离开播放页时清空。
  没有矩形就不设 hint——伪造一个比不设更糟。

### 小窗关掉 = 停止

`minimizePlayer` 在开关关掉时直接 `closePlayer()`：同一套收尾（取消播放与弹幕、清空房间、
回到进入播放页之前的屏幕）。要紧的是**只留一条路径**：返回手势、播放页的返回键、左缘右滑都
经过 `minimizePlayer`，所以不存在「关掉了却还能从另一条路留下小窗」。

### 顺带：一张什么都没证明的截图

`16-settings-logged-in` 与 `15-settings` 逐字节相同（第一百三十一轮记下的候选）：登录卡片在
折叠线以下，那张「已登录」什么都没证明。加 `scrollToText = "账号"` 才真的拍到登录态。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 画中画策略（7 条） | ✅ |
| 设置页两个开关（4 条） | ✅ |
| 偏好持久化与离开播放页的行为（3 条） | ✅ |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `8cab1ac` 三个 job 全绿 |

同一轮的两次红灯，都是编译期：`4adbe4f`（`onVideoBounds` 加在了 `PlayerScreen` 上，而画面那层
`Box` 在 `PlayerContent` 里）、`e9067f7`（测试里多写了一条不存在的
`androidx.compose.ui.test.onNode` 导入）。中间的 `15eb332` 是预防性改动——把 `apply` 里的成员
引用换成 lambda——不是失败原因。

### 记在案上的

- **`PlayerScreen` 只是一个壳**：真正的布局在 `PlayerContent` 里。把回调加在壳上、用在内容里，
  编译器只会说「unresolved」——这一次的失败与第一百三十一轮的折叠一样，教训都是「先找到代码
  在哪一层」。
- 画中画的参数是**模式**，不是请求；「设过一次」与「一直有效」是两件事，凡是模式都要想清楚
  谁负责关掉它。

### 没做的（下一轮）

1. **画中画只能真机验**：进小窗时源矩形是否就是画面、关掉开关后按 Home 是否真的不进、关掉
   房间后再按 Home 会不会进空白小窗——模拟器的 PiP 转场不可靠。
2. 「各种优化」的第三条：同步页「可配对设备」不会消失（要改 `PeerDiscovery` 接口加 lost 事件）。
3. 折叠手感的真机确认（第一百三十一轮候选）。

---

## 第一百三十三轮迭代：横屏的两个出口

用户：「查看界面和功能，看看还有哪些地方可以优化调整的」。审计出十二条，挑最贵的一条开工——
播放页点「全屏」之后没有任何控件能退出全屏。它和第一百零四轮记下的「横屏设置抽屉退不出」是同一个
洞的两半。

### 缺陷是什么

1. **「全屏」是单向门。** 竖屏点右侧「全屏」→ 窗口真的转成横屏（`SENSOR_LANDSCAPE`）→ 而这时
   `isLandscape` 变真，两个「退出全屏」入口同时消失：侧栏 `showFullscreenToggle = !landscapeWindow`，
   顶栏箭头按 `landscapeWindow` 分支改成「返回」，点下去是 `MinimizePlayer`（缩成小窗）。想回竖屏
   播放页没有任何控件，把手机转回竖屏也没用——窗口被按钮锁着，而释放锁的唯一标志
   `manualFullscreen` 就是按钮自己写的那一个，没有任何入口能清掉它。用户手里只剩「缩成小窗 → 再点
   小窗」，一次误触要多两步才回得来。
2. **横屏设置抽屉不认返回键。** 抽屉开着时按返回，事件落到 `LiveHubRoot` 的 `BackHandler`，变成
   「缩成小窗」：抽屉不理、播放页走了。而 `PlayerScreen` 不随小窗销毁（一次调用点、三种尺寸，就是
   为了不重建解码器），`showSettings` 于是活过了抽屉的宿主，下次展开时自己弹回来。

### 为什么会这样

同一个 `landscapeWindow` 布尔描述了两件不同的事：**用户自己转的手机**（没有竖屏布局可回，所以
「返回」应该是离开播放页）和**按钮请窗口转的横屏**（竖屏播放页就在那里，所以「退出全屏」必须是
它）。两个入口都是在只有第一种情况存在的年代写的（`938ce47` 横屏即全屏）；第一百零六轮
（`2cfdcd5`）给按钮加了转屏请求，从此第二种情况成立，而那两条条件没跟着改——从窗口上它们看不出
区别。

两个测试各自只挡住了一半，合起来仍是零：`PlayerChromeTest` 那条「landscape window 把出口放在顶栏」
是把 `landscapeWindow = true` 手写进布局的，于是它把「用户转的手机」测了两遍；`PlayerOrientationTest`
里点「全屏」→ 点「退出全屏」那条，窗口是 320×640 的竖屏、测试窗口不会真的旋转，所以那里的
`landscapeWindow` 始终是 false。

抽屉那条更早就被记下来了：第一百零四轮「留下的」第 1 条，诊断一字不差（`BackHandler` 只在
`!isLandscape` 时启用，而抽屉只在 `isLandscape` 出现），当时的修法是换 `ModalNavigationDrawer` +
`ModalDrawerSheet`——「能一次解决三条」，但会改宽度与形状、且没有截图基线，于是放了 29 轮。

### 怎么修的

判据抽成纯函数，与 `playerOrientation` 放在一起：它们读同一个标志，回答同一个问题的两面。

    internal fun fullscreenExitReturnsToPortrait(landscapeWindow, manualFullscreen) =
      manualFullscreen || !landscapeWindow

`PlayerContent` 的参数从 `landscapeWindow` 换成这个结论（`exitReturnsToPortrait`，默认 true，所以
竖屏渲染与截图 harness 的调用点都不动），三处判断改成读它：顶栏箭头的文案与行为、侧栏
`showFullscreenToggle`、`PlayerScreen` 里那个返回键。按钮请来的横屏于是有三条出路——顶栏「退出
全屏」、侧栏「退出全屏」、系统返回键，三者都是 `onFullscreenChange(false)` →
`manualFullscreen = false` → 请求 `UNSPECIFIED` → 窗口转回竖屏。

抽屉那条**没有**按第一百零四轮的建议换组件：需要的只是「返回键关掉它」，一个
`BackHandler(enabled = showSettings && isLandscape && !compact)` 就够，而换 M3 的
`ModalNavigationDrawer` 会改掉 42% / 320dp 的宽度与圆角、且没有截图基线可比。真正要一起改的是状态
的生命周期：`LaunchedEffect(compact)` 现在把 `showSettings` 和 `manualFullscreen` 一起复位，小窗不再
是「抽屉还开着」的存档点。

`landscapeWindow` 这个参数**删掉**了——它只喂那两个判断，留一个「只用来派生默认值」的参数比换名字
更不诚实。`PlayerChromeTest` 的 `render` 跟着改名，原用例拆成两条。

### 用例

- `PlayerOrientationTest`：判据表 4 条（竖屏 / 点下去到窗口转过来那一帧 / 按钮请来的横屏 / 用户
  转的横屏）。
- `PlayerChromeTest`：两条横屏各钉一侧——用户转的（顶栏 返回、侧栏无开关、点下去离开房间）与按钮
  请来的（两个出口都在、点下去不许离开房间、必须传 `false` 释放锁）。
- 新增 `PlayerLandscapeTest`：真的 `-land` 配置 + `LiveHubRoot`（返回键归 `PlayerScreen` 一层，
  `PlayerContent` 拿不到它）。三条：抽屉开着时返回只关抽屉、不离开房间；抽屉关着时返回照旧缩小；
  绕一次小窗回来抽屉不会自己弹开。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 判据表（4 条） | ✅ |
| 横屏 chrome（改写 1 条、新增 1 条） | ✅ |
| 横屏返回键（3 条，新文件） | ✅ |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `b039c51` 全绿 |

### 截图

69 张全部下载、哈希逐行比过。变化 3 张：`15b-settings-about`、`15c-settings-cache`、
`16-settings-logged-in`。**这三张不是本轮改的**：本轮只碰了 `PlayerScreen` / `PlayerOrientation`
与三个测试文件，而 `SettingsScreen` 在 r131 到 HEAD 之间只有一个提交动过（`4adbe4f`，第一百三十二轮
新加的两张播放卡片），页面因此变高、同一个滚动锚点落到更低的位置——`15c` 的 r133 版开头是「后台
刷新」，r131 版开头是屏蔽词的最后三行，内容一致、偏移不同。本轮在 320×640 的竖屏渲染里**不可见**，
与预期一致：它只改横屏窗口与返回键。

### 记在案上的

- **同一个布尔描述两件事，是这一轮的全部根因。** `landscapeWindow` 在只有一个生产者时是对的；第二个
  生产者（转屏请求）出现后，它变成「两个状态共用一个名字」，而代码里没有任何地方会因此报错——只有
  用户会。
- **测试覆盖的不是「功能」，是「我写得出来的那个调用」。** 手写 `landscapeWindow = true` 的用例看
  起来很针对，它证明的却是布局在那个入参下的行为，而不是哪个状态会产出那个入参。能钉住后者的只有
  「按钮点下去之后窗口真的转了」，那需要 `-land` 配置，不是一个参数。
- 第一百零四轮记下这条时给的修法比需要的重。**记录里的「代价」值得下一轮再算一遍**：29 轮之后真正
  需要的只是一个 `BackHandler`。

### 没做的（下一轮候选，按价值排）

审计里还有这些，都核过代码：

1. **暂停被自动重试解开**：`LivePlayer.kt:173-179` 的重试分支无条件 `prepare() + play()`，而同文件
   `:114-120` 的注释写着「换 URL 必须尊重 paused」。暂停中遇到一次断流就自己播起来，徽标还写
   「已暂停 · 双击继续」。
2. **`switchingQuality` 卡死**：`MainViewModel.kt:1225` 置真，只有成功（1239）与失败（1250）复位；
   切清晰度途中 `openRoom` / `closePlayer` 取消 `playbackJob`，`catch (cancelled) { throw }` 直接抛，
   之后每个房间的设置页都挂一个「正在切换清晰度…」。
3. **进全屏吐一批旧弹幕**：`DanmakuOverlay.kt:141`（`previous.isEmpty()` 直接返回整个缓冲区），而
   overlay 只在全屏 / 竖屏满屏时组合，于是第一次进场拿最旧的一批占掉车道、把新弹幕挤掉。
4. **弹幕压住顶栏**：`PlayerScreen.kt:527` 从 56dp 起排，而全屏栏 = 状态栏内边距 + 6 + 48 + 6 ≈ 84dp。
5. **2.0× 下网格卡片的主播名被压成一个字**：`StreamerCard.kt:249-279` 是 `Row` + `weight`，
   `33-home-huge-font` / `34-follow-special-huge-font` 上是「—…」「旭旭…」；搜索行（`:380-411`）
   早已用 `FlowRow` 修过同一个问题，网格没跟上。
6. **缓存没清掉也报「已清除图片缓存」**：`SettingsScreen.kt:465-472` + `:560-569`。
7. **「解除关联」一键删除不可撤销**（`SyncScreen.kt:585`），而可恢复的「取消关注」要两步确认。
8. 同步页四个「刷新」（刷新 / 刷新匹配码 / 重新生成 / 重新扫描），同一句操作说明写了四遍。
9. 设备名是 `vivo V2309A` 这类型号串、不能改，同一概念三种兜底文案（LiveHub 设备 / 未知设备 /
   未命名设备）。
10. 屏蔽词满 50 条后再添加静默丢弃（`MainViewModel.kt:1466-1471` + `SettingsScreen.kt:211-218`）。
11. 主题 chip 的 `FlowRow` 没有 `verticalArrangement`（`SettingsScreen.kt:132`），换行后两行贴住；
    设置页也是唯一没有 2.0× 渲染的页面。

功能缺口（是需求，不是缺陷）：**开播提醒**（设置页写着「每 30 分钟检查一次…谁开播了」，而全仓
`grep Notification` 零命中）、**输入即搜**（参考项目带 220ms 防抖）、**关注网格长按拖动排序**、
**首页「当前分区」文字**、**分享出去的链接收不回来**（无 VIEW intent-filter）。

---

## 第一百三十四轮迭代：重试不该解开暂停，取消的切换不该留着转圈

上一轮「没做的」第 1、2 条。两条都是状态字段的故事：一个字段有三处写「要不要播」，第三处忘了；
另一个字段有一处置真、两处复位，而它有三条出路。

### 缺陷是什么

1. **自动重试把用户按下的暂停解开。** `LivePlayer` 的断流重试分支是 `player.prepare()` 之后
   无条件 `player.play()`。暂停中的直播间遇到一次 CDN 抖动（注释自己写着这在直播里是常态）就会
   自己播起来，而屏幕中间的徽标还写着「已暂停 · 双击继续」——用户双击「继续」，`SetPlayerPaused(!paused)`
   把标志置回 false 再 `play()`，什么都没发生，要按两次才停得下来。
2. **切换清晰度被取消后，`switchingQuality` 永远为真。** `selectQuality` 在协程里置真，只有成功
   （`MainViewModel.kt:1244`）与失败（`:1255`）两处复位；第三条出路是取消，而那条分支是
   `catch (cancelled) { throw }`——有意为之（只有最新一次切换可以写状态），代价是标志留着。
   取消它的是 `openRoom` 与 `closePlayer` 里的 `playbackJob?.cancel()`：用户在转圈中按返回缩成小窗、
   再按 ×，或直接点侧栏刷新，之后**每个**直播间的播放设置都会挂一行「正在切换清晰度…」加一个
   永不停的圈，只有下一次切换成功才会消失。

### 为什么会这样

第一条不是「忘了 if」，是**同一条规则写了两遍**：`LivePlayer` 里两个 `LaunchedEffect` 都已经
写着「新 URL 必须采纳调用方的 `paused`」，注释还专门解释了为什么（第一百二十八轮为同一件事修过
换 URL 那条路径），而监听器里的重试分支是后来加的第三条播放路径，没有跟着写。规则散在被执行的
三个地方，就一定会漏掉第 N+1 个——**同一个缺陷修过一次，不等于修完了。**

第二条是**复位点按「结局」穷举，而不是按「谁取消了我」穷举**。作者想的是「成功要清 / 失败要清」，
而真正会留下的状态是「被取消」——取消在这条链路上不是结局，是别人（`openRoom` / `closePlayer`）
顺手造成的副作用，那两个 `copy(...)` 都没提这个字段。

### 怎么修的

第一条：把「重试要不要接着播」挪进已经被测试覆盖的判据函数，而不是在分支里补 if。

    internal fun decideRecovery(attempt, error, isIdnFailure, paused, fallbackMessage)
    internal sealed interface PlaybackRecovery {
      data class Retry(val attempt: PlaybackAttempt, val resume: Boolean)
    }

`paused` 是**必填参数、没有默认值**，这样下一个调用点必须回答这个问题；默认 `false` 恰好就是
这次漏掉的那种形状。监听器只注册一次（`LaunchedEffect(player)`）、永远不会重跑，所以
`paused` 走 `rememberUpdatedState` 读当前值——和 `currentAttempt` 同一个理由，那个变量的注释里
早就写着这件事。

第二条：`openRoom` 与 `closePlayer` 的 `copy(...)` 各加一行 `switchingQuality = false`，附上
「这是两个取消点」的注释。没有改 `catch (cancelled) { throw }`：那条规则是对的，取消方负责收尾才是
对的归属。

### 用例

- `PlaybackAttemptTest`：新增两条——暂停中的重试 `resume = false`（且重试预算照常扣），播放中的
  重试 `resume = true`。原有 7 个调用点补上 `paused` 参数。
- 新增 `CancelledQualitySwitchTest`（两个用例）：真的 `MainViewModel` + 一个能挂住 `playback` 的
  假适配器。切到画质 2（房间只有画质 0，所以必然重新解析而不是早退）→ **先断言标志真的置真了**
  → 关小窗 / 打开另一个房间 → 断言标志是 false。挂起用 `awaitCancellation()` 而不是门闩：结束
  这次切换的必须是取消，否则测的就是成功路径。

前提断言那一条不是装饰：`selectQuality` 有三处提前 return（同画质早退、变体已在本地、没有房间），
任何一处命中都不会有转圈，于是「关掉之后标志是 false」会自己变绿——一条在功能坏掉时依然全绿的测试，
比红灯更贵。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 判据函数（新增 2 条、改 7 个调用点） | ✅ |
| 取消切换（2 条，新文件，ViewModel 级） | ✅ |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `78a6a69` 全绿（一次通过） |

### 截图

69 张逐字节未变。本轮只改了 `MainViewModel` 的两次 `copy` 与 `LivePlayer`/`PlaybackAttempt` 的
判断，没有任何像素路径——这也是一条断言：如果哪张图变了，说明改动碰到了不该碰的东西。

### 记在案上的

- **同一个规则写三遍，第三遍一定忘。** 这不是记性问题，是结构问题：规则散在被执行的每一处时，
  新增一处就是新增一次机会；把它收进一个「必填参数」的判据函数之后，忘也忘不了——编译期就会问你。
- **复位缺陷要按「谁取消了我」穷举，不是按「成功 / 失败」穷举。** `switchingQuality` 的两处复位
  都写在结局上，而它真正留下的是副作用造成的第三条路。
- 一条测试的**前提**也要断言。`CancelledQualitySwitchTest` 若不断言「标志已置真」，它在功能坏掉
  时依然全绿。
- 这一轮仍然有一条只能靠读代码：`paused = currentPaused` 这行接线，没有 JVM 测试能覆盖（需要真的
  `ExoPlayer`）。与 `playerOrientation` 同一类限制，写在这里而不是假装测过了。

### 没做的（下一轮候选，按价值排）

1. **进全屏吐一批最旧的弹幕**：`DanmakuOverlay.kt:141`（`previous.isEmpty()` 直接返回整个缓冲区），
   而 overlay 只在全屏 / 竖屏满屏时组合——第一次进场拿最旧的 12 条占掉车道、把新弹幕挤掉。
   纯逻辑，可测。
2. **弹幕压住顶栏**：`PlayerScreen.kt:527` 从 56dp 起排，而全屏栏 = 状态栏内边距 + 6 + 48 + 6 ≈ 84dp。
3. **2.0× 下网格卡片的主播名被压成一个字**（`StreamerCard.kt:249-279` 的 `Row` + `weight`；
   搜索行 `:380-411` 早已用 `FlowRow` 修过同一问题）。
4. **缓存没清掉也报「已清除图片缓存」**（`SettingsScreen.kt:465-472`）。
5. **「解除关联」一键删除、不可撤销**（`SyncScreen.kt:585`），而可恢复的「取消关注」要两步确认。
6. 同步页四个「刷新」与同一句说明写四遍；设备名是型号串且三种兜底文案。
7. 屏蔽词满 50 条后静默丢弃；主题 chip 换行 0 间距（且设置页是唯一没有 2.0× 渲染的页面）。

功能缺口（需求，不是缺陷）：**开播提醒**（设置页写着每 30 分钟检查谁开播了，而全仓
`grep Notification` 零命中）、**输入即搜**（参考项目带 220ms 防抖）、**关注网格长按拖动排序**、
**首页「当前分区」文字**、**分享出去的链接收不回来**（无 VIEW intent-filter）。

---

## 第一百三十五轮迭代：弹幕层的三条几何与内容规则

上一轮「没做的」第 1、2 条，外加审计里的第三条。三条同源：弹幕层的三个数字/顺序都是写死的，
而它们各自应该由画面和内容决定。

### 缺陷是什么

1. **进全屏先看到的是几分钟前的弹幕。** 弹幕层只在全屏 / 竖屏满屏时才组合，所以它第一次拿到的
   `messages` 是竖屏那段时间攒下的整个滚动缓冲区（最多 200 条）。`newDanmakuSince` 在没有快照时
   返回全部（这是它自己的契约，`DanmakuDeltaTest` 钉着），而调用点**从前往后**放：屏幕上飞的是
   最旧的 12 条，最近的反而在车道占满后被丢掉——而且因为快照在循环之后整体前移，那些没放上去的
   被标记成「已播」，等于直接消失。
2. **「显示区域」这个设置说的不是画面占比。** `laneCount = MAX_LANES(12) × areaFraction`，任何窗口
   都是 6 条。横屏窗口 411dp 高时 6 条正好是一半，所以它看起来一直是对的；竖屏满屏直播 800dp 高时
   「全屏」只覆盖 288dp（三成），「上1/2」只覆盖 140dp。
3. **第一行弹幕压在顶栏上。** 弹幕层的顶内边距写死 56dp，而全屏栏是 6 + 48 + 6 = 60dp，**还要
   再加状态栏内边距**（真机 24–32dp）。无状态栏的夹具里差 4dp，真机上差约 28dp——正好落在退出箭头
   与关注星的下沿。

### 为什么会这样

前两条是同一个形状：**一个应该由几何算出来的量，被一个常量代替了，并且那个常量在作者手边的那个
窗口里恰好是对的**。第三条是同一个常量被抄到了第二个地方——顶栏的高度写在 `FullscreenBar` 的
`padding(6.dp)` 里，弹幕层却另写了一个 `56.dp`，两个数之间没有任何东西把它们绑在一起。

### 怎么修的

1. 首帧只放最新的 `laneCount` 条：`if (animatedSoFar.isEmpty()) pending.takeLast(laneCount) else pending`。
   `newDanmakuSince` 不动——「首次返回全部」是纯函数层的契约，要不要全放是调用点的决定。
2. `laneCountFor(availableHeightDp, laneHeightDp, areaFraction)`：车道数由 `BoxWithConstraints` 量到的
   高度算，`MAX_LANES` 删掉（它从来不是布局常量，只是当时没人算过）。`MAX_VISIBLE`（飞行中的气泡
   上限）保留并写清那是唯一还需要界的东西。
3. 顶内边距 = `WindowInsets.statusBars` + `FULLSCREEN_BAR_HEIGHT`（60dp = 6 + 48 + 6），常量与
   `FullscreenBar` 的注释互相指认。

### 用例

- `the first emission shows the newest messages, not the oldest`：20 条积压 + `areaFraction = 0.05`
  （把车道压到 1 条，所以结论不依赖测试窗口高度）→ 只有「旧19」在，旧0 与旧18 都不在。
- `DanmakuLaneCountTest` 7 条判据表：640dp 一半=13、800dp 全屏=33（且最低车道仍在窗口内）、
  411dp 一半=8（这就是原来「看起来对」的那个窗口）、字号 2× 时 6、四分之一 8、窗口比车道还矮 → 1、
  车道高为 0 / 占比为 0 → 1。
- `PlayerChromeTest.the first danmaku label starts below the full screen bar`：拿**布局出来的边**比
  （气泡顶边 vs 全屏栏底边），不是比那两个常量——任何一处改了都会被它抓住。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 首帧顺序（1 条） | ✅ |
| 车道数判据表（7 条） | ✅ |
| 弹幕与顶栏的几何关系（1 条） | ✅ |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `a33f3e6` 全绿（一次通过） |

### 截图

69 张里只有 `17c-player-fullscreen-danmaku` 变了，而它变的是 **4px 的下移**（顶内边距 56 → 60dp）：
夹具里只有 5 条弹幕，远少于车道数，所以第 2 条的改动在这张图上**不可见**——车道数只有判据表能证明。
这一条要记下来：**截图能证明的和它看起来能证明的不是一回事**；这轮真正需要看图确认的是「气泡没有
压到顶栏」，而夹具没有状态栏，所以它只证明了 60dp 那一半。

### 记在案上的

- **常量在作者的窗口里恰好是对的，是最难发现的一类错**：`MAX_LANES × areaFraction` 在横屏
  411dp 窗口产出 6 条，正好一半，于是「区域」这个设置看起来工作了很多轮。
- **同一个高度抄成两个常量，等于埋了一个 4dp 的偏移**，而且它只在某个组合（无状态栏 / 满屏）下
  才看得见。比断言常量更有效的是断言**布局出来的两条边的关系**——这一轮补的那条用例就是这个形状。
- 首帧「放最新的还是最旧的」这种问题，截图和纯函数测试都抓不到（前者要夹具里有 200 条且能截到
  第一帧，后者根本看不到调用点），只能靠读代码 + 一条针对顺序的组件用例。

### 没做的（下一轮候选，按价值排）

1. **2.0× 下网格卡片的主播名被压成一个字**（`StreamerCard.kt:249-279` 的 `Row` + `weight`；搜索行
   `:380-411` 早已用 `FlowRow` 修过同一问题）。
2. **缓存没清掉也报「已清除图片缓存」**（`SettingsScreen.kt:465-472`）。
3. **「解除关联」一键删除、不可撤销**（`SyncScreen.kt:585`），而可恢复的「取消关注」要两步确认。
4. 同步页四个「刷新」与同一句说明写四遍；设备名是型号串且三种兜底文案。
5. 屏蔽词满 50 条后静默丢弃；主题 chip 换行 0 间距（设置页也是唯一没有 2.0× 渲染的页面）。
6. `17c` 的夹具只有 5 条弹幕，车道数改动无法从图上看出来——要给弹幕页加一张「满屏」夹具
   （≥12 条），否则下一次动车道又只能靠判据表。

功能缺口（需求，不是缺陷）：**开播提醒**、**输入即搜**、**关注网格长按拖动排序**、**首页「当前分区」
文字**、**分享出去的链接收不回来**。

---

## 第一百三十六轮迭代：2.0× 下网格卡片保住主播名

上一轮「没做的」第 1 条。形状是「一处修了、另一处没跟上」：搜索行的同一个问题在第一百二十二轮
修过，网格卡片当时没动。

### 缺陷是什么

`StreamerCard` 的信息行是 `Row` + 名字上的 `weight(1f, fill = false)`：观看数保持固有宽度，名字
吃掉所有损失。140dp 的卡片在 2.0× 字号下只剩一个字符加省略号——`33-home-huge-font` 上是「—…」
配「12.9万」，关注页网格里是「旭旭…」配「9.6万」。1.5× 下也已经截成「一条小…」。而名字是这张
卡片上**唯一说明「谁在直播」**的信息，观看数是次要的。

### 为什么会这样

第一百二十二轮修的是 `StreamerSearchCard`（搜索的宽行），依据是它自己那一行的宽度算出来的；
网格卡片是**另一个组件里的另一份 `Row`**，同一份规则写了两遍，改的是当时看见的那一遍。

### 怎么修的

`Row` → `FlowRow`，与搜索行同一条规则：放不下时观看数换行，名字拿整行宽度。三个细节：

- 眼睛图标与数字必须包成一个 `Row` 当一个 item，否则 `FlowRow` 会把图标留在第一行、数字单独落到
  第二行；
- 内层间距 4dp、外层 4dp，与原来三个兄弟在同一个 `Row` 里时一致；
- `itemVerticalAlignment = CenterVertically`（`Row` 原来居中，`FlowRow` 默认顶部）。

### 踩的坑：这一条 JVM 测不出来

第一版用例比两个节点的宽度：`name.width > count.width`。CI 红在
`the name is 5.0dp wide against the count's 5.0dp`——**Robolectric 没有字体后端，每个字量成 1dp**，
所以「2.0× 下这个名字还放得下吗」在 JVM 上根本复现不出来。这不是新发现：第一百二十二轮的记录里
就写着「unit test 报的是名字节点 28dp 高、一整行，渲染里却是 `一…`」。

改成钉**规则**而不是症状：把卡片压到 24dp 宽，让信息行真的没地方——此时观看数必须换到第二行，
而不是像 `Row` 那样把名字压到零宽。`Row` 永远不会换行，所以这条在没有修复时会红。2.0× 的症状
只能由 `33` / `34` 两张渲染证明，这一点写进了用例注释，不假装用例覆盖到了。

### 用例

- `the information row wraps instead of squeezing the name`：24dp 宽的卡片，断言观看数的顶边不低于
  名字的底边。
- `a tile with room keeps name and count on one line`：140dp 的卡片仍在同一行——否则「永远换行」
  也能让上一条通过，而 320dp 窗口里每张卡都会凭空高出一行。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 换行规则（1 条，24dp） | ✅ |
| 有空间时不换行（1 条，140dp） | ✅ |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅（第一次红，见「踩的坑」，`c899c1d` 修绿） |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `c899c1d` 全绿（`f2b26b1` 红在测试，已在本轮内修掉） |

### 截图

69 张里 19 张变了，全部含网格卡片。逐张看过四张代表：

- `33-home-huge-font`：**修好了**——「一条小团团」「旭旭宝宝」完整，`◉ 12.9万` / `◉ 9.6万` 落到
  第二行。这是这一轮真正的证据。
- `24-home-large-font`（1.5×）：左边那张卡名字完整、数字换行；右边「旭旭宝宝 ◉ 9.6万」仍然一行
  ——说明规则是「放不下才换」，不是「一律换」。
- `01-home` / `21-bilibili-home`（1.0×）：结构不变，只有信息行 1–2dp 的横向位移（`FlowRow` 的间距
  取整与 `weight` 不同）。接受。
- `34-follow-special-huge-font`：网格修好了，但**头像行仍是「—…」「旭…」**——那是另一个组件
  （`SpecialFollowRow` 的 96dp 头像），第一百二十二轮已明确接受（头像本身就是这一行的读法，名字
  是冗余）。写在这里，免得下一轮把它当成同一件事再修一遍。

### 记在案上的

- **「一处修了、另一处没跟上」是最常见的一类遗留**：修的人只改他看见的那一行，而规则往往在第二个
  组件里还有一份。上一轮（弹幕）是同一个形状的另一种表现。
- **JVM 里任何「文字放不放得下」的断言都是假的**：没有字体后端，一个字就是一 dp。能钉的只有结构
  规则；症状只能靠 2.0× 渲染。断言写成「节点宽度比较」时，它其实在测常量。
- 一条 24dp 宽的用例复现的是**机制**而不是**症状**。写在注释里比藏在心里好——否则下一个人会以为
  这张图已经被用例守住了。

### 没做的（下一轮候选，按价值排）

1. **缓存没清掉也报「已清除图片缓存」**（`SettingsScreen.kt:465-472`）。
2. **「解除关联」一键删除、不可撤销**（`SyncScreen.kt:585`），而可恢复的「取消关注」要两步确认。
3. 同步页四个「刷新」与同一句说明写四遍；设备名是型号串且三种兜底文案。
4. 屏蔽词满 50 条后静默丢弃；主题 chip 换行 0 间距（设置页也是唯一没有 2.0× 渲染的页面）。
5. 弹幕页缺一张「满屏」夹具（≥12 条），否则车道数下次又只能靠判据表。

功能缺口（需求，不是缺陷）：**开播提醒**（设置页写着每 30 分钟检查谁开播了，而全仓
`grep Notification` 零命中）、**输入即搜**、**关注网格长按拖动排序**、**首页「当前分区」文字**、
**分享出去的链接收不回来**。

---

## 第一百三十七轮迭代：缓存没清掉时不再报「已清除」

上一轮「没做的」第 1 条。这一轮没有界面改动，改的是一句提示词和它背后的判定。

### 缺陷是什么

`clearImageCaches` 把异常吞进 `runCatching` 里只记一条日志，调用点则因为「协程跑到了下一行」就发
`已清除图片缓存`。于是三种结局产出同一句话：抛出异常的清空、真正清空的清空、以及**什么都没释放**
的清空（文件被占用时 Coil 不报错）。而卡片上方的数字原样不动——用户看到的是「已清除」与
`312.4 MB` 并存，只会当成功能坏了反复点，真实原因只在 logcat 里。

### 为什么会这样

提示词是**由控制流推出来的**（"没抛到这里 = 成功"），而不是由一个看得见的判据得出。而这条控制
流上恰好有两个洞：`runCatching` 吞掉了异常，Coil 自己也会静默跳过删不掉的文件。两个洞都让
「到达下一行」与「真的清掉了」脱钩。

### 怎么修的

判定抽成 `clearCacheAndDescribe(before, clear, readAfter)`，清空与复读以 lambda 传进来——Coil 的
缓存是进程级单例，三种结局在卡片上一种都造不出来，而只有第一种会在日志里出现：

| 情况 | 提示 | 卡片上的数字 |
| --- | --- | --- |
| `clear` 抛出 | 清除失败，请稍后再试 | 保留原来的数字（没复读，不猜） |
| 正常返回，且确实小了（或本来就是 0） | 已清除图片缓存 | 复读到的真实大小 |
| 正常返回，但一个字节都没释放 | 缓存没有清空，可能仍有文件被占用 | 复读到的真实大小 |

第三条与第一条分开是有意的：操作没抛异常，诚实的说法是「它还在」，不是「它失败了」。

顺带把两次 `withContext(Dispatchers.IO)` 合成一次跳转（读缓存的两个函数改成阻塞式，由卡片统一
包在一层 IO 里），而且**卡片显示的数字就是判定所依据的那个数字**，两处不可能再互相矛盾。

### 用例

`CacheSettingsTest` 新增 5 条：

- `a clear that throws reports the failure`：提示是失败，**且失败后不再复读**（用 flag 断言），
  卡片保留旧数字；
- `a clear that empties the cache reports success`；
- `a clear that frees nothing says so`：312 MB → 312 MB，提示是「没有清空」——这条是回归用例；
- `an empty cache is cleared successfully`：0 → 0 不能说成「没变化」；
- `an unreadable size after the clear still reports success`：复读返回 null 时提示成功、卡片显示 `—`。

原有的 `clearing the cache sends exactly one snackbar` 仍然绿：它走的是空缓存那条路（0 → 0），
提示词正好是 `已清除图片缓存`。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 判定表（5 条） | ✅ |
| 卡片级：一次点击一条 snackbar（原有 1 条） | ✅ |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `55d18fc` 全绿（一次通过） |

### 截图

69 张逐字节未变。本轮改的是提示词与判定，渲染里没有一条 snackbar，所以这一条不是「没变化所以
没事」，而是「这一轮的证据不在截图里，在判定表里」——写上，免得下次有人拿这 69 张当成本轮验证。

### 记在案上的

- **由控制流推出的结论，会在控制流有两个洞时同时错两次。** 「到达下一行 = 成功」这形状在有异常
  吞并、又有静默降级的地方几乎一定会说谎。把结论换成从**可观察的结果**（复读到的字节数）得出，
  两个洞就都被绕过了。
- 失败时不要把数字换成新读的值：**没做的事不该有新的读数**。保留旧值，画面与提示才一致。
- 三条提示里有一条（「没有清空」）无法用真实 Coil 缓存复现，只能由参数化的 lambda 造出来——这类
  seam 不是为测试而加的装饰，它同时把「判定依据是什么」写进了签名里。

### 没做的（下一轮候选，按价值排）

1. **「解除关联」一键删除、不可撤销**（`SyncScreen.kt:585`），而可恢复的「取消关注」要两步确认。
2. 同步页四个「刷新」（刷新 / 刷新匹配码 / 重新生成 / 重新扫描）与同一句操作说明写四遍。
3. 设备名是 `vivo V2309A` 这类型号串、不能改，同一概念三种兜底文案。
4. 屏蔽词满 50 条后静默丢弃；主题 chip 换行 0 间距（设置页也是唯一没有 2.0× 渲染的页面）。
5. 弹幕页缺一张「满屏」夹具（≥12 条），否则车道数下次又只能靠判据表。

功能缺口（需求，不是缺陷）：**开播提醒**（设置页写着每 30 分钟检查谁开播了，而全仓
`grep Notification` 零命中）、**输入即搜**、**关注网格长按拖动排序**、**首页「当前分区」文字**、
**分享出去的链接收不回来**。

---

## 第一百三十八轮迭代：解除关联改成两步确认

### 缺陷是什么

这一页唯一**不可撤销**的动作，是唯一一个**单击就执行**的：解除关联把设备从存储里删掉，要恢复只能
让对方重新给出六位匹配码——而它挂在一个滚动列表右侧的 48dp 垃圾桶上，正是拇指滑动时经过的角落。
同一款应用里，可以重新找回的「取消关注」反而要两步确认（关注页的长按面板 + 确认/保留）。

### 为什么会这样

「破坏性动作要先问一句」这条规则，在关注页实现过一次，在同步页从来没有。而判断标准被写成了
「哪个页面」，不是「能不能撤销」——于是真正需要两步的那个动作只有一步，不需要的那个倒有两步。

### 怎么修的

点垃圾桶只是「问」，不删任何东西：该行下方展开一条确认带——一句说明「解除关联后，X 需要重新输入
匹配码才能同步」，然后是「保留」与红底的「确认解除」。「保留」排在前面，眼睛先落在能退出的那一侧。

- 状态放在 `DeviceListCard` 的 `remember` 里，存 **device id** 而不是布尔：两个设备不能同时处于
  待确认状态，确认带也属于被点的那一行。
- 用行内确认带而不是对话框：这个应用的对话框只用于输入（匹配码）；对话框是截图 harness 看不到的
  独立窗口（第一百二十五轮记过）；而且这个问题问的就是它上面那一行，那一行得留在屏幕上。
- 形态照关注页那次（「取消关注 → 确认取消关注 / 保留关注」），而不是「再点一次同一个按钮」：
  确认如果就是点火的那个控件，那只是把一次误触变成同一个位置上的两次。

### 用例

- `unpairing a peer asks first`：**改写**了原来的 `a paired peer keeps its name and its unpair
  button`——那条断言的是「一次点击就发出 `UnpairPeer`」，也就是缺陷本身。现在两步：点垃圾桶后断言
  **没有任何动作**、设备仍在列表里；再点「确认解除」后断言恰好一条 `UnpairPeer` 带对 id。
  这是需求变更导致的断言改写，不是为了让 CI 变绿而放宽。
- `keeping the peer after arming sends nothing`：点「保留」不发任何动作，且确认带消失。
- 两条都先 `performScrollToNode` 到确认带：这一步同时证明它在 320×640 里**可达**。
- 一次红灯：`SyncRowsTest.kt:191 Unresolved reference 'onAllNodesWithText'`——新用例数了「确认后
  设备是否仍在列表里」，而这个文件此前只用过 `onAllNodesWithContentDescription`。`add1d6e` 补导入。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 两步确认 / 保留（2 条，含可达性） | ✅ |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅（第一次红在导入，`add1d6e` 修绿） |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `add1d6e` 全绿（`e9ef21b` 红在测试编译，已在本轮内修掉） |

### 截图：一次值得记下来的假阳性

69 张里 9 张的哈希变了，全部是**关注页**——而这一轮只动了同步页。逐像素 diff 的结果：

    all nine: max_channel_delta = 1   # (249,119,126) → (249,120,126)

**单通道 1/255**，集中在品牌粉色 chip 的边缘，是模拟器渲染的舍入噪声，不是这一轮的改动。前几轮
「69 张逐字节未变」的结论是对的，但这次说明**逐字节比较本身有假阳性**：只要渲染里有一处
`f32 → u8` 的舍入落在边界上，同一份代码两次跑出来的 PNG 就可能不同。

顺带一条：待确认态**没有渲染**。harness 自第一百二十五轮起不支持点击（`clickText` 被撤掉），
所以这条改动的视觉效果只有两条 Robolectric 用例兜着（其中一条证明可达），没有图可看。

### 记在案上的

- **安全规则的判断标准是「能不能撤销」，不是「在哪个页面」。** 这条规则在关注页实现过，同步页从来
  没有——而同步页的那个动作才是真正不可撤销的。
- **逐字节比较不是等价关系。** 要把它接成 CI 门禁（第一百三十三/一百三十六轮都提到过），必须先定
  容差：单通道 ≤1 视为相同，否则每次都会报几张无关的图。这一轮的 9 张就是现成的样本。
- 「再点一次同一个按钮」不是确认。确认要落在**另一个**控件上，否则误触还是同一个位置上的两次
  误触；「保留」排在前面是为了让退出的那一侧先被看到。

### 没做的（下一轮候选，按价值排）

1. 同步页四个「刷新」（刷新 / 刷新匹配码 / 重新生成 / 重新扫描）与同一句操作说明写四遍。
2. 设备名是 `vivo V2309A` 这类型号串、不能改，同一概念三种兜底文案（LiveHub 设备 / 未知设备 /
   未命名设备）。
3. 屏蔽词满 50 条后静默丢弃；主题 chip 换行 0 间距（设置页也是唯一没有 2.0× 渲染的页面）。
4. 弹幕页缺一张「满屏」夹具（≥12 条），否则车道数下次又只能靠判据表。
5. 给同步页的待确认态补一张渲染——需要 harness 先恢复点击支持（或把确认带改成可从 state 注入）。
6. 把截图比较器做成 CI 门禁，容差按上面那条定。

功能缺口（需求，不是缺陷）：**开播提醒**（设置页写着每 30 分钟检查谁开播了，而全仓
`grep Notification` 零命中）、**输入即搜**、**关注网格长按拖动排序**、**首页「当前分区」文字**、
**分享出去的链接收不回来**。

---

## 第一百三十九轮迭代：三个「刷新」各自改名，同一句说明只留一处

### 缺陷是什么

同步页有四个控件，其中三个的名字都从「刷新」开始，而它们做的是三件不同的事：

| 控件 | 实际做的事 |
| --- | --- |
| 本机卡的「刷新匹配码」 | 换一个新的匹配码（不是重读） |
| 动作行里光秃秃的「刷新」图标 | 重读整页状态（peers / 记录 / 地址 / 附近设备 / 码） |
| 附近设备卡里的「重新扫描」 | 重新发现局域网里的设备 |
| 对话框里的「重新生成本机匹配码」 | 与第一条同一件事，第四个名字 |

同一句操作说明（「对方给出六位码 → 你点关联设备输入」）在一页里写了三遍：我的设备的空态、
关联设备对话框、附近设备卡底部。另外「同步什么」也在两张卡上各写了一遍，措辞不同、内容重叠。

### 为什么会这样

每个控件是各自被写出来的，名字在写它的那一刻是清楚的——「刷新匹配码」在页面上只有它一个「刷新」
时毫无歧义。说明文字同样是各自写出来的：空态写空态该说的、卡片写卡片该说的，没有人从整页数一遍
「这句话出现了几次」。

### 怎么修的

| 位置 | 之前 | 之后 | 理由 |
| --- | --- | --- | --- |
| 本机卡按钮 | 刷新匹配码 | **生成匹配码** | 它不重读、是换掉；而第一次生成时「换一个」不成立，所以用「生成」 |
| 动作行图标 | 刷新 | **刷新设备与同步记录** | 它读的是整页状态，不只是设备列表 |
| 附近设备卡图标 | 重新扫描 | 保持 | 就在被重新扫描的那张卡里，从来不是有歧义的那个 |
| 对话框按钮 | 重新生成本机匹配码 | 保持 | 在「输入对方匹配码」的框下面，只说「匹配码」会被读成要输入的那个，必须点明本机 |

文案去重三处：

- 附近设备卡底部那句「在对方设备上打开本页读出六位匹配码…」删掉——它是同一页上的第三遍，而这张
  卡是信息性的（地址不是给用户抄的），配对的做法该写在用户按下去的地方；
- 本机卡里「关注列表与登录状态会在同一 Wi-Fi 下增量同步；删除也会同步…」并进 同步内容 卡（那张
  卡就是为这件事存在的），并把安全边界那句拆成独立一段；
- 本机卡在还没有匹配码时的那句「点「刷新匹配码」生成一个六位匹配码」删掉——按钮就在它上面写着
  「生成匹配码」，一句提示重复一个可见的控件名是噪音。

顺带修了同一处的静默：点那个刷新图标此前什么都不显示（列表只会因为本页自己的配对/解绑而变），
现在补一条「已刷新设备与同步记录」——`refreshPeers` 是同步重读的，说了就是真的。

### 用例

- **新增** `the page no longer has a bare refresh`：光秃秃的「刷新」描述为 0，新的描述与
  「生成匹配码」都在屏幕上。这条钉的是「一页之内不留无对象的动词」。
- **更新三处（改名带来的，不是放宽）**：`DesignLanguageTest` 里「masthead 在第一张卡的动作之上」
  的锚点（`刷新匹配码` → `生成匹配码`，断言的关系不变）、`SyncAutoCardTest` 的两处查询与动作序列
  （现在必须是 `[RefreshPeers, ShowMessage("已刷新设备与同步记录")]`，这正是这一轮的新行为）、
  `SyncRowsTest` 里「权限缺失时刷新仍可用」的查询。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 页面无裸「刷新」（1 条新用例） | ✅ |
| 动作序列 = 重读 + 提示（`SyncAutoCardTest`） | ✅ |
| 改名带来的三处锚点更新 | ✅ |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `a8ed744` 全绿（一次通过） |

### 截图

15 张变化：其中 6 张是这一轮改的（`13-sync`、`13d-sync-no-local-network`、`14-sync-empty`、
`23c-sync-dark`、`31-sync-large-font`、`35-sync-huge-font`），另外 9 张是**上一轮已经认过的
1/255 噪声**（全部是关注页，与第一百三十八轮那 9 张**完全同一组**）。

这一点比上一轮更值钱：噪声不是随机的，而是**逐页稳定**的——两轮不同的代码、同一个 9 张。要给截图
比较器定容差时，这就是「哪些图天然不稳定」的现成清单。

看过 `13-sync` 与 `14-sync-empty`：前者少了一段说明、按钮变成「生成匹配码」，卡片明显收紧；
后者在没有码时不再有那句「点『刷新匹配码』…」，只剩按钮本身——读起来是清楚的。

### 记在案上的

- **命名是页面级的工作，不是控件级的。**「刷新匹配码」在页面上只有一个「刷新」时是对的；第二个、
  第三个「刷新」出现时，它才变成错的。
- **「点『X』」的空态提示，在 X 就在旁边时是噪音**；删掉提示比改措辞更有效。
- 一句话写三遍，是因为三处各自被写出来时没有人从整页数一遍。这一轮的做法就是「数一遍」。

### 没做的（下一轮候选，按价值排）

1. **设备名是 `vivo V2309A` 这类型号串、不能改**，同一概念三种兜底文案（LiveHub 设备 / 未知设备 /
   未命名设备）。
2. **没有配对设备时「立即同步」是灰的，而解释在两屏以下**（`SyncScreen` 只给 `localNetworkBlocked`
   写了文案）。
3. 屏蔽词满 50 条后静默丢弃；主题 chip 换行 0 间距（设置页也是唯一没有 2.0× 渲染的页面）。
4. 弹幕页缺一张「满屏」夹具（≥12 条）；同步页的待确认态没有渲染（harness 自第一百二十五轮起不支持
   点击）。
5. 把截图比较器接成 CI 门禁，容差按 ≤1 级定，并把上面那 9 张「天然不稳定」的页面记进白名单。

功能缺口（需求，不是缺陷）：**开播提醒**（设置页写着每 30 分钟检查谁开播了，而全仓
`grep Notification` 零命中）、**输入即搜**、**关注网格长按拖动排序**、**首页「当前分区」文字**、
**分享出去的链接收不回来**。

---

## 第一百四十轮迭代：设备名可改，兜底文案收成一个

上一轮「没做的」第 1 条。三条缺陷叠在同一个位置上。

### 缺陷是什么

1. **名字是型号串，而且两台同型号手机一模一样。** `deviceName` 是
   `Build.MANUFACTURER + " " + Build.MODEL`——`vivo V2309A`、`Xiaomi 23127PN0CC`。一旦两台设备同型号，
   它们在对方的「我的设备」里就是同一行；而这个页面上**唯一不可撤销的动作**（解除关联）正是挂在这些
   行上的。
2. **改不了。** 名字每次读取都从 `Build` 现算，没有存储、没有入口。
3. **同一个概念三种兜底文案**：`LiveHub 设备`（本机，两处）、`未知设备`（已配对设备，两处）、
   `未命名设备`（附近设备）。

### 为什么会这样

名字从来没有被当成**数据**，只被当成**设备的属性**——属性不需要存储，也不需要入口。而「没有名字时显示
什么」在每个渲染点各写了一次，于是同一个概念长出了三个名字。

### 怎么修的

- `UserSettings` 新增 `deviceName`（默认空 = 不覆盖）。`UserPreferences.deviceName` 变成三层：
  用户输入 → `Build` 型号 → `UNNAMED_DEVICE`。读的是内存缓存而不是 DataStore：`SyncController`
  每建一个同步信封都要这个名字，`MainViewModel` 在 `init` 里也要，一次磁盘读就是第六十轮修过的
  「阻塞第一帧」。
- `setDeviceName(raw)` 规范化后落盘：trim、空白折叠、**按码点**截到 24（不是 `String.length`，否则会
  把代理对切一半，kotlinx.serialization 会把孤立代理写进设置记录）。空串 = 清除覆盖、回落到型号。
- `UiAction.RenameDevice` → 持久化 + **回读** effective 名字发到 `UiState`（回读而不是回显入参：规范化
  与兜底都发生在 store 里，卡片要显示对方真正会收到的那串）。
- 本机卡加一支铅笔（48dp，「修改设备名」）打开小对话框：预填**当前显示的名字**（不是空的覆盖值——
  用户看到的就是它），留空即回默认，只有「保存」才写；与当前值相同则保存不可用，清空则仍可用
  （清空是一次真实的修改）。
- 三处兜底统一成 `UNNAMED_DEVICE`。

### 这一轮我自己犯了上一轮的错

铅笔第一版放在**名字右边**。`35-sync-huge-font`（2.0×）立刻显示代价：「Pixel 7」变成「Pix…」，而
r139 那张是完整的——**正是第一百三十六轮修过的形状：次要控件吃掉标识符**，换个页面又犯一次。

挪到标题行（「本机」只有两个字，扛得住 48dp）之后再看同一张渲染，名字恢复完整。两版图都看过。

值得注意的是：**发现它的不是用例，是渲染**。JVM 量不出文字宽度（一个字一 dp），这条在 JVM 上不存在。

### 用例

- `DeviceNameTest` 六条：新装是型号名、改名跨重启（新实例读文件）、清空回型号、存的是规范化后的值、
  trim/折叠、按码点截断不切代理对（`😀`×30 → 24 个完整 emoji）。
- `SyncRowsTest` 新增一条：点铅笔**什么都不改**，清空并输入后点「保存」才发出恰好一条
  `RenameDevice("我的平板")`。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 规范化与持久化（6 条） | ✅ |
| 改名流程（1 条，含「输入不写、保存才写」） | ✅ |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `665f15f`（功能）与 `abaed6d`（铅笔位置）两次全绿 |

### 截图

6 张同步页渲染变化（`13-sync`、`13d`、`14-sync-empty`、`23c`、`31`、`35`），其余逐字节未变。

值得记一笔：上一轮那 9 张关注页的 1/255 噪声**这一轮没有出现**。三次比较的观察是——改同步页时出现、
再改一次同步页时不出现、只改文档时不出现。**原因没有查清**（渲染后端、字体缓存、构建产物的大小都有
嫌疑，但没有一条被证据钉住），所以结论只到「逐字节比较不能当等价关系用，要接门禁必须先定容差」为止。

`13-sync`：铅笔安静地贴在「本机」右边，1.0× 下不抢眼。
`35-sync-huge-font`：第一版名字被挤成「Pix…」，改位置后「Pixel 7」完整——两张都留了记录。

### 记在案上的

- **属性型数据一旦需要用户参与，就必须变成存储型数据。** 转换点是「谁拥有它」：`Build` 拥有它时它不
  需要存储；用户拥有它时它必须有地方存、有地方改、有兜底。
- **我又犯了上一轮的形状。** 上一轮记的是「同一份规则写在两个组件里」，这一轮是「同一个教训要在第二个
  页面上再犯一次」——而两次都是**渲染**先说的，不是用例。这说明：UI 类的改动，运行前先看那张最极端的
  渲染，比写完再等 CI 便宜。
- **兜底文案是「同一概念的第 N 个渲染点」。** 统一它之前得先给概念起个名字（`UNNAMED_DEVICE`），否则
  下一个渲染点还会再编一个。

### 没做的（下一轮候选，按价值排）

1. **没有配对设备时「立即同步」是灰的，而解释在两屏以下**（只给 `localNetworkBlocked` 写了文案）。
2. 屏蔽词满 50 条后静默丢弃；主题 chip 换行 0 间距（设置页也是唯一没有 2.0× 渲染的页面）。
3. 弹幕页缺一张「满屏」夹具（≥12 条）；同步页的待确认态没有渲染（harness 自第一百二十五轮起不支持
   点击）。
4. 把截图比较器接成 CI 门禁，容差 ≤1 级，白名单先按实测（关注页那 9 张）。
5. 改名后**已配对设备上显示的还是旧名字**，要等对方下次配对才更新——这是刻意的（名字随配对信封走，
   不是同步记录集的一部分），但界面上没有一个字说明这件事。

功能缺口（需求，不是缺陷）：**开播提醒**（设置页写着每 30 分钟检查谁开播了，而全仓
`grep Notification` 零命中）、**输入即搜**、**关注网格长按拖动排序**、**首页「当前分区」文字**、
**分享出去的链接收不回来**。

---

## 第一百四十一轮迭代：灰着的「立即同步」在自己旁边说明原因

### 缺陷是什么

「立即同步」有三种灰掉的理由，只有一种有文案：

| 理由 | 用户看到什么 |
| --- | --- |
| 正在同步 | 按钮改叫「同步中…」✔ |
| 没有本地网络权限 | 本机卡里一句红字 ✔ |
| **还没有配对任何设备** | **什么都没有** |

第三条是**每台新装设备**都处在的状态。唯一那句解释（「还没有关联设备。点「关联设备」输入对方屏幕上
的六位匹配码即可。」）写在两屏以下的「我的设备」空态里——而那是已经找到设备列表的人在看的地方。

### 为什么会这样

文案是「发现一个理由就补一条」补出来的：权限那条是某轮真机上撞到超时之后加的，同步中是把按钮改名
顺手解决的，而「没有配对设备」被当成了**列表的空态**——它解释的是那张列表为什么是空的，不是这个
按钮为什么是灰的。两个读者不是同一个人。

### 怎么修的

- 动作行下面补一句，只在 `peers.isEmpty() && !localNetworkBlocked` 时显示：
  「还没有关联设备。点「关联设备」输入对方屏幕上的六位匹配码即可。」
- 「我的设备」的空态收成一句陈述：「还没有关联设备。」
- 权限缺失时不显示这句：那个理由更紧急、已经有文案，一个灰按钮配两句解释正是第一百三十九轮刚清掉的
  重复。

一句话的原则：**做法写在用户按下去的地方**（第一百三十九轮定的），而不是写在列表的空态里。

### 用例

- `the disabled sync button explains itself`：没有配对设备时那句话可见。滚动的目标是**这句话本身**，
  不是按钮——滚到按钮会把下面那行留在折叠线之外，而对被裁掉的节点 `assertIsDisplayed` 是掷硬币。
- `the explanation disappears once a device is paired`：配对之后那句话不存在。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 灰按钮的解释（2 条） | ✅ |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ |
| 仪器测试 | ✅ |
| Release assembly（R8） | ✅ |
| CI | ✅ `483f041` 全绿（一次通过） |

### 截图

69 张里 2 张变化：`14-sync-empty` 与深色版 `23c-sync-dark`。看 `14`：灰着的「立即同步」下面是
「关联设备」那一行，行下方紧接着那句解释，再接「同步内容」——用户不需要滚走就能知道为什么不能点。

`13d-sync-no-local-network` **没有变**，原因清楚：它已经配对了设备（`我的设备` 不在这次视口里），
而且它的权限文案压住了新句子——这一轮恰好没有碰到它的任何一个像素。

### 记在案上的

- **一个灰按钮的每个理由都要有主。** 三种理由里两种有话说、第三种没有，比三种都没有更糟：用户会以为
  是第三种理由不成立，而去猜是不是网络坏了。
- **「空态」和「禁用原因」是两类文案。** 前者解释列表为什么是空的，后者解释控件为什么点不动；同一个
  事实（没有配对设备）在两个位置需要的是两种句式，而合并成一句的代价是其中一边的读者找不到它。

### 没做的（下一轮候选，按价值排）

1. 屏蔽词满 50 条后静默丢弃；主题 chip 换行 0 间距（设置页也是唯一没有 2.0× 渲染的页面）。
2. 弹幕页缺一张「满屏」夹具（≥12 条）；同步页的待确认态没有渲染（harness 自第一百二十五轮起不支持
   点击）。
3. 把截图比较器接成 CI 门禁，容差 ≤1 级，白名单先按实测（关注页那 9 张）。
4. 改名后已配对设备上显示的还是旧名字（刻意：名字随配对信封走、不属于同步记录集），但界面上没有
   一个字说明这件事。

功能缺口（需求，不是缺陷）：**开播提醒**（设置页写着每 30 分钟检查谁开播了，而全仓
`grep Notification` 零命中）、**输入即搜**、**关注网格长按拖动排序**、**首页「当前分区」文字**、
**分享出去的链接收不回来**。

---

## 第一百四十二轮迭代：屏蔽词上限说出来，主题 chip 换行留缝，设置页补 2.0× 渲染

### 缺陷是什么

1. **屏蔽词上限不可见。** 上限只活在 `MainViewModel` 的 `.take(50)` 里：第 51 个词会**清空输入框、
   什么都不加、也什么都不说**。一个静默丢弃输入的控件与一个坏掉的控件在用户眼里没有区别，而卡片
   从头到尾没提过有上限这回事。
2. **主题三个 chip 折行后贴在一起。** `FlowRow` 的**行间距默认是 0**（`spacedBy` 那行只给了
   horizontal），2.0× 下「浅色」折到第二行，紧贴着上一行的 pill，读起来像一个两行控件。
3. **设置页是唯一没有 2.0× 渲染的页面**——而第 2 条只在 2.0× 下才会出现。

### 为什么会这样

- 第 1 条：**限制被实现了，但从没被声明**。`.take(50)` 是实现的限制；用户需要的是声明的限制，以及
  到限时按钮为什么变灰。
- 第 2 条：`FlowRow` 的行间距默认 0，而 `Row` 的直觉是"间距在 horizontal 里"。项目里其它会折行的
  chip 行早就写了 `verticalArrangement`，这一处漏了——与第一百三十六、一百四十一轮同一种形状：
  规则存在，只是没有覆盖到全部调用点。
- 第 3 条：渲染覆盖是按「哪一页出过问题」补的，而设置页没出过问题——但它恰好有第 2 条。

### 怎么修的

- `MAX_BLOCKED_KEYWORDS` 提到 `UserPreferences`（存储层拥有这个数字，`MainViewModel` 与界面都读
  它，不会各写一个 50）。输入框的 `supportingText` 常驻说明：「最多 50 个，当前 3 个。」；到上限时
  同一行变成「已达上限 50 个，先移除一个才能再加。」，同时「添加」变灰——**灰按钮旁边必须有理由**，
  这是上一轮在同步页刚立下的规矩。
- 主题 chip 的 `FlowRow` 补 `verticalArrangement = Arrangement.spacedBy(8.dp)`。
- 新增 `38-settings-huge-font`（外观卡，看 chip 折行）与 `39-settings-blocked-huge-font`
  （滚到「添加屏蔽词」，看输入框 + supportingText + 添加按钮在 2.0× 下还成不成立）。

### 这一轮又抓到一次自己的错

`38` 的注释先写了「屏蔽词卡也在这一帧里」——渲染出来是**假的**：2.0× 下只画到外观卡。这正是
「不要从算术预测布局」那条老教训（第一百三十一轮折叠头部、第一百三十九轮名字被挤），第二次栽在
同一件事上。改法是：`38` 的注释只说它证明的事，另加 `39` 专门看那张卡。

### 用例

- `BlockedKeywordLimitTest` 三条：上限以下说明当前个数且「添加」可用；到上限时说明换成原因且按钮
  变灰；差一个时仍可用。
- 第 2 条**测不了**：JVM 没有字体后端，一个字量成 1dp，chip 在测试里永远不会折行——它只能由 `38`
  证明。这一条写进用例注释。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 上限的可见性（3 条） | ✅ |
| `lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ |
| 仪器测试 | ✅（含两张新渲染） |
| Release assembly（R8） | ✅ |
| CI | ✅ `2dbeb61`（功能）与 `6160a8f`（第二张渲染）两次全绿 |

### 截图（71 张，新增 2）

- `38-settings-huge-font`：跟随系统 + 深色 一行、浅色 第二行，**两行之间现在有缝**。
- `39-settings-blocked-huge-font`：2.0× 下输入框的 supportingText 折成两行「最多 50 个，当前 / 3 个。」，
  「添加」贴在右侧中部，整体没有挤压——这条文案在这个尺度下成立。
- 变化的 3 张：`15c-settings-cache`、`16-settings-logged-in`、`27-settings-large-font`——屏蔽词卡多了
  一行 supporting，下方内容整体下移，逐张看过没有裁切。

### 记在案上的

- **「限制被实现」不等于「限制被声明」。** `.take(N)` 只保证数据不越界，而用户需要知道边界在哪、
  以及到了边界为什么点不动。
- `FlowRow` 的行间距默认 0。写 `spacedBy` 时只想着横向，是这个组件最容易漏的一半。
- 再一次：**渲染先于算术**。我在注释里预测了 2.0× 会画到什么，图出来就打脸了。

### 操作上的一条

用 `git push git@github.com:...`（显式 URL）推送时，本地 `refs/remotes/origin/main` **不会**更新，
于是 `git status` 会声称 "ahead 20"——而远端其实是最新的。判断是否推上去要看
`git ls-remote <url> refs/heads/main`，或者事后 `git update-ref refs/remotes/origin/main <sha>`
把本地记录补上（我就这么补的）。

### 没做的（下一轮候选，按价值排）

1. 弹幕页缺一张「满屏」夹具（≥12 条）；同步页的待确认态没有渲染（harness 自第一百二十五轮起不支持
   点击）。
2. 把截图比较器接成 CI 门禁，容差 ≤1 级，白名单先按实测（关注页那 9 张）。
3. 改名后已配对设备上显示的还是旧名字（刻意：名字随配对信封走、不属于同步记录集），但界面上没有
   一个字说明这件事。
4. 设置页「关于」卡没有版本以外的信息（构建号、协议/许可入口）——低价值，但它是这张卡唯一的空白。

功能缺口（需求，不是缺陷）：**开播提醒**（设置页写着每 30 分钟检查谁开播了，而全仓
`grep Notification` 零命中）、**输入即搜**、**关注网格长按拖动排序**、**首页「当前分区」文字**、
**分享出去的链接收不回来**。

---

## 第一百四十三轮迭代：截图比对接成门禁

### 缺的是什么

比较器（`compare_screenshots.py`）早在第一百一十四轮就写好了，判决函数是纯的、`--self-test` 也在
CI 里跑——但**比较本身没有任何地方执行**。所以「69 张逐字节未变」这一句，每一轮都是我在本地下载产物、
算哈希、逐行比出来的，而方法本身已经被量出有假阳性（1/255 噪声）。

工具存在，门禁不存在。

### 做了什么

1. **基线入库**：`.github/screenshot-baseline/` 收进当前 71 张渲染（3.9 MB，刻意的成本）＋一份
   README，写清三件事——为什么要容差（噪声的来历）、基线什么时候更新（跟着视觉改动，不跟着时间）、
   红了怎么办（先看图再覆盖）。
2. **比较进 CI**：仪器测试 job 在 `emulator_suite.sh` 把图拉下来之后、上传产物之前，跑
   `compare_screenshots.py .github/screenshot-baseline ui-screenshots`。上传那一步本来就是
   `if: always()`，所以变红时图仍然在。
3. README 的 CI 步骤补第 8 条。

**为什么基线放仓库、而不是「和上一次运行的产物比」**：产物会过期、跨 run 取要 token、而且没有人 review
它。仓库里的目录能在改动它的那个 PR 里被 diff，更新流程写在它自己的 README 里。

### 门禁第一次跑就红了，红的是我的假设

```
71 baseline renders; 0 changed, 71 missing, 0 within noise, 0 new
```

`emulator_suite.sh` 用 `adb pull /sdcard/Download/livehub-shots "$WORKSPACE/ui-screenshots"` 把设备上的
**目录**拉进来，所以 PNG 在一层子目录里；而比较器只 glob 顶层。第一次运行把 71 张全报成 `MISSING`，
真正的信息（「我没有找到任何图」）被埋在七十行下面。

改法（`4629e64`）：

- 两侧都**递归**收集 PNG、按文件名配对——目录布局是模拟器脚本的事，不是比较器的事；
- 当前目录一张图都没有时直接退出 2 并说「no PNGs under … — nothing was captured or pulled」，
  而不是把它报成 71 个缺陷：空目录与「全部丢失」是两件事。

### 验证

| 检查项 | 结果 |
| --- | --- |
| `--self-test`（判决函数，两个方向） | ✅ |
| 本地跑真实布局（图塞进 `ui-screenshots/livehub-shots/`） | ✅ 0 changed / 0 missing |
| 本地跑空目录 | ✅ 退出 2 并给出那句错误 |
| CI 第一次（`d06c5de`） | ❌ 如预期红，71 MISSING——**证明这一步真的在跑** |
| CI 第二次（`4629e64`） | ✅ 绿，日志里 `71 baseline renders; 0 changed, 0 missing, 0 within noise, 0 new` |

最后一行是这一轮最要紧的证据：**绿不是靠跳过那一步得到的**。日志里那行 summary 就是门禁在工作的样子
——它数了 71 张基线、逐张比过、这次连噪声都没有。

### 记在案上的

- **「工具存在」不等于「门禁存在」。** `--self-test` 通过只证明判决函数是对的，不证明有人调用它。
  一个没人调用的比较器与被删掉的比较器，效果相同。
- **门禁接上后的第一次运行，要验证它真的执行了。** 看日志里的 summary 行，不看颜色。这一次红得正好：
  它比我更早发现了我对目录布局的假设是错的。
- 基线放仓库的代价是 3.9 MB 与「每次视觉改动要多一次提交」；收益是它**可 review**——更新基线的那个
  提交能在 diff 里被看见，而「和上次产物比」永远只是「代码变了」。
- 更新基线的纪律只有一条：**先看图再覆盖**。不看就覆盖，门禁退化成「代码能编译」。

### 没做的（下一轮候选，按价值排）

1. 弹幕页缺一张「满屏」夹具（≥12 条）；同步页的待确认态没有渲染（harness 自第一百二十五轮起不支持
   点击）。
2. 改名后已配对设备上显示的还是旧名字（刻意：名字随配对信封走、不属于同步记录集），但界面上没有
   一个字说明这件事。
3. 设置页「关于」卡没有版本以外的信息（构建号、协议/许可入口）。
4. 门禁目前只比**尺寸相同**的图；尺寸变了报 `size differs` 并判失败——这一条已经够用，但值得知道
   它不做跨尺寸比较。

功能缺口（需求，不是缺陷）：**开播提醒**（设置页写着每 30 分钟检查谁开播了，而全仓
`grep Notification` 零命中）、**输入即搜**、**关注网格长按拖动排序**、**首页「当前分区」文字**、
**分享出去的链接收不回来**。

---

## 第一百四十四轮迭代：播放页去掉顶栏，三个按钮挪成底部控件带

用户：「播放页为什么右上角有一个星型的取消关注啊，这个完全用不上啊，左上角的返回键也不需要，手势返回
就行了，把播放页面的设置刷新和全屏 3 个按钮调整一下，参考其他 app 直播页面调整一下」。

### 改之前是什么样

画面上叠着两套东西：

- **顶栏**：返回箭头 + 主播名 + 关注星标。竖屏 16:9 时只有一个返回箭头；全屏与竖屏满屏时是一整条带
  渐变的栏，右端那颗星在已关注状态下叫「取消关注」。
- **右侧竖排三颗圆钮**：播放设置 / 刷新 / 全屏，正好压在画面中间偏右——动作发生的地方。

星标在 16:9 竖屏时与画面下方 `RoomActionRow` 里那个带文字的「关注」是同一个动作的第二个入口；返回
箭头与系统返回手势、左缘滑动三者重复（`LiveHubRoot` 已经把返回手势转成「缩成小窗」）。

### 改之后

- **画面没有顶栏**，也没有右侧竖排。底部一条控件带，点画面显隐、4 秒（全屏 3 秒）自动收起：
  **弹幕开关 · 清晰度（带当前画质文字，如「原画」）· 刷新 · 全屏/退出全屏**。
- **「清晰度」就是设置入口**：它打开原来齿轮打开的那张面板（面板里还有线路与弹幕各项），标签显示的是
  正在播的画质，所以这个控件是在陈述当前值，而不是描述自己。
- **主播名只在没有下方动作行的布局里出现**（全屏、竖屏满屏直播）。竖屏满屏且未关注时带一个「关注」
  药丸——**单向**，只有关注，没有取消关注。
- **离开播放页**：系统返回手势与左缘滑动；全屏时控件带里的「退出全屏」释放转屏锁（第一百三十三轮那条
  规则不变）。错误/离屏状态保留自己的「重试」「返回」药丸——那里没有画面可滑、也没有控件带可点。
- `FULLSCREEN_BAR_HEIGHT` 随之删除：弹幕层顶部只剩状态栏内边距，不再为一个已经不在的栏让出 60dp。

### 这个决定牺牲了什么（写清楚，不藏着）

- 竖屏 16:9 时，**画面上没有任何「离开」控件**。这是用户明确要求的；代价是第一次用的人只能靠返回手势
  或左缘滑动。错误态那条保住了：那里仍有「返回」。
- **播放页里不再能取消关注**。关注页与首页卡片上仍可以；播放页只保留「关注」这一个方向。
- 「刷新」不是主流直播页的控件（主流靠断流重试与重进）。保留它是因为这个项目自己需要它（强刷签名
  地址），代价是控件带里四个按钮比主流多一个。

### 用例

PlayerControlsTest / PlayerChromeTest 里描述顶栏与星标的用例全部改写，保留各自想钉的东西：

- 控件带的 48dp 与 `Role.Button`（清晰度是带文字的 `Surface(onClick)`，只量尺寸）；
- 全屏不再有关注控件（星标与「取消关注」都为 0）；
- 竖屏满屏有且仅有一个「关注」，点它发 `ToggleFollow`，且播放页从不提供「取消关注」；
- 竖屏画面不再画「返回」；横屏「用户转的」没有退出控件、按钮转的有且仅有一个且它会释放转屏锁；
- 弹幕首行仍在控件带**上方**（原来是顶栏下方，比的是布局出来的边）；
- 紧凑窗口里控件带整体不画。

`PlayerLandscapeTest` 改成点「清晰度」进设置面板（原来点齿轮）。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| JVM 单元测试（含改写的播放页用例） | ✅ |
| `lintDebug`（全模块） | ✅ 0 error |
| 仪器测试（含截图门禁） | ✅（基线更新后） |
| Release assembly（R8） | ✅ |
| CI | ✅ 三次红灯后收敛：`00641fd` 缺导入、`6762e8c` 测试缺导入、`5601cb7` 控件带在场代理选错节点 |

### 截图

门禁第一次真正发挥作用：它把 12 张播放页渲染判成 CHANGED，我逐张看过再更新基线。看过四张关键的：

- `17-player`：干净画面 + 底部控件带（弹幕/原画/刷新/全屏）+ 下方动作行与弹幕列表；
- `17b-player-fullscreen`：左下主播名 + 右下控件带，没有顶栏；
- `17e-player-vertical`：同上，且因该夹具已关注，没有「关注」药丸；
- `19-player-error`：主播未开播 + 重试/返回，**不铺控件带**，下方动作行照旧。

### 记在案上的

- **「重复的控件」不一定长得像重复**：星标与「关注」药丸是同义，但一个是图标、一个是带文字的按钮，
  眼睛不会把它们排在一起，只有把页面摊开看才发现是同一个动作。
- **手势够不够用，取决于平台**。第一百八十八轮加返回箭头时的理由是「手势没人发现就不算控件」，
  这一轮去掉它的理由是「每台手机都有返回手势」——同一句话在两个年代都成立，结论相反。这次由用户拍板。
- 又一次：**文本替换插代码会漏导入**。三次红灯里两次是导入（产品代码一次、测试一次），都因为我是用
  文本拼接在改文件，而不是 IDE 的自动导入。

---

## 第一百四十五轮迭代：界面与功能审计 —— 换了对象，旧状态还在（三处）

用户：「查看界面和功能，看看还有哪些地方可以优化调整的」。

这一轮是**审计轮**：逐张看完 71 张截图、用 Pillow 在 PNG 上量像素（不是看缩略图猜），再把
UI 源码与既有测试分三路并行读一遍（首页/关注、搜索/设置/同步、播放页/弹幕/小窗）。审计清单
二十六条 + 三条「未核实」写进了 `loop-runbook.md` 的「第一百四十五轮的清单」，本轮做掉其中
四条——它们恰好是同一个形状：**换了对象，上一个对象的状态还在**。

### 缺陷一：换一个直播间，控件条不会出现

`PlayerContent` 是所有直播间、三种窗口尺寸（全屏 / 小窗 / 画中画）共用的**唯一**调用点，而
控件条的可见性是一个裸 `remember { mutableStateOf(true) }`：在 A 房间等满 4 秒（控件条自动
收起）→ 返回缩成小窗 → 点另一个房间，新房间**一开播就没有 弹幕/清晰度/刷新/全屏**，要先把
画面点一下。从小窗展开回同一个房间也一样（小窗不画控件条，但倒计时在里面照走）。

改法两处：`remember(state.room?.key)` 让可见性跟着房间走；`LaunchedEffect(compact)` 在展开
时重新计时。

### 缺陷二：点「清晰度」打开面板期间，倒计时照走

`清晰度` 是设置面板的入口，而收起倒计时不认识这个面板——挑一个画质、关掉面板，画面已经
没有控件条了：比较两次画质要多点两次。全屏下更糟，控件条是在**打开的面板背后**消失的，
读起来像面板把控件吃掉了。

改法：`PlayerContent` 新增 `settingsOpen`；面板在的时候不计时，关面板时重新计时（顺带把
「刚用过的控件」放回手边）。

### 缺陷三：换分区后，新列表停在旧列表的滚动位置

首页的 `gridState` 活得比它滚的那份列表长：ViewModel 换分区时先清空 `rooms` 再拉新的，网格
却按原来的行号接上——从半屏以下挑一个分区，新列表**直接从第 16 行开始画**，上面什么都没有，
也没有任何提示说上面还有东西（`rememberSaveable` 的 `LazyGridState` 正是为了「从播放页回来
仍在原处」才被保留的，所以不能简单清掉）。

改法：`shownSelection` + `scrollToItem(0)`。用 `remember`（**不是** `rememberSaveable`）存
「这一页组合时选的是哪个列表」，于是「换分区」与「从播放页回来」被分开：前者回到顶部，后者
仍然保留位置（`ScreenScrollRetentionTest` 原有的那条往返用例守着后者，新增的那条守着前者）。

**留了一条**：折叠的头部不会因为换分区自动展开（`collapsedPx` 只有手势会改），要展开得下滑
一下。可以接受——点分区前必须先把头部拉出来。

### 缺陷四（同批审计出来的可见缺陷）：搜索页选中的平台胶囊被裁掉一半

`11c-search-bilibili` 里那颗粉色胶囊只剩半个「B站」：滚动守卫只问「这颗 chip 在不在
`visibleItemsInfo` 里」，而**部分可见也算在里面**。按截图量：五颗 chip 各 62dp、间距 8dp、
行首 12dp → 内容 366dp，视口 320dp；第五颗在 x=292..354，屏内只剩 28dp。

改法：`selectionIsFullyVisible(offset, size, viewportStart, viewportEnd)`——完全在视口内才
不滚。`scrollToItem` 会被最大滚动量夹住，所以选中最后一颗时它落在右边缘而不是左边缘。

顺手记一条方法上的事：**这条几何断言在 JVM 上永远是绿的**（Robolectric 的中文字宽约 1px/字，
五颗 chip 在 320dp 里放得下，行根本不滚），`SearchPlatformSwitchTest` 里那条 `bounds.right <=
窗口宽` 空转了不知道多少轮。所以规则抽成纯函数，用设备实测的四元组（292, 62, 0, 320）钉住。

### 三次红灯（这一轮的代价都在这里）

三处产品改动本身一次就过，红的全在测试里，而且三次是三个不同的原因：

1. **`advanceTimeByFrame()` 一帧不够**——两条新用例在断言时读到的还是旧树。改成等 500ms。
2. **还是红，于是换 `runOnIdle` 写状态**——猜测是「快照没派发」，仍然红。
3. **把整棵语义树打进失败信息**（`printToString`），一次定案：`compact = true` 已经写进
   `MutableState`，而屏幕上仍是全尺寸控件条（`刷新=1 退出全屏=1`，主播名照旧）。真正的原因
   是这个类为了手推倒计时把 `mainClock.autoAdvance` 设成了 `false`，**冻结时钟下
   `waitForIdle()` 不会产生把测试线程的写入带进 composition 的那一帧**。新增 `apply { }`：
   `runOnUiThread` 写、临时打开 autoAdvance 跑一次 idle、再冻回去。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ **1045** 个用例（+5：播放页 3、首页 1、搜索 1），0 失败 |
| 仪器测试 | ✅ 82 个用例 + **71** 张截图（门禁比对通过） |
| Release assembly（R8） | ✅ |
| CI | ✅ `56c550f` 三个 job 全绿（四次推送后收敛） |

### 截图

只有 `11c-search-bilibili` 该变：逐像素确认差异只在 y=89..120（那一行 chip）上，其余一字
未动；新图里 B站 完整在屏（右侧留 12dp），代价是左端「全部」被切掉半个——滚动的必然，而被
选中项可读比默认项可读更重要。基线随之更新。

另外量到一个**新的 harness 现象**：拿本轮两次运行的 PNG 与基线比，逐字节不同的有 **9 张**，
全部在关注页（`07` / `07b` / `07d` / `07e` / `07f` / `26` / `29` / `32` / `34`），差值 0–30
字节。第八十六轮记的是「`07b`/`07c`/`07d` 三张不稳定」，实际范围比那更大。门禁的像素容差
（≤64 像素且单通道 ≤2）放行了它们，所以不影响判定，但「这些渲染到底哪一步不确定」还没查。

### 记在案上的

- **「状态没写进去」和「写了但没人读」在断言里长得一样**。这一轮花了三次 CI（约 40 分钟）
  才把两者分开，而分开它们的成本只是把语义树塞进失败信息。上一次同类教训是第八十七轮
  「`scrollToText` 只把目标顶到视口顶端」——都是**先让失败自己说话**更便宜。
- **冻结时钟是一种代价**：`PlayerChromeTest` 靠它才能手推倒计时，但同一个设置让测试线程的
  写入进不了 composition。以后在这个类里写「先藏起来、再让它回来」的用例，一律用 `apply {}`。
- **审计的产出比修的多得多**：这一轮改了四条，写进待办的是二十六条。逐张看 + 量像素能找到
  的东西，读代码找不到——「半个 B站」在截图里一眼就看见，在 `LazyRow` 的代码里看不出。

### 下一轮

`loop-runbook.md` 的「第一百四十五轮的清单」按「用户多久会撞上」排序，前四条是：竖屏满屏
身份行被裁成一个「·」（会改 17b/17c/17e 三张基线）、迷你窗盖住网格最后一张卡、长按拖动特别
关注只能挪一格、搜索空闲态大字号下提示被硬裁。
---

## 第一百四十六轮迭代：两处「被挤掉 / 被盖住」

用户看完第一百四十五轮的清单后说：「2.0× 字号下首页平台 tab 仍被切成一个字…这个不用管，
继续其他的改动」。所以清单第 25 条（2.0× 平台 tab）留在原地，这一轮做第 4、5 条——它们正好
是同一个形状：屏幕上有东西被别的东西挤掉或盖住，而用户没法用滚动或缩放把它找回来。

### 缺陷一：竖屏满屏与全屏的身份行被裁成一个「·」

`17b` / `17c` / `17e` 三张基线从第一百四十四轮起一直画着「● 一条小团团 ·」——后面那个孤零零
的点不是分隔符，是**被裁掉的人数**。

算术：控件条右侧四个控件（弹幕 48 + 清晰度 52 + 刷新 48 + 全屏 48 + 三个 2dp 间距）占 202dp，
320dp 窗口减去左右内边距后，身份区只剩约 **100dp**；而 `StreamerLine` 是一行 `Row`：名字
`labelLarge` 五个汉字约 70dp，加上「 · 12.9万人在看」约 83dp，一共 153dp。第二个 `Text` 拿到
剩下那 30dp，而单行 `Text` 默认 `Clip`，于是它画出一个「·」就没了。

改法：`StreamerLine` 新增 `stacked`，控件条传 `true`（名字一行、人数一行，每行都能拿到完整的
100dp）。顺带把「圆点 + 名字」抽成 `LiveDot` / `StreamerName` 两个私有 composable，**`RoomActionRow`
的行内形态逐参数不变**（那是全宽，标题才是那里决定高度的东西）——它用的五张渲染（`17` / `17d` /
`23d` / `28` / `37`）本轮逐字节未变，就是这条的证据。

### 缺陷二：小窗压住网格最后一行

小窗是 168dp 宽、16:9，即 94.5dp 高，距右边与底边各 12dp；两个网格的 `contentPadding` 底部只有
10dp。于是滚到底时，最后一行右侧那张卡的标题与主播名正好落在小窗底下——而 `LazyVerticalGrid`
到内容末尾就停，**再怎么滚也顶不出来**。

改法：`LiveHubRoot` 新增 `MINI_PLAYER_CLEARANCE = 168 × 9/16 + 12 + 10 ≈ 116.5dp`（由窗口自身的
尺寸算出来，宽度改了内边距会跟着改，不会两处数字各自漂移），首页与关注页两个网格在小窗在场时
用它当底部内边距。

这条**现有基线一张都不变**（`06b-home-mini-player` 停在列表顶部，内边距只在末尾看得见），所以
它会有一阵子只有测试证明：`MiniPlayerTest` 新增两条，滚到最后一张卡，断言卡底在窗口顶之上。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ **1048** 个用例（+3：身份行 1、小窗 2），0 失败 |
| 仪器测试 | ✅ 82 个用例 + **71** 张截图（门禁只判 17b/17c/17e，基线更新后通过） |
| Release assembly（R8） | ✅ |
| CI | ✅ `144ea88` 三个 job 全绿（两次红灯后收敛） |

### 截图

门禁这次报的 CHANGED 与预测**完全一致**（就那三张），这是第一次「先说会变哪几张、再用门禁
核对」而不是反过来。看过新的 `17e`（竖屏满屏）与 `17c`（全屏 + 弹幕）：身份区是
「● 一条小团团」+「12.9万人在看」两行，孤零零的「·」没有了；弹幕仍在画面上半部分，没有和变高
了的控件条撞上。`17b` 是同一套排布去掉气泡，未再单独看。

### 记在案上的

- **`PaddingValues` 没有 `(horizontal, top, bottom)` 这个重载**——它只有 `(all)`、
  `(horizontal, vertical)`、`(start, top, end, bottom)` 三种。第一次红灯是两处编译错误
  （`HomeScreen.kt` 与 `FollowScreen.kt` 各一条），**本地没有编译器**，所以照手感拼参数就会
  这样。改法用 `start/top/end/bottom`，语义与 `horizontal` 完全相同。
- **一次「预测 → 用门禁核对」是划算的**：第一百四十四轮是门禁先红、再去解释哪 12 张变了；
  这一轮反过来，只花一次推送就确认了影响面。前提是算得出来——身份行那条只看一处布局，小窗
  那条本来就是「基线不该变」。

### 下一轮

清单第 6、7、8 条：长按拖动特别关注只能挪一格（旧列表快照）、搜索空闲态大字号下提示被硬裁
且整页不可滚、同步页那句「系统会询问本地网络权限」只在不会弹窗的版本上显示。
---

## 第一百四十七轮迭代：拖动特别关注头像，不再一次只能挪一格

清单第 6 条。这一轮没有动渲染，也没有动协议：改的是一处「手势里读到了过期数据」。

### 缺陷是什么

长按拖动「特别关注」那一排头像换位置，**一次手势只能挪一格**。想从第 1 位挪到第 3 位，得长按
拖动、松手、再长按拖动一次。

### 为什么会这样

指针处理器是 `pointerInput(streamer.key, streamers.size)` 建的，捕获的是**手势开始那一刻**的
列表；而重新排序改变的正是那个列表。第一次移动后（A 从 0 挪到 1），列表变成 `[B, A, C]`，
可 `onDrag` 里 `streamers.indexOfFirst { ... }` 读的还是旧列表，算出的 `current` 仍是 0，于是
`target = 0 + 1 = 1`——A 已经在 1 了。`onReorder` 收到一个「移到当前位置」的请求，store 的
移动是幂等的，什么都不发生；累加位移又被清零，所以手指还在拖，头像却再也不动。

而这个处理器**不能在拖动中途重建**（重建会把正在进行的拖动取消掉），所以不能靠改 key 解决。

### 怎么修的

把「累计位移 → 下一个落点」抽成一个纯类 `AvatarReorder`：**列表每次调用都作为参数传进去**，
于是不存在「被捕获的列表」这种东西——这是修法本身，不是实现细节。组件里用
`rememberUpdatedState(streamers)` 取当前顺序，处理器照旧只建一次。

顺带把边界行为写成规则并钉住：没有真正移动（到头了）时**不**清零累加位移，所以贴着边界往回
拖第一个像素就有反应，而不是要先把整个槽位补回来。

### 用例

`AvatarReorderTest` 五条（纯 JVM，不碰 Robolectric）：

- 不足一个槽位：不移动；
- **两个槽位分两次喂**（回归用例：改之前这条必红，而「只喂一步」的断言在改之前也是绿的）；
- 一次喂 250px：直接挪两格；
- 顶到左边界后再反向：第一格立刻响应（累加位移没被吃掉）；
- 新的一次手势从零开始（上一次的 60px 不参与这一次）。

为什么不在 Robolectric 里真跑一次长按拖动：那需要 `down → 等过长按超时 → moveBy → up` 的
时序，这个项目此前没有一次成功过；而缺陷的所在（读旧列表）与手势本身无关，把列表变成参数就
已经在结构上消灭了它。手势那半仍然只有真机能验。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ **1053** 个用例（+5），0 失败 |
| 仪器测试 | ✅ 82 个用例 + 71 张截图（**逐字节未变**——本轮没有改渲染，这正是它的证据） |
| Release assembly（R8） | ✅ |
| CI | ✅ `a0e6872` 三个 job 全绿（一次通过） |

### 记在案上的

- **「捕获了快照」这类缺陷，修法是让捕获不可能发生**，而不是「记得每次都读最新值」。这一轮
  把列表变成参数，第一百四十五轮的播放页那次是把 `remember` 绑到 `room.key`——同一个思路。
- **只测一步的断言看不见这类 bug**。回归用例必须是「两步，中间列表变了」这个形状；写测试时
  先想「改之前它会红吗」，否则得到的是一条永远绿的线。
- 这轮是三次里唯一一次 CI 一次通过。区别不在运气：改动只碰一个纯类 + 一处调用点，没有基线
  影响，也没有新 API（第一百四十六轮那次的 `PaddingValues` 重载错误，就是「照手感拼参数」）。

### 下一轮

清单第 7、8 条：搜索空闲态大字号下提示被硬裁且整页不可滚（会动 `30`，可能连带 09/09c/10）、
同步页那句「系统会询问本地网络权限」只在不会弹窗的版本上显示（会动 13/13d/23c）。
---

## 第一百四十八轮迭代：搜索空闲态的提示在大字号下不再被裁

清单第 7 条。

### 缺陷是什么

`30-search-idle-large-font`（1.5×）里，空闲态那段说明的第二行「…可搜索斗鱼主播与直播间。」只画出
了上半截——像素 506–511 有字形，512 行往下整片是页面底色。而搜索页**没有任何滚动容器**，被裁掉
的字怎么也找不回来。

### 为什么会这样

搜索页的空态并不独占一屏：上面还有搜索框、平台 chip 行、以及（有历史时）「最近搜索」与「最近
看过」两条横条。1.5× 下这三块吃掉了约 640−237dp，留给提示的只有 ≈237dp，而这条提示需要 ≈292dp。
`StateMessage` 是一个 `Column(fillMaxSize(), verticalArrangement = Center)`——`Column` 按**剩余
高度**测量非加权子项，最后一个 `Text` 只拿到半行的高度，自带的裁切就把它切开了。

### 怎么修的

`StateMessage` / `EmptyState` 新增 `scrollable`：

```
BoxWithConstraints(fillMaxSize) {
  Column(fillMaxWidth().heightIn(min = maxHeight).verticalScroll(...).padding(32.dp), Center)
}
```

`heightIn(min = maxHeight)` 先给列一个「至少和可用空间一样高」的下限（所以 `Center` 仍然居中），
`verticalScroll` 再允许它**超过**这个下限而不是被裁。放得下时两者叠加与原来的
`fillMaxSize().padding(32)` **逐字节一致**——门禁这次只判了 `30` 一张，`09` / `09c` / `10` / `12*`
全部未变，就是这条的证据。

搜索页三处消息（空闲、无结果、多平台失败原因）都开了它：那个「四平台各说一句为什么没搜到」的
段落是最长的，也是同一类缺陷。

### 用例

`SearchScreenTest` 一条：空闲提示处在一个**可滚动容器**里。按滚动动作断言而不是按像素，因为
Robolectric 的中文字宽约 1px/字，这个溢出在 JVM 上根本不会发生——只有渲染能看见。

连带修：`SearchPlatformSwitchTest` 的 `scrollChipsTo` 原本用裸 `hasScrollAction()`，现在页面上
有两个滚动容器，选择器改为「有滚动动作且含『全部』chip」。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ **1054** 个用例（+1，另修一条既有用例的选择器），0 失败 |
| 仪器测试 | ✅ 82 个用例 + 71 张截图（门禁只判 `30`，基线更新后通过） |
| Release assembly（R8） | ✅ |
| CI | ✅ `e03f67a` 三个 job 全绿（两次红灯后收敛） |

### 记在案上的

- **`fillMaxSize() + verticalScroll` 不会居中**，`heightIn(min = maxHeight) + verticalScroll` 才会。
  这一轮的价值一半在这个组合上：它让「可滚」与「1.0× 一模一样」同时成立，而后者是能用门禁逐字节
  验证的。
- **改一个共享组件要先问「谁的渲染会变」**：`StateMessage` 被所有列表页的空态/错误态用着，所以
  `scrollable` 是**默认关闭**的开关，只有搜索页打开。默认打开就会一次改十几张基线。
- 又一次「一个共享容器多了一个滚动条，某个测试的 `hasScrollAction()` 就歧义了」——这类修改要顺手
  `grep` 一遍测试里的选择器。

---

## 第一百四十九轮迭代：同步页不再对所有设备都说「系统会询问本地网络权限」

清单第 8 条。

### 缺陷是什么

同步页「本机」卡片底部写着：「首次进入本页时，系统会询问是否允许 LiveHub 访问本地网络（标题类似
「选择要连接的设备」）——那是局域网同步需要的权限。选「不连接」后本页无法配对。」

而 `LocalNetworkAccess.enforced(sdk) = sdk >= 37`：

- API < 37 的真机**没有这个弹窗**，这句话是一条永远等不到的指令，还带着「选不连接就无法配对」的
  后果描述——紧挨着一个其实能用的配对按钮；
- 37+ 且未授权：首帧的标志就是 `blocked = true`，页面直接是红句，这句话**永远不会出现在它描述
  的时刻**；
- 37+ 且已授权：又回到「系统会询问」，用将来时描述一件已经发生完的事。

### 怎么修的

`SyncScreen` 新增 `localNetworkPromptEnforced: Boolean = LocalNetworkAccess.enforced(Build.VERSION.SDK_INT)`，
文案三分支：被拒（红句，**原文一字未动**）/ 该版本会询问（已是既成事实，陈述结果）/ 该版本根本
不问（不说权限，只说同步范围）。

参数化而不是直接在 UI 里读 SDK：Robolectric 这套只跑 API 34，两条文案都得能被渲染出来才能验证
（与设置页 `supportsDynamicColor(sdkInt = Build.VERSION.SDK_INT)` 同一套做法）。

顺带去掉了与副标题重复的 Wi-Fi 说明：页面副标题已经是「同一 Wi-Fi 下与已配对设备增量同步」，
卡片里再说一遍「两台设备接在同一个 Wi-Fi 里即可」正是第一百三十九轮清掉的「同一句说明写两处」。
1.5× 下那句话从五行变两行，卡片矮了一截。

### 用例

`SyncRowsTest` 两条：

- 不会询问的系统上，页面里**不得出现**「系统会询问」与「无法配对」（改之前这条必红）；
- 会询问的系统上，出现「系统已允许 LiveHub 访问本地网络。」，且不出现另一分支的「不需要额外权限」。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ **1056** 个用例（+2），0 失败 |
| 仪器测试 | ✅ 82 个用例 + 71 张截图（门禁只判 13/14/23c/31/35，基线更新后通过） |
| Release assembly（R8） | ✅ |
| CI | ✅ `5589516` 三个 job 全绿（两次红灯后收敛，都是门禁该报的） |

### 截图

看过 `13`（1.0×）与 `31`（1.5×）：提示句从四行变一行、从五行变两行，卡片矮下来，「同步内容」
更早出现。`13b`（记录卡在视口外）与 `13d`（被拒分支，红句没动）逐字节未变——门禁把这五张与那两张
分开判，说明改动范围就是那句文案。

### 记在案上的

- **「设备能力」和「会话状态」要分开**：`localNetworkBlocked` 是会话里被拒的结果，`enforced` 是
  设备的属性。原来两者混在一句文案里，于是两种设备读到同一句话，而它最多对其中一种成立。
- 文案类缺陷也要有断言。**断言写成「不该出现什么」比「应该出现什么」更有证明力**：前者在改之前
  是红的，后者在我写错一个标点时也会红，但红的原因不同。
---

## 第一百五十轮迭代：两处「列表说明自己状态的话」说错了

清单第 14、23 条。

### 缺陷一：关注页没有任何关注时，整页没有标题

`if (state.followed.isEmpty()) EmptyState(...)` 只画空态，`FollowHeader`（含 `PageHeader`「关注」
与「4/5 正在直播」）一个字都不组合。于是**首次安装落到的第一屏没有「关注」三个字**，而取关最后一个
主播时标题也会突然消失、内容上移一个 masthead 的高度。这与代码库自己的规矩相反：
`PageHeader` 的 KDoc 写着「每页都以它开头」，第一百零四轮就是为此统一了关注/同步/设置三页。

改法：空态上方保留 `PageHeader(title = "关注", inset = 12.dp)`，空态用 `weight(1f)` 吃掉剩下的
高度（仍居中）。不传副标题——「0/0 正在直播」是噪声，空态正文已经解释了为什么空。

### 缺陷二：「已经到底了」把注释点名的那个平台排除了

首页条件是 `!hasNextPage && rooms.size < 21`，而紧挨着它的注释写着「只有真正只提供一页短列表的
平台会落进这里——Bilibili 的热门 tab（110 个房间，但没有第二页）和抖音的 feed（六条）」。110 < 21
不成立：**注释点名的平台恰好是唯一看不到这句的**，110 间的网格滚到底什么都不说，读起来像加载失败。

数量门槛原本是在替「这个平台只有一页」说话，而那件事实平台自己已经用 `hasNextPage` 报了。改成纯
函数 `showsEndOfList(hasNextPage, roomCount) = !hasNextPage && roomCount > 0`，网格只负责调用。

### 用例

- `FollowUnfollowTest`：「空态仍然说得出这是哪一页」（把 `followed` 清空后断言「关注」与
  「还没有关注的主播」都在）。
- `EndOfListHintTest` 四条：110 间单页 → 有；6 条 feed → 有；`hasNextPage = true` → 没有；
  0 条 → 没有（空态自己已经解释过，再加一行是噪声）。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ **1061** 个用例（+5：关注页空态 1、到底提示 4），0 失败 |
| 仪器测试 | ✅ 82 个用例 + 71 张截图（门禁只判 `08`，基线更新后通过） |
| Release assembly（R8） | ✅ |
| CI | ✅ `f04efc9` / `72153ae` 两次推送后收敛（第一次只是门禁该报的那一张） |

### 记在案上的

- **注释和代码打架时，先看是谁在替谁说谎**。那条注释是对的（B站热门确实只有一页），错的是
  `rooms.size < 21` 这个代理条件——平台已经用 `hasNextPage` 直接回答了它想表达的问题。这类
  「用间接量代替直接量」的条件，改法一律是换回直接量。
- 空态与「页面的名字」是两件事：`EmptyState` 是内容区的一个状态，`PageHeader` 是页面的身份。
  把后者塞进前者的分支里，就得到「某些状态下没有页面名」这种结果。

---

## 第一百五十一轮迭代：画面看着像坏了，其实是某种状态

清单第 12、13 条。两条都在播放页，共同点是：**屏幕上有一件正在发生的事，而画面上没有任何东西
说明它**。

### 缺陷一：全屏与竖屏满屏下，弹幕的四种状态长得一样

`DanmakuPanel` 只在 `!fullscreen && !verticalFullBleed` 时组合，而弹幕的四种状态（连接中 /
已连接但没人说话 / 重连中 / 连接失败）的文案全在那里面。于是全屏看一个抖音直播间时：socket 死了，
和「没人说话」，是**同一幅画面**；平台给的原因（比如 `403 未授权`）要退出全屏才看得到。

改法：失败时在画面顶部加一行「弹幕连接失败：<原因>」（白字 + 深色半透明底，`statusBars` 内缩）。
**只在失败时出现**——另外三种是正常状态或已经用转圈表达过，压一条线在能播的画面上只会是噪声。
另外注意：失败意味着没有气泡在飞，所以这行字不会和弹幕轨道撞上。

### 缺陷二：小窗与画中画里的暂停流，是一张没有任何标识的冻帧

「已暂停」徽标被 `!compact` 关掉了（理由是不必在小窗里解释「双击继续」），但小窗同样是一张冻结的
画面：**「我按了暂停」和「流卡死了」是同一幅画面**，画中画里系统也不给播放控件。补一个小号
「▸ 已暂停」徽标（同一套 `Surface` + 黑底白字，字号与内边距各小一档）。

`PictureInPicture.shouldEnter` 不看 `playerPaused` 这条**保持原样**：拒绝暂停态会让「暂停后去查
资料」变成掉帧，而徽标已经解决了「看不出来」的问题。

### 用例

`PlayerChromeTest` 三条：全屏失败时有一行「弹幕连接失败：403 未授权」；socket 正常时**没有**这行
（否则这条线永远在那儿，等于没说）；小窗暂停时有一个「已暂停」。三条都在改之前是红的。

新增渲染 `17f-player-fullscreen-danmaku-failed`：提示在画面顶部居中，底部身份行与控件条不受影响。
比较器按约定把新文件报成 `new` 而不判红，随后把这张补进基线。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ **1064** 个用例（+3），0 失败 |
| 仪器测试 | ✅ 83 个用例（+1 张渲染）+ **72** 张截图 |
| Release assembly（R8） | ✅ |
| CI | ✅ `9ef463d` 三个 job 全绿（一次通过；新渲染按约定只报 `new`） |

### 记在案上的

- **「状态在界面里有没有出口」是和「状态存不存在」分开的问题**。回头看这一轮的第一条：状态一直在
  `UiState` 里，ViewModel 也一直把它填对，只是全屏这种布局里没有任何组件读它。检查这种缺陷的方法
  不是读 ViewModel，而是问「这个字段有哪些读者？它们在哪些布局里被组合？」
- **新渲染不必和基线改动挤在一次推送里**：比较器对 `new` 文件的处理（只报不判）让「加一张图」可以
  先落地、再补基线，省掉一次空闲的等待。
---

## 第一百五十二轮迭代：三处「代码说的和做的不一致」

清单第 21、22、26 条。

### 缺陷一：滑动中的那一页画的是上一个平台的卡片

`HomeScreen` 的 `HorizontalPager` 上方有一条从第四十四轮就写着的注释：「A page mid-swipe shows its
skeleton.」——而 `isCurrent` 只被用在 `RefreshableBox.enabled` 与 `LoadMore` 的派发上。`state.rooms`
在手指松开之前仍属于**正在被拖走**的那个平台，于是拖进来的半页是它的副本；而 `PrimaryTabRow` 用
`pagerState.currentPage` 决定选中，过半时新平台的标签已经加粗变红了。几百毫秒的「虎牙被选中，
画面是斗鱼」。

改法：`when` 的第一个分支 `!isCurrent -> StreamerGridSkeleton()`。`PlatformPage` 从 `private` 改成
`internal`，新增 `PlatformPageTest` 两条：当前页画出房间；**不是当前页时一个房间都不画**。后一条在
改之前是红的——这是第一次让那段注释和代码对得上。

### 缺陷二（防御性）：清晰度胶囊没有上限，会把旁边两个按钮挤成 0 宽

`StripQualityChip` 的标签没有 `overflow`、胶囊没有 `widthIn`，而它在一个没有权重的 `Row` 里：一个长
画质名（平台下发「蓝光20M」，或 2.0× 下的「清晰度」兜底）会让后面两个 48dp 按钮拿到 **0 宽约束**，
于是消失的不是标签而是刷新/全屏。加 `widthIn(max = 96.dp)` + `Ellipsis`。

**这条是防御，不是已验证的缺陷**：真实平台是否下发 6 字画质名从未核实，而 Robolectric 的字宽让它在
JVM 上量不出来，所以没有测试。现有标签最宽 81dp（2.0× 的「原画」），基线逐字节未变——也就是「这条
今天什么都不改」的证据。

### 缺陷三：`BilibiliCategories.HOT_ID` 没有任何读者

聚合入口走 `Category.ALL_ID`（"all"），`BilibiliArea.decode` 把「不是 `parent:area` 的东西」一律当
`HOT`，所以 `HOT_ID = "0:0"` 在产品代码里零读者，只有它自己的测试在用。删掉，测试改用字面量继续钉
解析规则（`0:0` 这种形状是参考项目与旧选择用的 id）。

**顺带更正清单第 26 条**：它另外两处（`DouyinCategories` 零调用、`DanmakuMessage.userLevel/
fansClubLevel` 无人读写）**在更早的轮次里已经不存在了**——`DouyinCategories` 现在叫
`DouyinCategoryCatalog` 且被 `rooms` 用着，那两个字段在 `Models.kt#L191-L198` 的 KDoc 里记着「已删」。
第一百四十五轮的清单是抄第四十八轮的，抄的时候没有复核；这类「继承来的待办」以后要 grep 一遍再排期。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ **1066** 个用例（+2），0 失败 |
| 仪器测试 | ✅ 83 个用例 + 72 张截图（全部逐字节未变——本轮不动渲染） |
| Release assembly（R8） | ✅ |
| CI | ✅ `4cb4969` 三个 job 全绿（一次通过） |

### 记在案上的

- **一条注释可以在代码里活过一百轮**。「`isCurrent` 决定要不要画骨架」这句话从第四十四轮起就写在
  那儿，中间被读过很多次，但没有人拿它跟代码比。这一轮的测试（「不是当前页时不画房间」）是那条注释
  的第一个证据。
- **删除一个常量的判断标准是「有没有产品读者」，不是「有没有引用」**。`HOT_ID` 有两个引用，全在测试
  里；测试引用自己维护的常量，等于没有读者。

---

## 第一百五十三轮迭代：设置页三处小毛病（其中一处改了两次）

清单第 17、18、19 条。

### 1. 「添加」在输入框空着时仍可点

`enabled = !atCap`，真正的拦截在 body 里的 `if (keywordDraft.isNotBlank())`：亮粉色、可点、点下去
什么也不发生——正是第一百四十一轮在同步页消灭过的形状。改成 `!atCap && keywordDraft.isNotBlank()`。

连带改了两条既有用例：`BlockedKeywordLimitTest` 里「未到上限 → 添加可点」的两条原本在**空输入框**上
断言 `assertIsEnabled`，现在要先打一个词进去。它们本来要证明的是「上限不是拦它的原因」，这么改之后
更纯了。另加一条「空输入时是灰的」——改之前是红的。

### 2. 屏蔽词输入框与卡片同色（这条改了两次）

第一次：`TextFieldDefaults.colors(containerColor = surfaceContainerLow)`。
- **编译错**：filled `TextField` 没有 `containerColor` 这个参数，容器色是**分状态**给的（focused /
  unfocused / disabled / error），同一个值要写三遍。
- 编译通过之后渲染出来**什么都没变**：`Theme.kt` 里 `surfaceContainerLow` 也映射成 `SurfaceLight`
  （它是 `ElevatedCard` 与 `ModalBottomSheet` 读的那个 token）。逐像素比对新旧两张 `39` 的字段区域
  （30..210 × 400..470）完全相同，才确认这次改动是空转。

第二次用 `surfaceContainer`（#F1F1F4）——这个主题里真正「比卡片暗一步」的那一档。新渲染里字段是一块
浅灰底，卡片仍是白的，字段区域的主色从 `#FFFFFF` 变成 `#F1F1F4`。

### 3. 「已登录。登录后可以获取原画清晰度…」

前半句说已经登录，后半句还在承诺「登录后可以」。改成「已登录。可获取原画清晰度，并在弹幕中显示你的
身份。」

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ **1067** 个用例（+1，另改两条既有用例的前提），0 失败 |
| 仪器测试 | ✅ 83 个用例 + 72 张截图（门禁只判 16、39，基线更新后通过） |
| Release assembly（R8） | ✅ |
| CI | ✅ `fb76195` 三个 job 全绿（三次红灯后收敛） |

### 截图

看过 `16`（账号卡文案）与 `39`（2.0× 的屏蔽词卡：字段是一块 #F1F1F4 的底、「添加」是灰的）。其余 69
张逐字节未变。

### 记在案上的

- **三个错误，三种发现方式**，值得按顺序记：`containerColor` 那个参数不存在 → **编译器**抓到；
  `surfaceContainerLow` 是纯白 → **渲染 + 逐像素比对**抓到；「添加」的 enabled 与 body 的守卫不一致 →
  **读代码**抓到。前两个是本机没有编译器时的典型代价。
- **`Theme.kt` 的 token 映射不是 M3 的默认值**：`surfaceContainerLow` 与 `surfaceContainerHighest`
  都指向白色卡片，因为「卡片是白的、页面是浅灰」是这个主题的决定。写「比卡片暗一步」这类代码时，
  必须去 `Theme.kt` 确认那一档到底是什么色，不能按 M3 的语义猜。
---

## 第一百五十四轮迭代：搜索页只剩一套胶囊语言

清单第 10 条。

### 缺陷是什么

搜索页上相距约 70dp 的两行 chip 是**两套语言**：平台行是 `LiveHubFilterChip`（填充、无边框），
最近搜索是 Material 的 stock `AssistChip`（**描边**、底色透出页面）。两者尺寸相同，而更重的那一颗
反而是次要控件——眼睛会先看到最近搜过的词，而平台切换器才是这一页的主控件。

顺带：「清空历史」带着 `start = 4.dp`，叠上 `TextButton` 自己的 12dp 内距，标签从 16dp 起，而上面的
「最近搜索」标题与胶囊都在 12dp——4dp 的错位，读起来是失误而不是决定。

### 怎么修的

新增 `LiveHubAssistChip`：仍然用 `AssistChip`（语义上它是一次动作，role 与 ripple 都对），只把
`containerColor` / `labelColor` 换成与筛选 chip 同一组 token，并把 `border` 设成 null。「全 app 一种
胶囊」这条规矩于是对「筛选」和「动作」两类都成立了。

`清空历史` 的 `start = 4.dp` 去掉。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ **1067** 个用例（这一轮没有加，见下），0 失败 |
| 仪器测试 | ✅ 83 个用例 + 72 张截图（门禁只判 `10`，基线更新后通过） |
| Release assembly（R8） | ✅ |
| CI | ✅ `fb06bd8` 三个 job 全绿（两次红灯后收敛） |

### 这一轮没做到的事（写清楚）

**「清空历史」的对齐没有断言，也断言不了。** 第一版测试比的是标签的左边距，CI 报
「27.0 对 12.0」。不是修复没生效：Robolectric 的中文字宽约 1px/字，`TextButton` 的最小宽度 58dp
会把四个字的标签居中，于是标签落在 27dp——与周围的内缩无关。这条对齐在 JVM 上量不出来，所以删掉
断言、在测试文件里写明理由，证据交给 `10-search-history` 那张渲染。**这是这一轮唯一没有测试的改动**，
理由写在代码旁边，不是「忘了」。

### 截图

看过新的 `10-search-history`：最近搜索的四颗胶囊与平台行同一套填充无边框，「清空历史」与
「最近搜索」标题、胶囊的左边缘都在 12dp。

### 记在案上的

- **「同一页上两种同尺寸控件长得不一样」比「两种控件各自都不好看」更值得修**：前者让层级读不出来。
- **用户说「继续」不等于「可以跳过需要拍板的项」**：「已关注」药丸的对比度（1.10:1，WCAG 非文本 UI
  要 3:1）留在了清单里没动——三种改法（描边 / 换容器色 / 改成文字按钮）视觉代价不同，得先定方向。

---

## 第一百五十五轮迭代：屏蔽词列表折叠，别再把它下面的东西推到 5 屏外

清单第 20 条。

### 缺陷是什么

每个屏蔽词是一行 56dp 的 `ListItem`，而上限是 50 个，全铺在同一张卡片里：满列表约 **2800dp** 的
卡片，把「存储」卡（以及清除缓存，这一页最常回来找的东西）推到 ≈3300dp、也就是五屏开外。词少时
完全正常，所以这是个长尾问题——但它正好落在这一页最常被访问的那个控件前面。

### 怎么修的

卡片只铺前 5 行（`KEYWORDS_PREVIEW`），后面跟一行「还有 N 个，展开」/「收起」。这一行**整行可点**
（56dp 的 `ListItem` + `clickable`），不是 `TextButton`——后者会把点击区域缩到贴着标签那么小，这正是
这一页别处刚修过的形状。展开状态是页面级 `rememberSaveable`：滚出组合再滚回来不会自己收起，换屏则
跟着页面走。词数 ≤ 5 时那一行根本不出现。

### 用例

`BlockedKeywordLimitTest` 两条：

- 20 个词：只铺 5 行（`词0` 在、`词5` 不在），点开「还有 15 个，展开」之后 `词5` 在、`收起` 在；
- 2 个词：没有「收起」，也没有任何含「展开」的节点（防止「还有 0 个」这种行）。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ **1069** 个用例（+2），0 失败 |
| 仪器测试 | ✅ 83 个用例 + 72 张截图（**一张基线都没变**——现有夹具最多 3 个词） |
| Release assembly（R8） | ✅ |
| CI | ✅ `1518a42` 三个 job 全绿（两次红灯：一次缺两个测试导入） |

### 记在案上的

- **又一次「文本拼接改文件漏了导入」**（`performClick`、`onAllNodesWithText`）。这一条已经记过三次了；
  彻底的解法是本地能编译，而本机没有 Android SDK——所以退而求其次：新写的测试**先在手边把用到的
  测试 API 列一遍**，再落文件。
- **长尾问题也能用「不变量」验**：这一轮的断言都不是「卡片高度」，而是「只铺 5 行」「点开后铺满」
  「短列表没有那一行」——与字体度量无关，所以在 JVM 上是真断言（不像上一轮那条对齐）。
---

## 第一百五十六轮迭代：骨架屏与真实行的几何；「生成匹配码」在已有码时的文案

清单第 15、16、24 条。用户点名这三条，并明确「已关注」药丸那条不改（已记进 runbook 第 11 条：
用户拍板保持现状，不要再排期）。

### 1. 首页网格骨架每一行矮 32dp

真实卡片（`StreamerCard`）封面下的文字块是 **68dp**：8dp + 两行 `titleSmall`（2 × 20dp）+ 4dp +
`labelMedium` 那行（16dp）。骨架只有 `8+12` 与 `6+10` = **36dp**，行距还是 10 而真网格是 12，内边距
四边 12 而真网格是 12/10。于是数据到达时第 2、3 行各下跳 34 / 68dp——整页像被"往上抽"了一下。

现在骨架按同一组数字画：8dp + 20dp + 20dp + 4dp + 16dp，内边距与行距照抄网格。**这些高度写成 dp
而不是 `MaterialTheme` 的排版值**：骨架描述的是瓦片的**形状**，而真实瓦片的标题行高是排版自己的
事；骨架跟着字号变，就等于承诺一个真实瓦片并不会长成的样子。

### 2. 搜索骨架的封面几何与结果行不同

骨架：`start = 8.dp` + 100×66 + 间隔 8。结果行（`StreamerSearchCard`）：`start = 2.dp` + 104×68 +
间隔 10。注释从第十轮起就写着「Same cover width, gap and padding as `StreamerSearchCard`」——**注释
说了十轮，代码一直不一样**。加载完成那一瞬整列缩略图左移 6dp、放大 4dp。

修法不是"把数字改对"，而是**让两个数字只剩一份**：`SEARCH_COVER_WIDTH` / `SEARCH_COVER_HEIGHT` 放在
`StreamerCard.kt` 里由结果行与骨架共用，漂移在结构上不再可能。内缩与间隔改成 2 / 6 / 10，比照结果行。

### 3. 「生成匹配码」在屏幕上已经有码时是错的

匹配码是进页就有的，倒计时在跑——那一刻按钮不做"生成"，做的是"换一个"。改成按状态切：有效码 →
**「换一个匹配码」**；没有码或已过期 → 「生成匹配码」。没有用「重新生成」：第一百三十九轮正是把
三个「刷新」形状的控件分开命名的（`生成匹配码` / 裸刷新图标 / `重新扫描`），再加一个「重新-」会
把那一次的工作还回去。

### 用例

`SyncRowsTest` 两条：有效码时出现「换一个匹配码」且**没有**「生成匹配码」；已过期时反过来。

前两条几何修复**没有断言**，理由是两种不同的：
- 封面的尺寸已经是共用常量（结构上无法漂移），能测的只剩内缩与间隔，而它们与文字无关、也只在
  渲染里看得出；
- 骨架与真实卡片的**高度**在 Robolectric 里量不准（中文字宽是桩），真网格的瓦片高度由文字撑开。

证据是 `04-home-loading` 与 `11d-search-loading` 两张渲染，都逐张看过。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| `:app:lintDebug`（全模块） | ✅ 0 error |
| JVM 单元测试 | ✅ **1071** 个用例（+2），0 失败 |
| 仪器测试 | ✅ 83 个用例 + 72 张截图（门禁只判 04 / 11d / 13 / 13d / 31 / 35） |
| Release assembly（R8） | ✅ |
| CI | ✅ `eeb4336` 三个 job 全绿（两次红灯，都只是门禁该报的） |

### 截图

- `04-home-loading`：骨架现在是「封面 + 两条标题条 + 一条短元信息条」，行距与真网格一致；
- `11d-search-loading`：封面对齐到 14dp、104×68，与结果行同一列；
- `13-sync`：卡片标题行右侧从「生成匹配码」变成「换一个匹配码」，而码正在倒计时。
- `23c-sync-dark` **没有变**：那张夹具里没有有效匹配码，文案仍是「生成匹配码」——这条差异本身
  就是"按状态切文案"的证据。

### 记在案上的

- **注释写着「与 X 一致」的十轮里，代码可以一直不一致**。这类注释不是文档，是**承诺**；能把它变成
  结构（共用常量、共用组件）就别留在句子里。这一轮两条几何修复正好是两种做法：一条靠共用常量，
  一条只能靠把数字抄对（骨架与卡片的形状本来就不是同一个组件）。
- **「一把尺子量两个东西」比「把两个东西都调准」更省事**：`SEARCH_COVER_*` 一共两个常量，比在
  两处各写一遍数字，少一个以后会忘的同步点。

---

## 第一百五十七轮迭代：全项目审查——跨页状态、搜索重试、可访问性与工程门禁

用户这一轮的题目是「审查整个项目，优化代码，标准化规范化，界面好看功能好用」。这次不是
单点修补：先做了三路只读审查（核心逻辑 / 界面与无障碍 / 构建测试规范），把每条结论对照源码
和现有回归测试复核，再按「用户多久会撞上 + 改动能否验证」筛选实施。旧的 156 轮记录、已明确
不改的「已关注」药丸、已接受的 2.0× 首页 tab 等都没有重开。

### 功能与状态

1. **搜索页切平台后，首页仍拿旧平台的分区与房间**
   `selectSearchPlatform` 改了共享的 `UiState.platform`，却按旧注释「首页数据不动」保留着
   斗鱼目录；回到首页时平台标签是虎牙，分类和列表仍是斗鱼，翻页还会把斗鱼的 `categoryId`
   发给虎牙。新逻辑切到另一平台时清掉由平台派生的浏览字段并标记 `browseNeedsReload`，
   真正进入首页（底部导航或返回）才 `loadCategories`。不在搜索过程中直接拉目录，避免
   两个页面共用同一个 `loading` / `error` 槽而互相盖状态。
   新增 `SearchPlatformBrowseConsistencyTest`：四个假适配器各有不同目录与房间，验证切到虎牙
   搜索时不残留斗鱼数据，进入首页后请求的是 `huya:huya-cat` 并展示虎牙房间。
2. **空列表错误态点「重试」被当成下拉刷新**
   首页 `refresh()` 把所有首页刷新都传成 `pullToRefresh=true`，于是 `loading` 一直是 false，
   房间为空的页面在重试期间显示「现在没有人在直播」。改成只有已有房间时才走下拉态；空列表
   重试回到 `loading=true, error=null`。`CancelledRequestStateTest` 新增阻塞房间请求的用例，
   断言重试期间是 loading 而不是 refreshing。
3. **关闭小窗后 `loading` 遗留，首页刷新与翻页一起失效**
   首帧解析中关掉小窗，`playbackJob.cancel()` 的重抛分支不会复位 `openRoom` 写下的
   `loading=true`；共享的 `hasMore` 因此恒 false，首页下拉按钮也不可点。`closePlayer` 现在
   明确复位 `loading` 与 `error`。`CancelledQualitySwitchTest` 新增「首帧解析中关闭」回归。
4. **抖音分区与兜底 feed 同时失败被当作成功空列表**
   `DouyinApi.feed` 曾吞掉 IOException / 非 2xx / JSON 解析错误，`DouyinAdapter.rooms` 又把
   失败兜底成 `emptyList()`；上层仓库看不到异常，不重试也不报错。现在 feed 的失败直接上抛，
   只有真正成功的空结果才返回空页；分区失败、feed 成功时仍保留原有降级。
   `DouyinPartitionFallbackTest` 加两条（传输失败 / 畸形响应），`DouyinCancellationTest` 里
   旧的「普通失败仍返回空页」改成「两个来源都失败时异常到达调用方」。
5. **搜索下一页失败后没有重试入口**
   单平台加载更多失败时只弹瞬时 snackbar，游标还在、`searchHasMore` 仍真，但没有可见控件
   再触发。新增 `UiState.searchPagingError`：失败后保留已显示的结果与游标，列表底部渲染
   `InlineErrorNotice`，点「重试」重新发 `LoadMoreSearch`；查询变化、换平台、重新搜索会清空。
   `SearchPagingTest` 验证失败保页、保留游标、重试清错；`SearchScreenTest` 验证结果仍显示、
   错误与重试在列表里。
6. **播放器自动重试的延迟任务跨 URL 存活**
   `LivePlayer` 的 1.5 秒重试挂在 composition scope 上，切换清晰度/房间后仍会对新的
   ExoPlayer 调 `prepare()`，并按错误发生时的旧 `resume` 快照覆盖用户刚选的暂停；同一处还
   把当前 URL 的 `PlaybackAttempt` 写进了首次组合捕获的旧 state，切清晰度后的遮罩不更新。
   重试改为可取消的 `retryJob`，在 URL 改变/销毁/新错误时取消，并在延迟后校验当前 URL、
   读取实时 `currentPaused`；attempt 改为按 URL 持有、由 `rememberUpdatedState` 指向当前
   holder。这一条没有 ExoPlayer 级的新单测（JVM 无解码器，也没有可注入 player 的缝），由编译、
   既有 `PlaybackAttemptTest` 与后续真机观察兜底，明确记在案上。

### 界面与可访问性

1. **小窗遮住搜索/设置/同步底部**
   `MINI_PLAYER_CLEARANCE` 原来只给首页、关注页两个网格加了底部内边距；小窗在所有 tab 常驻，
   搜索最后一条、设置「关于」、同步最后一条记录滚到底仍会被盖住。三页的列表底部内边距现按
   `state.miniPlayer` 预留。`MiniPlayerTest` 增加三条，滚动到各页最后一个节点并比较其 bottom
   与小窗 top；小窗不在时仍用原内边距，现有基线不变。
2. **标签编辑器「添加」在空输入/重复标签时仍亮着**
   与第 153 轮屏蔽词同形：按钮可点、点后静默清空/无响应。改为 `canAddTag = trim 非空且不在
   已有标签`，`enabled = canAddTag`，只有真能添加时才清空草稿。`FollowTagsTest` 加空草稿与
   重复标签两条（按钮禁用）。
3. **2.0× 下「Pixel 7」被截成「Pixel…」**
   同步页本机设备名 `maxLines` 从 1 改 2；标题行右侧的长按钮仍在 2.0× 挤压左列，但名字换行
   后完整可读。只改 35 基线，13/23c/31 不变。
4. **特别关注头像条读屏方向错、且不播报是否在播**
   横向头像条的换位动作原叫「上移/下移」，改为「左移/右移」；合并的
   `contentDescription` 补上「直播中/未开播」，内部头像图不再重复报名字。
   `SpecialFollowSemanticsTest` 与 `DesignLanguageTest` 同步改描述和方向期望。
5. **播放设置「显示弹幕」的 Switch 是无名控件**
   原来 `Text` 与 `Switch` 两个独立语义节点，TalkBack 只读「开关，已开启」，整行也不能点。
   改为 `Row.toggleable(role=Role.Switch)` 持有唯一开关语义并带 `DANMAKU_SWITCH_TAG`，
   `Switch(onCheckedChange=null)` 只负责外观；`heightIn(min=48.dp)` 保留原行高，否则 22/22b/22c
   三张设置面板会整体上移 16dp（第一次 CI 已抓到，修后回归原基线）。`PlayerControlsTest` 在
   原节点上增加 ToggleableState 与标签文本断言。
6. **关注空态让用户去「页顶」找星标**
   实际星标在卡片封面右上角，特别关注入口已是「+」。文案改为「关注之后点卡片封面上的星标，
   把常看的主播放进特别关注。」`FollowUnfollowTest` 同步钉住，08 基线更新。

### 工程规范

- `check_assert_order.py` 改为**按文件 import 判定框架**，扫描全部模块的 `src/test` 与
  `src/androidTest`，混用 JUnit 4/Jupiter 直接报错；脚本内置自测覆盖两种框架、正反参数顺序与
  混用。原实现按 `core/`、`platform/` 路径猜，漏掉 `:app` 中真实存在的 Jupiter 测试
  `DouyuScriptSigningTest`；修复时已确认全仓当前 54 个 Jupiter 文件、82 个 JUnit 4 文件无混用。
- release workflow 的发布前质量门补跑同一组三道源码门禁（断言顺序、48dp 触控、自检），
  并在注释与 README 说明仪器测试/截图门禁仍只由 `ci.yml` 跑、tag 应从 CI 绿的提交创建。
- 新增根 `.editorconfig`，按仓库事实统一 Kotlin/KTS 为 2 空格、Python 4 空格、LF；
  `.gitattributes` 扩展文本文件行尾规则。没有硬上 ktlint/Detekt（会改动全仓格式、本轮无基线）。
- `libs.versions.toml`：`junit-platform-launcher`、`junit-vintage-engine` 改用 `junitJupiter`
  引用，Rhino 1.7.14 收进版本目录并由 `libs.rhino` 引用；删掉 `core:data` 里重复的
  `tasks.withType<Test>` 配置块。
- README 修正 `:core:designsystem` 不是纯 JVM 的错误、补充真实 CI 步骤与手动 diagnostics；
  截图 README 的 71→72 和错误 `python ci.py` 路径修正。另据 Material3 1.4.0 源码确认
  `PullToRefreshDefaults.Indicator` 在 `isRefreshing=true` 时确实切到
  `CircularProgressIndicator` 并动画到阈值，因此「右上角刷新没有反馈」的旧疑点不立为缺陷。

### 本轮验证

| 检查项 | 结果 |
| --- | --- |
| 源码门禁（断言顺序含自测 / 48dp / 比较器自测） | ✅ 本地运行通过；CI verify 通过 |
| `./gradlew lintDebug`（全部 Android 模块） | ✅ 0 error（Build & test 绿） |
| JVM 单元测试 | ✅ **1083** 个用例（+12），0 失败 / 0 跳过（147 份 XML 汇总） |
| 仪器测试 | ✅ **83** 个用例 + **72** 张截图；4 张有意更新，逐张查看，最终比较 0 changed / 0 missing / 0 new |
| Release assembly（R8） | ✅ |
| CI | ✅ `9fb4fb9` 三个 job 全绿（此前三红：缺 `assert` import 与抖音旧期望、有意截图差异；随后新小窗测试在冻结时钟下等 idle 卡住；最后一次是两条新断言节点歧义/旧描述） |

### 截图

- `07e-follow-tag-editor`、`32-follow-tag-editor-large-font`：空草稿时「添加」是禁用灰；
- `08-follow-empty`：引导语改为封面星标，不再指向页顶不存在的控件；
- `35-sync-huge-font`：2.0× 下「Pixel 7」分两行完整显示，且卡片/页面仍可滚动；
- 其余 68 张未变；22/22b/22c 在保留 48dp 行高后回到原基线。

### 记在案上的

- **共享一个字段，就要对它的所有消费者负责**：`UiState.platform` 同时是浏览和搜索平台，
  只改一半派生状态就是跨页错位。拆分字段是更大的设计改动；本轮用「延迟到首页再载入」保持
  现有单状态机与搜索的 loading/error 独立，后续若再增长，可把 `searchPlatform` 独立出来。
- **错误兜底不能把失败变成空成功**：空结果也是一条有效信息，只有成功响应才配得上它；
  传输/解析失败必须一路到达仓库的重试分类，否则用户看到的是谎报的「没人直播」。
- **可访问性改动也会改布局**：整行 `toggleable` 后 Material 的 Switch 不再自带 48dp 最小高度，
  三张播放设置基线全红；保留 `heightIn(min=48.dp)` 后恢复。门禁抓到的不是噪声，是真实回归。
- **新测试第一次卡住的是测试本身**：冻结时钟 + 不定进度动画下 `performScrollToNode` 会等 idle；
  沿用直接 `ScrollToIndex` 的路径即可。测试代码同样要按产品约束设计，而不是只看断言。
- **仍未做、留待后续的审查项**：同步发送序号只靠墙上时钟，时钟回拨 + 重启可能让新序号低于
  对端水位而被当重放；peer 表的读-改-写缺锁，同步/配对/解除关联并发可能丢更新。这两项触及
  同步持久化与并发模型，需要独立设计、迁移与并发测试，不在本轮混入界面/门禁批改。
