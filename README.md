# LiveHub

聚合直播 Android 客户端，使用 **Jetpack Compose** 与当前一代 Android 工具链构建。
支持 **斗鱼 / 虎牙 / 抖音 / 哔哩哔哩** 四个平台，并提供基于局域网的点对点
**跨设备同步**（关注列表 + B 站/抖音登录状态）。

> 仅用于学习与技术交流。所有直播内容与数据来自第三方平台接口，版权归第三方所有；
> 接口可能随平台变更而失效。

---

## 功能

| 模块 | 能力 |
| --- | --- |
| 首页 | 平台标签一行切换、聚合入口（全部直播 / 热门）默认选中、分组 + 分类 chip（三级分类内联）、直播间瀑布流（手机 2 列 / 平板 4 列）、滚动到底自动加载下一页 |
| 搜索 | 「全部」一次搜斗鱼/虎牙/抖音/哔哩哔哩，结果按平台分组、逐个说明哪个平台没答上以及原因；页内切换平台（换平台后自动用同一关键词重搜）、按平台搜索主播/直播间（单列宽行，两行标题 + 人气）、搜索历史、翻页（跨平台时每个平台各自持有游标）、失败重试 |
| 关注 | 一键关注/取消关注；长按拖动排序（顺序本身也会同步）；开播状态与平台筛选；长按直播间加自由标签、按标签筛选（标签随记录同步）；后台每 30 分钟刷新开播状态 |
| 播放 | Media3 (ExoPlayer) 播放 FLV/HLS，清晰度与线路切换，断流自动重试一次（换清晰度后重新计次），错误可重试；**横屏即全屏**（转回竖屏自动退出全屏；点「全屏」把窗口锁成横屏之后，顶栏、侧栏与返回键三条都能退出全屏并释放转屏锁），竖屏直播铺满窗口时同样有返回与关注；退出播放页缩成右下角小窗继续播（点小窗回去，× 或返回键停止，设置里可关掉，关掉即停止）；离开应用时缩成画中画（Android 8+，Android 12+ 由系统自动进入；设置里可关掉）；音频焦点跟随系统，不和别的音频叠着放 |
| 弹幕 | 四平台弹幕接入，滚动弹幕渲染，字号/透明度/显示区域可调，屏蔽词过滤，连接失败显示平台给出的原因 |
| 同步 | 局域网内按六位匹配码配对（不必输 IP）+ mDNS/网段扫描发现，HLC + 墓碑式增量同步；服务端在「应用在前台 + 已配对 + 自动同步开启」时持续监听，离开同步页只收回匹配码与设备发现 |
| 设置 | 深浅主题（跟随系统 / 深色 / 浅色）+ 可选 Material You 动态取色、弹幕开关、屏蔽词管理、图片缓存占用与清理、哔哩哔哩扫码登录、抖音扫码登录、版本号 |

---

## 技术栈

- **语言**：Kotlin 2.3.21，Java 17 目标字节码
- **构建**：AGP 9.5.0（内置 Kotlin 支持）、Gradle 9.8.2、Version Catalog
- **UI**：Jetpack Compose（Material 3）。导航是 `UiState.screen` 这一个枚举，没有 NavHost——
  `navigation-compose` 曾经在依赖里，但没有一行代码用它。主题集中在 `:core:designsystem`
  （`ColorScheme` / `Typography` / `Shapes` 三个系统都由 `MaterialTheme` 下发），动态取色
  （Material You）是可选项，默认关闭、使用品牌配色。控件一律用 `androidx.compose.material3`
  的官方实现（`NavigationBar` / `ListItem` / `FilterChip` / `Switch` / `Button` /
  `IconButton` / `ModalBottomSheet` / `Snackbar` / `Card` …）；只有视频画面、弹幕动画层、
  二维码与手势层是自己画的
- **播放**：AndroidX Media3 1.11.1（ExoPlayer + HLS）
- **网络**：OkHttp 5（HTTP + WebSocket）
- **存储**：DataStore Preferences
- **图片**：Coil 3
- **序列化**：kotlinx.serialization
- **编译目标**：compileSdk 37 / targetSdk 37 / minSdk 26

---

## 模块结构

```
:app                    单 Activity Compose 宿主、DI 容器、播放器与同步 UI
:core:common            退避策略、TTL 缓存、数值格式化（纯 JVM）
:core:model             跨模块共享的数据模型（Platform/Streamer/Category/…）
:core:network           OkHttp 封装、CookieJar、哈希与编码工具（纯 JVM）
:core:data              平台网关 + 重试/缓存策略（纯 JVM）
:core:sync              同步引擎、合并算法、HLC、LAN 服务端与传输层（纯 JVM）
:core:designsystem      Compose 主题：配色、排版、圆角（+ 可选 Material You）
:platform-api           平台适配器契约（LivePlatformAdapter）
:platform:douyu         斗鱼适配器
:platform:huya          虎牙适配器
:platform:douyin        抖音适配器
:platform:bilibili      哔哩哔哩适配器
```

`:core:common`、`:core:model`、`:core:network`、`:core:data`、`:core:sync`、`:platform-api`
与 `:platform:*` 是**纯 JVM 模块**，因此签名算法、协议编解码与同步合并逻辑都能在普通 JVM
单元测试中验证，不需要模拟器或 Robolectric。`:core:designsystem` 是 Android 库（Compose 主题），
`:app` 是 Android 应用壳。

---

## 跨设备同步设计

需求参考微信输入法的跨设备同步，实现上刻意避开了"上传覆盖"这种朴素做法：

1. **混合逻辑时钟（HLC）**
   每条记录带 `(physical, counter)` 时间戳。它像 Lamport 时钟一样保证全序，同时
   贴近墙上时钟，因此同步日志里的时间对人类仍然有意义。设备间时钟偏移不会导致
   旧数据覆盖新数据。

2. **墓碑（Tombstone）**
   取消关注不是删除记录，而是写入 `deleted = true` 的墓碑。这样"在平板上取消关注"
   不会被"手机上还没同步的关注"复活。

   墓碑只在**被确认之后**才回收。每次与某台设备完成一次交换，就记下"它已经持有本机到
   某个 HLC 为止的全部记录"（`TrustedPeer.confirmedHlc`）；一条墓碑不高于**所有**已配对
   设备的水位时才允许丢掉——此时没有任何设备还能拿旧记录把删除复活。没有配对设备时不
   回收：没人能确认，之后才配对的设备会让所有旧删除一起复活。按时间清（比如 30 天）是
   错的做法，它恰恰会在"离线更久的那台设备"上复活删除。

3. **设备 ID 决胜**
   两个设备产生相同 HLC 时，用设备 ID 比较，保证任意两台设备独立得出相同的合并
   结果。

4. **幂等增量传输**
   每个同步包带 `(deviceId, sequence)`。接收方记录已应用的最大序号，**重复到达的包按
   "无变化"处理**：不重复写入，也不当成失败——合并本身是幂等的，把重试判成错误会让协调器
   直接结束这次交换，连该发的增量和该收的新数据一起丢掉。

   序号从**墙上时钟**起算（`max(上一个 + 1, 当前时间)`），不是从 0 数起。水位存在
   `TrustedPeer` 里、跨进程存活，计数器却曾经每次启动归零：重启后的设备发出的
   1、2、3…… 全部低于对端已经应用过的水位，于是被逐条拒绝，同步"点了没反应"，
   要点很多次才能追平。时钟起算保证新序号永远高于这台设备此前发出去的任何值。

   推送只带**增量**：一次交换以 `pull` 的响应作为对端已有内容的证明，凡是双方版本
   相同的记录都不再发送，因此第二次同步的请求数减半。超大集合按
   `SyncPayload.MAX_RECORDS_PER_PAYLOAD`（500 条）分片，每片各自持有独立的
   `sequence`，所以部分传输失败后重试不会被当成重放而丢弃。

5. **配对即信任，地址随配对一起记住**
   一台设备显示六位匹配码，另一台输入即可关联，不需要填 IP 或端口——与微信输入法的
   跨设备配对一致。匹配码 5 分钟有效、只可用一次，并按来源地址单独限制尝试次数（因为
   配对会扫描整个网段，其他设备也会收到这次请求，全局计数会误伤）。配对成功后双方各自
   持有对方签发的随机密钥，之后所有请求都校验该密钥。同步只在同一局域网内进行，不依赖
   任何中心服务器。

   **只有 `/pair` 端点是无凭据的**，因为发起配对的那台设备还没有密钥可出示，六位码本身
   就是它的凭据。`/pull` 与 `/push` 一律要求密钥校验通过：它们曾共用一条"secret 为空且
   对方 id 未知就放行"的判据，结果同一 Wi-Fi 下任何程序发一个 `secret: ""` 的请求就能
   取走关注列表和登录 cookie（第五十九轮修）。

   配对与 mDNS 学到的地址会写进 DataStore（`PeerAddressBook` + `UserPreferences`），
   下次启动直接可用；地址过期（DHCP 换了租约）或 mDNS 被路由器拦掉时，同步会先用
   `ping` 探一下已存地址，不通就按设备 id 扫一遍本网段重新定位——配对一直有这条兜底，
   同步此前没有，所以在屏蔽组播的网络里只能一直报"不在线"。

**同步范围：关注列表 + 登录状态。** 播放与弹幕设置、搜索历史留在本机。

登录状态（第四十四轮加回）只包含两件事：B 站与抖音的会话 cookie，每个平台一条记录，
带 HLC 与墓碑——"手机上登录"和"平板上退出"因此有唯一的胜负，而不是两边各自复原自己的那份。
一条记录只可能送到**已配对**的设备：服务端在读到 payload 之前就用配对密钥校验过请求，
解除关联之后不再发送。payload 本身不加密（用户明确要求"只发给已配对设备"即可），
这条取舍写在 `SyncScope` 与 `CredentialStore` 的注释里。

第三十二轮曾把范围收敛到只剩关注列表，理由是当时另外两个范围从来没有真正工作过
（搜索历史连 `SyncTarget` 都没有，播放设置的记录集只有"从对端写入"这一条路径）。
那两个范围仍然不在，本轮加回的登录状态是另一种东西：它是用户不希望在两台设备上重复做的
第二件事，而且有实际请求。`SyncScopesTest` 在注册表、引擎与界面三层各钉了一条断言。

---

## 平台协议实现

各平台的签名与协议细节集中实现，并有对应单元测试：

| 平台 | 关键实现 | 测试覆盖 |
| --- | --- | --- |
| 斗鱼 | 播放签名优先**执行站点自己的 JS**（Rhino，`DouyuScriptSigner`），失败才回退到原生 Kotlin 公式（`DouyuSigner`）；`@=value/` 弹幕协议、小端帧 | 签名公式、弹幕编解码、JSON 映射、清晰度选择 |
| 虎牙 | Tars/JCE 二进制编解码、`wsSecret` 防盗链签名、HTML 内嵌流信息解析 | Tars 读写往返、签名参数顺序、弹幕解码、GBK 回退 |
| 抖音 | `X-Bogus`/`a_bogus` 签名、Protobuf 推送帧解码、gzip/zlib 解压 | Protobuf 编解码、弹幕字段提取、签名确定性 |
| 哔哩哔哩 | WBI mixinKey 签名、`w_rid` 列表签名、16 字节大端弹幕帧与 zlib 递归解析 | 签名公式、mixinKey 置换表、帧编解码、Cookie 合并 |

---

## 构建与验证

**本项目不在本地打包**：所有编译、单元测试、Lint 与 APK 产物都由 GitHub Actions 完成。

```
.github/workflows/ci.yml           构建 + 单元测试 + Lint + APK 产物 + 仪器测试
.github/workflows/release.yml      推 vX.Y.Z 标签时构建签名 APK 并发布 Release
.github/workflows/diagnostics.yml  手动触发的编译诊断，上传完整编译日志
```

CI 步骤：

1. JDK 17 (temurin) + Gradle 缓存
2. 安装 `platforms;android-37.2` 与 `build-tools;37.0.0`
3. 源码门禁（纯 Python，先于编译）：断言参数顺序按文件 import 判定 JUnit 4 / Jupiter、
   `IconButton` 48dp 触控目标、截图比较器 self-test
4. `./gradlew lintDebug`（覆盖全部 Android 模块：`:app` 与 `:core:designsystem`）
5. `./gradlew test`（全模块 JVM 单元测试；`:app` 同时使用 JUnit 4 与 Jupiter）
6. `./gradlew :app:assembleDebug` 与 `:app:assembleRelease`（独立 job 并行）
7. 上传测试报告与 debug APK
8. 在 API 34 模拟器上运行 `connectedDebugAndroidTest`
9. 把这一轮渲染出来的截图与 `.github/screenshot-baseline/` 比对（容差 ≤64 像素且单通道 ≤2），
   超出即判失败——更新基线的流程见 [该目录的 README](.github/screenshot-baseline/README.md)

产物在 Actions 的 **Artifacts → livehub-debug-apk** 下载，截图在 **ui-screenshots**。
发布 workflow 在构建前复跑同样的源码门禁、`lintDebug` 与 JVM 测试；仪器测试和截图门禁由
`ci.yml` 负责，因此正式版本应从 Android CI 已通过的提交打标签。

### 发布正式版（Release）

推一个 `vMAJOR.MINOR.PATCH` 标签即可发布，版本号不需要手工改：

```bash
git tag -a v0.9.1 -m "LiveHub 0.9.1"
git push origin v0.9.1
```

`.github/workflows/release.yml` 会从标签推导 `versionName`（`v0.9.1` → `0.9.1`）与
`versionCode`（`MAJOR*10000 + MINOR*100 + PATCH`），构建签名 APK 并附到 GitHub Release。
标签格式不合法时任务会直接失败，而不是产出一个版本号错误的包。

**签名密钥**保存在仓库的 Actions secrets 中（`RELEASE_KEYSTORE_BASE64`、
`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）。Android 要求
覆盖安装的包签名一致，所以**这把密钥不能换**：换了就必须先卸载再装，用户数据随之丢失。
`versionCode` 必须单调递增，否则新包会被当作降级包拒绝安装——上面那套推导保证它不会
倒退。

发布步骤会用 `apksigner` 打印证书，并在 release 包被 debug 密钥签名时让任务失败。

> 本次会话之前的 `v0.1.0`–`v0.8.0` 是没有密钥时构建的 **debug** 包
> （`applicationId` 带 `.debug` 后缀、`versionCode` 恒为 1），与正式包包名不同，
> 因此可以并存，互不干扰升级链。

### 本地构建（可选）

`app/build.gradle.kts` 在仓库根目录存在 `keystore.properties` 时启用 release 签名；
没有时 release 变体**回落到 debug 密钥**——这不是为了发布，而是为了让被 R8 混淆过的包
仍然装得上，好让 CI 能在真机/模拟器上启动它（当年一个只有 R8 才触发的启动崩溃正是这样
漏出去的：所有自动检查跑的都是未混淆的 debug 包）。

发布 workflow 在没有签名 secrets 时**不走这条路**，而是直接构建 `assembleDebug`
（`applicationId` 带 `.debug` 后缀、包名独立），因此与正式版的升级链互不干扰。

```properties
storeFile=../livehub-release.jks
storePassword=******
keyAlias=livehub
keyPassword=******
```

---

## 已知限制

以下限制是**平台侧**的，不是实现缺陷。每一条都在代码注释中标注了原因，并且都做了
降级处理，不会让界面卡住或崩溃。

### 抖音：分区靠签名，推荐流只有一页

- 分区列表 `webcast/web/partition/detail/room/v2/` **需要 `a_bogus` 签名**：不带签名时
  `/room/` 直接返回 **HTTP 444**，`/room/v2/` 更隐蔽——HTTP 200 加一个**零长度 body**，
  看起来就像"这个分区没有房间"。带有效签名时返回 `status_code = 0` 和按分区过滤的真实
  房间（实测每个分区 15 个）。
- 分区表本身没有接口可取：`partition` 参数只**过滤**房间，不会枚举分区，所以 9 组 /
  306 个分区的目录随 APK 打包在 `assets/categories/douyin_categories.json` 里
  （与参考项目 `dtv_mobile` 的同名资源逐字节相同）。
- 仍在服务的 `webcast/feed` **忽略** `partition`、`partition_type`、`tag_id` 参数，
  `count` 被服务端截断为 **6 条**、`offset` 也被忽略。它是签名被拒时的降级路径：
  此时列表会显示推荐流而不是所选分区，属于真实降级而非正常路径。
- 搜索按**房间号**（webRid）走 `room/web/enter`，与参考项目
  `AndroidDtvRepository.searchAnchors` 的抖音分支一致（那里也是
  `fetchRoomEnter(trimmed)` → 一张卡，`roomId` 就是用户输入的那串数字）。按昵称/标题的
  关键词搜索走不通：真实存在的 `/aweme/v1/web/live/search/` 对匿名请求回
  `status_code = 2483`「请先登录，再继续搜索吧」，本应用没有抖音账号。
  早先版本调用的是 `webcast/search/partition/room/`——**这个路径在三个域名上都是 404**，
  也是搜索页曾经直接打印出 `HTTP 404 for <url>` 的原因（第四十一轮修）。

「已经到底了」的提示仍然保留：feed 只有一页，分区页在没有 `has_more` 时才判到底。

### 斗鱼：三级分类与翻页均已接入

早期版本把斗鱼的列表改成抓取 `www.douyu.com/directory/game/<slug>` 的 HTML，并据此
记下"只有一页、且没有三级分类"。这两条结论都是错的，原因只是 `mixListV1` 被用错了
分区 id（`2_86` 而不是 `2_1`）：

- `gapi/rkc/directory/mixListV1/2_<cate2Id>/<page>` 正常翻页，第 1、2、3 页的房间 id
  零重叠；`limit` 生效，返回条数不足即表示该分区到底。
- 三级分类来自 `capi/v1/getThreeCate?tag_id=<cate2Id>`，房间走
  `mixListV1/3_<cate3Id>/<page>`。
- **首页的「全部直播」走 `mixListV1/0_0/<page>`**，也就是 `www.douyu.com/directory/all`
  自己调的那一路，翻页行为与普通分区一致（实测 1/2/3 页零重叠、第 50 页仍有 40 条、
  第 200 页才空）。它**不是完整枚举**：跨 190 页抽样，`语音直播` 与 `赛车竞技` 两个大区
  一次都没出现，所以叫「全部直播」而不是「全部」。

`DouyuMixListFixtureTest` 用真实抓包固化了前两条路径，字段改名会在这里失败；
`DouyuAllFeedTest` 钉住 `0_0` 这一段（`2_all` 会回空列表而不是报错，所以只能靠 URL 断言）。

### 虎牙：分类靠打包表，「全部直播」是全站唯一完整的聚合流

`getLiveList?iGid=0` 就是 `huya.com/l`（「全部直播」）的接口：120 条/页、`iTotalPage=73`，
第 73 页仍有约 90 条、第 74 页为空。四个平台里只有它是真正的全站列表。

它同时暴露了 `hasMorePages` 的一个错误前提：该接口报 `iTotal: 0` 而 `iTotalPage: 73`，
旧规则要求 `iTotal > 0` 才肯相信页数，于是这个列表只出 120 条就"到底"。
现在只看 `iTotalPage`，`HuyaPaginationTest` 与 `HuyaAllFeedTest` 各钉一条。

### 哔哩哔哩：热门页只有一页，搜索的房间在另一个结果桶里

- **热门页没有第二页。** `index/getList` 无视 `page` 与 `page_size`：`page_size=5`、
  `=20`、`=200` 三个取值都返回同样的 11 个模块共 **110** 个房间，第 2 页返回的 110 个里
  有 **97** 个与第 1 页重复（第 5 页同样）。因此热门分区按"单页"处理，翻页按钮不再出现；
  旧实现按房间数判"还有下一页"，结果是网格无限追加自己的副本。
- **「热门」就是首页默认选中的那个入口。** 它在 `index/getList` 上的实现和测试早就在，
  但 `0:0` 不在打包的 456 个分区里，UI 永远产生不出这个 id，只有测试在调用它。现在分类行
  首位放的是 `Category.aggregate(platform, "热门")`，`BilibiliArea.decode` 本来就把
  "没有冒号的 id"兜底成 HOT，所以 `rooms` 不需要特殊分支。B 站没有跨大区的"全部"
  （`second/getList` 带 `parent_area_id=0` 回 `code = -400`），所以这个入口叫「热门」。
- **分区列表的页大小由服务端决定，且不固定。** 实测 `1:145` 每页 20 条、`2:249` 27 条、
  `2:86` 40 条；安静分区会给**1 条**房间并同时给出 `has_more = 1`（`2:1048`、`2:1096`），
  `2:575` 是 3 条。所以"这页满了没有"不能当成"还有没有下一页"，只能读 `data.has_more`。
- **搜索的直播间在 `result.live_room`，不在 `result.live_user`。** 参考项目
  `dtv_mobile` 只读 `live_user`，但抓包显示那个桶**每页固定 6 条且与页码无关**
  （第 1、2 页是同样 6 个 id），还没有 `title` 和 `online`，多数根本没开播。`live_room`
  每页 40 条，字段齐全。这里**有意偏离参考项目**，依据是抓到的响应而不是参考实现。
- **房间详情必须走 `getH5InfoByRoom`。** `room/v1/Room/get_info` 已经不带 `uname`、
  `anchor_info`、`watched_show`（仍带 `title`/`live_status`/`online`/`user_cover`），
  照它渲染会让播放页的主播名与头像为空、观众数恒为 0。关注列表的轮询仍用
  `Room/get_info`（便宜，参考项目也只在那里用它）。

上述四条都由 `BilibiliPaginationTest` 与 `BilibiliRoomDetailTest` 用真实抓包固定下来。

### 其他

- 虎牙播放地址会被强制降级为 `http://`，因为其 CDN 主机名中的下划线会让 Android
  的 TLS SNI 校验失败。因此 manifest 中允许明文流量。
- 局域网同步要求两台设备处于同一网段，且路由器未开启 AP 隔离。
- 抖音与斗鱼的接口变更频繁，失效时适配器会返回可读错误而不是崩溃。哔哩哔哩的接口
  同样会悄悄改字段（`Room/get_info` 就是丢了字段而没改版本号），所以它的房间详情
  由一个带抓包 fixture 的测试守着。
