# Legado Reader 开发计划

> 基线版本：`1.5.1` → 目标版本：`1.6.0`
> 创建日期：2026-09-21
> 状态：P0 ~ P4 代码完成，P5 构建与打包已通过；实机与实测项见第 10 节
> 前置决策：已确认（见第 1 节）

---

## 1. 决策记录（Decision Log）

| 编号 | 决策 | 理由 | 影响范围 |
|---|---|---|---|
| D-01 | 保持「多窗口共享同一本书」 | 保留插件现有卖点 | 共享阅读位置，但分页结果必须按窗口独立 |
| D-02 | 分页改为真实排版分页 | 现有按字符数分页（`font.getSize() * 2`）在换行、中英混排、不同窗口宽度下均不正确 | 分页引擎重写，`PaginationManager` 降为 Project 级 |
| D-03 | `/cover`、`/image` 按二进制下载 | 接口返回图片字节流 | 新增图片缓存服务（内存 + 磁盘） |
| D-04 | 依赖策略：不引入第三方库，Hutool 升级到 `5.8.36` | 减少依赖维护成本与冲突风险 | 仅升级 Hutool 小版本 |
| D-05 | 在线搜书使用 **JDK 21 内置 `java.net.http.WebSocket`** | 已实测 Hutool 5.8.11 与 5.8.36 **均无 WebSocket 客户端**，无法用 Hutool 实现；JDK 内置不增加依赖 | 新增 WS 客户端封装 |
| D-06 | 多窗口显示问题按根因逐项修复 | 见第 3 节根因分析 | P0 阶段全部任务 |
| D-07 | 接口兼容性采用「能力探测 + UI 优雅降级」 | 手机版 / 服务器版、不同端口与鉴权配置差异大，api.md 描述的是理想接口 | 新增 `ApiCapabilityService` |
| D-08 | 地址统一规范化：去除尾部 `/`、未写协议时按 `http://` 处理、失败后回退 `https://` | 插件默认地址 `127.0.0.1:1122` **无协议前缀**，而用户自建环境可能填带协议的完整地址；两种写法当前拼接行为不一致 | 新增 `AddressNormalizer`；**不改动默认地址值** |
| D-09 | 不跳过 TLS 证书校验 | 用户可能自建 HTTPS 服务，若使用自签名证书，跳过校验会引入中间人攻击风险（OWASP A02 / A07）；此决策与任何具体地址无关 | 证书不受信时给出明确提示与 truststore 配置指引，不提供「信任所有证书」开关 |

**关键约束**：D-01 与 D-02 存在天然冲突——页码依赖窗口宽度，无法跨窗口共享。因此拆分为：

- **共享**：当前书籍、章节索引、**章节内字符偏移 `caretOffset`**
- **私有**：分页结果、当前页码

---

## 2. 事实核查结论

| 核查项 | 方法 | 结论 |
|---|---|---|
| Hutool 5.8.11 是否含 WebSocket | 解压 `hutool-all-5.8.11.jar` 检索 `websocket` 包 | **无**，仅有 `cn.hutool.socket` 的 NIO / AIO 裸 Socket |
| Hutool 最新稳定版 | Maven Central `latestVersion` | **5.8.36**（2025-02-18）；6.x 仍为里程碑版，不采用 |
| Hutool 5.8.36 是否含 WebSocket | 下载 jar 实测检索 | **无** |
| Hutool 是否可下载二进制 | API 文档 | 可，`HttpUtil.downloadBytes()` |
| `R` 错误信息是否被使用 | 阅读 `api/dto/R.java` 与 `api/ApiUtil.java` | **未使用**，`isSuccess` / `errorMsg` 被丢弃，导致 UI 只能显示笼统错误 |
| 当前使用的 API 数量 | 阅读 `api/AddressEnum.java` | 4 个（书架、章节、正文、进度），api.md 中另有 9 类未使用 |
| 插件默认地址 | 阅读 `panel/AddressBarPanel.java` | `127.0.0.1:1122`，**无协议前缀**，保持不变 |

### 2.1 联调验证环境（用户提供的测试地址，**仅用于验证，不作为默认值、不写入代码**）

探测时间：2026-09-21，探测方式：TCP / TLS 握手 + `curl` 请求。

| 探测项 | 结果 |
|---|---|
| 地址 | `www.zruiry.cn:7501` |
| 实际协议 | **HTTP**（TLS 握手被服务端拒绝，非 HTTPS） |
| `/getBookshelf` | 返回 `HTTP 200`，响应体为 JSON，结构符合 `R<List<BookDTO>>` |
| `Content-Type` | 服务端统一返回 `text/html; charset=UTF-8`（含 JSON 接口），**不影响 Hutool 解析**（仅读 body） |
| 字段差异（实测新发现） | 响应含 `chapterInVolumeIndex`、`durVolumeIndex`，**当前 `BookDTO` 未声明**；需确认是否影响 `/saveBook` 请求体（见 T-05） |

> 命名约定：文档中一律称「联调验证环境」或「测试环境」，避免与产品默认地址混淆。

---

## 3. 目标架构

### 3.1 服务分层

```mermaid
graph TB
    subgraph APP["Application 级 · 多窗口共享"]
        A1["ReadingSessionManager<br/>book / chapters / chapterIndex / caretOffset"]
        A2["ReadingSessionStateMachine<br/>防重复加载"]
        A3["PluginSettingsStorage<br/>AddressHistoryStorage"]
        A4["ChapterCacheService（新）<br/>章节内容 LRU + 预加载"]
        A5["ImageCacheService（新）<br/>封面 / 插图 内存 + 磁盘"]
        A6["ApiCapabilityService（新）<br/>能力探测"]
    end
    subgraph PRJ["Project 级 · 每窗口独立"]
        P1["ReaderPanelService（新）<br/>持有 MainReaderPanel"]
        P2["PaginationManager<br/>由 Application 降级为 Project"]
        P3["TextLayoutEngine（新）<br/>纯函数 · 可单测"]
    end
    A1 -->|"内容 + caretOffset"| P2
    A4 --> P2
    P2 --> P3
    A5 --> P1
    A6 --> P1
```

### 3.2 多窗口事件流

```mermaid
sequenceDiagram
    participant W1 as 窗口 A（分页器 A）
    participant SM as ReadingSessionManager<br/>（共享）
    participant BUS as ReaderEventListener
    participant W2 as 窗口 B（分页器 B）

    W1->>SM: 翻页 / 换章 → 写入 chapterIndex + caretOffset
    SM->>BUS: 发布 ReadingEvent(含 project 归属)
    BUS->>W1: 窗口 A 自身事件 → 用分页器 A 重排
    BUS->>W2: 其他窗口事件 → 用分页器 B 按自身宽度重排
    Note over W2: 按 caretOffset 定位，不跳字
```

**归属过滤规则**：`PaginationEvent` 携带来源 Project，窗口只更新自己的光标；`ReadingEvent` 全窗口响应（因内容共享），但各窗口按自身宽度重排。

### 3.3 新增 / 变更类清单

| 类型 | 类 | 说明 | 状态 |
|---|---|---|---|
| 新增 | `service/ReaderPanelService` | Project 级，持有面板，替代 `MainReaderPanel.getInstance()` | ✅ 已落地（P0-01） |
| 新增 | `service/TextLayoutEngine` | 静态纯函数，输入文本 + 字体 + 宽高 → 页区间 | ✅ 已落地（P2-01/02，含单测） |
| 新增 | `service/ChapterCacheService` | Application 级，章节内容 LRU | ✅ 已落地（P3-06） |
| 新增 | `service/ImageCacheService` | Application 级，图片内存 + 磁盘缓存 | ✅ 已落地（P3-04/05） |
| 新增 | `service/ApiCapabilityService` | Application 级，能力降级与缓存 | ✅ 已落地（P5-03） |
| 新增 | `api/ApiException` | 携带 HTTP 状态码 + 服务端 `errorMsg` | ✅ 已落地（P1-02） |
| 新增 | `api/HttpClientFactory` | 统一超时、自定义参数注入、异常包装、TLS 异常分类 | ✅ 已落地（P1-03/08） |
| 新增 | `api/AddressNormalizer` | 地址规范化：补协议、去尾部 `/`、协议回退 | ✅ 已落地（P1-07，含单测） |
| 新增 | `api/ws/SearchBookWebSocketClient` | JDK WebSocket 封装（HTTPS 环境下使用 WSS） | ✅ 已落地（P4-01） |
| 变更 | `PaginationManager` | `@Service` → `@Service(Service.Level.PROJECT)` | ✅ 已落地（P2-04） |
| 变更 | `IPaginationManager` | `paginate(content, pageSize)` → `paginate(content, context)` | ✅ 已落地（P2-03） |
| 变更 | `Command` | 新增 `@Nullable Project project` 字段与工厂重载 | ✅ 已落地（P0-07） |
| 变更 | `ReadingEvent` / `PaginationEvent` | 新增 `project` 归属字段 | ✅ 已落地（P0-07/08） |
| 变更 | `UIEventSubscriber` | 实现 `Disposable`，持有 `MessageBusConnection` | ✅ 已落地（P0-03） |
| 变更 | `ReadingSession` / `ReadingSessionManager` | 新增 `caretOffset` | ✅ 已落地（P2-07） |

---

## 4. 阶段计划

### P0 · 地基：多窗口显示修复 + 事件生命周期（阻塞性）

> P0 未完成前不启动 P2/P3，否则新 UI 会放大现有显示缺陷。

| ID | 任务 | 涉及文件 | 验收标准 | 状态 |
|---|---|---|---|---|
| P0-01 | 面板去全局单例：`createToolWindowContent` 每次新建面板；新增 Project 级 `ReaderPanelService` 承载面板与事件处理器 | `presentation/toolwindow/MainReaderPanelFactory.java`、`MainReaderPanel.java` | 打开 2 个 project，日志输出 `panel@hash project=name` 各不同；第二个窗口创建后，第一个窗口 `rootPanel.getParent()` 仍指向自身 Content | ✅ 代码完成 |
| P0-02 | Action 改用 `e.getProject()` 定位面板；取不到时不报错，退化为纯命令分发 | `action/BackBookshelfAction.java` | 在任一无 ToolWindow 的窗口触发「返回书架」，无异常，仅事件生效 | ✅ 代码完成 |
| P0-03 | `UIEventSubscriber` 实现 `Disposable`，持有 `MessageBusConnection` 并在 dispose 时释放；面板注册到 `toolWindow.disposable` | `presentation/common/UIEventSubscriber.java`、`MainReaderPanelFactory.java` | 反复开关 ToolWindow 20 次，订阅者计数不增长（日志打点）；关闭 project 后对其操作不产生任何 UI 回调 | ✅ 代码完成 |
| P0-04 | 移除静态 UI 模型：`BOOK_SHELF_TABLE_MODEL`、`ADDRESS_HISTORY_MODEL` 改实例字段；`bookshelf` map 与表格同生命周期 | `panel/BookshelfPanel.java`、`panel/AddressBarPanel.java` | A 窗口刷新书架不影响 B 窗口表格；A 窗口切地址不影响 B 窗口输入框；B 窗口点书可正常进入 | ✅ 代码完成 |
| P0-05 | 行内绘制缓存按 project 隔离并校验 `isDisposed()`；若条件允许直接去掉时间窗缓存 | `presentation/editorline/ReaderEditorLinePainter.java` | 2 个窗口各开编辑器，行内内容只出现在光标所在窗口的当前行 | ✅ 代码完成 |
| P0-06 | 初始化改 Application 级（`AppLifecycleListener`，若平台 API 不适用则改用 application 级 `StartupActivity`），解除对首个 project 生命周期的依赖 | `command/CommandHandlerInitializer.java`、`META-INF/plugin.xml` | 关闭首个 project 后新开 project，行内阅读仍可用；`/gradlew runIde` 启动日志可见处理器注册完成 | ✅ 代码完成 |
| P0-07 | `Command` 增加 `project` 字段与重载工厂；翻页类 Handler 从 `command.project()` 取分页器 | `command/Command.java`、`command/handler/*PageHandler.java`、4 个 `action/*PageAction.java`、`panel/BookshelfPanel.java` | 窗口 A 翻页，窗口 B 页码不变；编译无告警 | ✅ 代码完成 |
| P0-08 | `PaginationEvent` 增加 `project` 归属；窗口只响应自身分页事件 | `event/PaginationEvent.java`、`presentation/toolwindow/handler/MainPanelEventHandler.java` | A 窗口翻页，B 窗口正文光标不跳动 | ✅ 代码完成 |

**P0 整体验收**：双窗口并行操作 10 分钟，无空白面板、无错位、无幽灵更新；关闭任一窗口后另一窗口功能完整。

#### P0-01 ~ P0-05 实施记录（2026-09-21）

所有条目 `./gradlew compileJava` 通过，新增/修改文件无 Lint 报错。

| ID | 实施说明 | 与计划的偏差 |
|---|---|---|
| P0-01 | 新增 `service/ReaderPanelService`（`@Service(Service.Level.PROJECT)`），暴露 `getPanel()` / `getOrCreatePanel()`；`MainReaderPanel` 删除 `static INSTANCE`，构造函数接收 `Project` 并打点 `创建阅读面板: panel@{hash} project={name}` | 面板创建时机是 ToolWindow 首开，而 V2 计划描述「每次新建」；`getOrCreatePanel()` 对同一 project 幂等复用自身面板，避免重复 open ToolWindow 时丢状态 |
| P0-02 | `BackBookshelfAction` 先无条件 `dispatchAsync(BACK_TO_BOOKSHELF)`，再按 `e.getProject()` 取面板刷新书架 | 补了两处既有缺口：卡片切回书架改由 `SESSION_ENDED` 事件驱动（不再 Action 内直调 `showBookshelfPanel()`）；点「返回书架」现在会真正结束会话（原实现不清会话） |
| P0-03 | `UIEventSubscriber implements Disposable`，持有 `MessageBusConnection`，`dispose()` 断开并置 `disposed`；`onEvent` 与 EDT 回调两处拦截已释放订阅者；日志带存活订阅数 | ① 注册到 `Content#setDisposer` 而非 `toolWindow.disposable`，语义等价且随内容移除即释放；② 平台 242 的 `Disposable` 无 `isDisposed()`（首轮编译失败确认），故释放状态自维护；③ `ReaderPanelService.getPanel()` 发现面板已释放即清引用，供 ToolWindow 重开时重建 |
| P0-04 | `BOOK_SHELF_TABLE_MODEL` → `bookShelfTableModel`，`ADDRESS_HISTORY_MODEL` → `addressHistoryModel`，均改为实例字段 | 无；`bookshelf` map 本就是实例字段，静态模型移除后即与表格同生命周期。已全量复查 `presentation/` 下 `static` 成员，其余均为不可变常量或纯函数 |
| P0-05 | 直接删除时间窗缓存（`cachedEditor` / `lastEditorCheckTime` / `EDITOR_CACHE_DURATION_MS` / `getCachedEditor()`），改为每次按入参 `project` 现取编辑器，并校验 `project` / `editor` 存活 | 走「直接去掉缓存」分支：该 painter 为 Application 级单实例，单字段缓存必然被多窗口共用，是「行内内容显示在错误窗口」的根因；缓存移除后按 project 隔离自动成立，无需再为缓存对象加 `isDisposed()` 校验 |

> **待验证**：上表 5 项均只完成代码改造与编译验证。各条「验收标准」描述的双窗口运行时行为（日志比对、`getParent()` 归属、开关 20 次订阅计数、窗口互不干扰、行内内容归属）**均未实机验证**，需 `./gradlew runIde` 双开 project 后逐项确认。

---

### P1 · API 层重构 + 依赖升级

| ID | 任务 | 涉及文件 | 验收标准 |
|---|---|---|---|
| P1-01 | Hutool `5.8.11` → `5.8.36`，回归验证 `JSONUtil.toBean(..., true)` 宽容模式与 `createPost().form()` 行为 | `gradle/libs.versions.toml` | `/gradlew build` 通过；书架加载、进度保存功能正常 |
| P1-02 | 新增 `ApiException`，`ApiUtil` 统一校验 `R.isSuccess` / `errorMsg`，失败带上下文抛出 | `api/ApiUtil.java`、`api/dto/R.java`、`api/ApiException.java` | 断开 Web 服务时错误文案含具体原因，非笼统提示 |
| P1-03 | 新增 `HttpClientFactory`：连接 3s / 读取 10s 超时、统一注入自定义参数、统一异常包装 | `api/HttpClientFactory.java` | 请求不设超时导致的卡死场景消失（模拟不可达地址验证） |
| P1-04 | 统一异步执行器：`CompletableFuture.runAsync()`（公共 ForkJoinPool）改用 `AppExecutorUtil.getAppExecutorService()` | `api/ApiUtil.java`、`command/handler/*.java`、`panel/AddressBarPanel.java` | 多窗口并发加载不互相阻塞；线程名出现在 IDE 线程转储中 |
| P1-05 | `AddressEnum` 补齐 api.md 中的端点（封面、图片、搜书、书架写操作、书源、替换规则） | `api/AddressEnum.java` | 枚举与实际调用一一对应，无硬编码 URL 残留 |
| P1-06 | UI 错误卡接入具体错误 + 重试按钮；`HyperlinkLabel` 直达 Settings / Keymap | `panel/BookshelfPanel.java`、`panel/TextBodyPanel.java` | 错误场景点击重试可恢复；链接可正确打开设置页 |
| P1-07 | 新增 `AddressNormalizer`：去尾部 `/`、未写协议按 `http://` 处理、连接失败且无协议时回退 `https://` | `api/AddressNormalizer.java`（新）、`api/ApiUtil.java`、`panel/AddressBarPanel.java` | 同一主机的 `host:port`、`http://host:port`、`http://host:port/` 三种写法均可正常请求；**默认地址值保持不变** |
| P1-08 | TLS 证书处理：捕获 `SSLHandshakeException` / `CertificateException`，提示「服务器证书不受信任」并给出 truststore 导入指引；**不提供跳过校验选项** | `api/HttpClientFactory.java`、`panel/BookshelfPanel.java` | 自签名证书场景给出可操作提示，无静默失败、无信任所有证书的代码路径 |

---

### P2 · 真实排版分页

| ID | 任务 | 涉及文件 | 验收标准 |
|---|---|---|---|
| P2-01 | 新增 `TextLayoutEngine` 纯函数：输入 `text + Font + maxWidth + maxHeight + lineHeight` → `List<PageRange>` | `service/TextLayoutEngine.java`（新） | 单测覆盖：中英混排、含 emoji、超长无空格串、空内容、单字符宽窗口 |
| P2-02 | 算法实现：按 `\n` 分段 → `FontMetrics.stringWidth` 折行（二分测宽）→ 断点优先空白/标点 → **禁止拆分 Unicode 代理对** → 累计行高封页 | 同上 | emoji 不被截断；页边界不出现半个字符 |
| P2-03 | `IPaginationManager.paginate(content, context)`；`PageData` 补 `startOffset` / `endOffset` | `service/IPaginationManager.java`、`PaginationManager.java` | 编译通过，调用点全部迁移 |
| P2-04 | `PaginationManager` 降为 `@Service(Service.Level.PROJECT)`，`getInstance(project)` | `service/PaginationManager.java` 及 6 处调用点 | 双窗口分页互不覆盖 |
| P2-05 | `TextBodyPanel` 上报可视宽高；`EditorLineReaderService` 改用编辑器宽度与编辑器字体分页 | `panel/TextBodyPanel.java`、`presentation/editorline/EditorLineReaderService.java` | 窗口拖宽后每页字数增多，内容不丢字 |
| P2-06 | 新增 `PaginationCoordinator`：监听 resize / 字体变更 → 重排 → 按重排前 `startOffset` 定位 | `service/PaginationCoordinator.java`（新）、`MainPanelEventHandler.java` | resize 前后当前阅读位置字符一致，不跳字 |
| P2-07 | 共享位置同步：`ReadingSession` 增 `caretOffset`；`MainPanelEventHandler` 光标逻辑改为基于 offset（替换「标题长度 + startPos」字符数拼接） | `model/ReadingSession.java`、`manager/ReadingSessionManager.java`、`MainPanelEventHandler.java` | 窗口 A 换章后窗口 B 定位到同一字符位置（页码可能不同） |

**P2 整体验收**：同章节在两个不同宽度窗口，页码不同但 `startOffset` 一致；拖拽 resize 不跳字；含 emoji 章节无乱码。

---

### P3 · 界面增强

| ID | 任务 | 要点 | 验收标准 |
|---|---|---|---|
| P3-01 | 目录面板 | `OnePixelSplitter` + `JBList`；当前章高亮、已读标记、`isVip` / `isPay` 角标；搜索过滤（300ms 防抖）；双击跳转 | 双击章节正确跳转；搜索 300ms 内不重复请求 |
| P3-02 | 注册 `JUMP_TO_CHAPTER` 处理器 | 现有 `JumpToChapterPayload` 已定义但未注册 | 目录跳转全链路可用 |
| P3-03 | 书架卡片视图 | 自定义 `ListCellRenderer`：封面 + 书名/作者双行 + 进度条 +「有新章」角标；可与表格视图切换 | 两种视图切换不丢失选中状态 |
| P3-04 | 封面加载 | `/cover` + `HttpUtil.downloadBytes()` → `ImageCacheService` → 后台下载 / EDT 更新 / 占位图 | 冷启动书架 20 本书不卡 EDT |
| P3-05 | 正文插图 | 解析图片标记 → `/image?url=&path=&width=` → 插入 `StyledDocument`；失败降级占位符 | 含图章节正常渲染，无图时不报错 |
| P3-06 | 章节缓存与预加载 | `ChapterCacheService` LRU（默认 20 章）+ 预取下一章 | 断网可读已缓存章节并提示 |
| P3-07 | 排版细化 | 段间距、首行缩进、对齐方式、背景色、隐藏章节标题开关 | 设置项即时生效并持久化 |
| P3-08 | 状态栏组件 | `StatusBarWidgetFactory`：`书名 · 第 x/y 章 · 第 a/b 页`，点击展开目录 | 行内模式用户无需打开 ToolWindow |
| P3-09 | 加载态与错误卡 | `JBLoadingPanel` 骨架屏替代 `setText("加载中...")`；错误分类图标 + 重试 | 切章无闪白 |
| P3-10 | 视觉统一 | 原生 `new JButton("刷新")` → `ActionToolbar` / `ActionButton`；图标按 `expui/light|dark` 组织；地址栏 `JBUI` 弹性布局 | 明暗主题下颜色与图标正确 |
| P3-11 | 设置页分组 | 阅读 / 外观 / 书源与规则 / 网络 / 高级；「恢复默认」、快捷键入口、预览实时联动 | 已有设置项全部迁移且持久化不变 |
| P3-12 | 快捷键 | `↑/↓` 选书、`Enter` 进入、`Esc` 返回、`PageUp/PageDown` 翻页、`Ctrl+Shift+P` 目录 | Keymap 中可见且可自定义 |

---

### P4 · 功能扩展

| ID | 任务 | 依赖 | 验收标准 |
|---|---|---|---|
| P4-01 | 在线搜书 | JDK WebSocket → `/searchBook`；结果列表（书名/作者/书源/最新章节）→ `/saveBook` 加入书架 → 试读 | 实测环境下可搜到书籍并成功加入 |
| P4-02 | 替换规则 | `/getReplaceRules` 本地净化管线；设置页开关 + `/testReplaceRule` 前后对照 | 规则生效后正文净化符合预期，预览与结果一致 |
| P4-03 | 书源管理 | `/getBookSources`、`/saveBookSources`、`/deleteBookSources` | 导入导出成功，删除后 APP 端同步生效 |
| P4-04 | 书架写操作 | `/saveBook`（加入/更新目录）、`/deleteBook`（右键移除，需二次确认） | 操作后 APP 端书架一致 |
| P4-05 | 阅读统计 | 本地记录进出章节时间 → 今日 / 本周 / 累计 | 数据持久化，重启不丢 |
| P4-06 | 书签与笔记 | `bookUrl + chapterIndex + offset` 本地存储；选中文本右键加笔记 | 跳转书签定位准确 |

**本版不实现**：RSS 订阅源阅读（api.md 未提供正文获取接口）、书源调试 WS（插件内价值低）、`SearchEverywhere` 集成。

---

### P5 · 兼容性验证与发布

| ID | 任务 | 验收标准 | 状态 |
|---|---|---|---|
| P5-01 | 手机 APP 版（`io.legado.app.release`）与服务器版分别跑全接口矩阵 | 输出差异清单并据此调整降级策略 | ⬜ 需真实设备（仅有服务器版部署） |
| P5-02 | 跨版本矩阵：≥2 个 legado 版本 × 2 种部署 | 无异常崩溃 | ⬜ 需真实设备 |
| P5-03 | 能力探测驱动的降级验证 | 逐项模拟不可用，UI 正确隐藏入口且不报错 | ⚠️ 降级机制已实现（`ApiCapabilityService` + 单测），逐项模拟待实机 |
| P5-04 | `pluginVerification` 跑推荐 IDE 版本；`koverReport` | 通过，覆盖率不低于现状 | ✅ 已通过（2024.2.6 / 2024.3.7 / 2025.1.7 / 2025.2.6） |
| P5-05 | CHANGELOG 补齐，版本 `1.5.1` → `1.6.0` | 变更条目与实际提交一致 | ✅ 已完成 |

---

## 5. 接口兼容性策略

**问题**：api.md 描述的是理想接口，实际部署差异显著——手机版 / 服务器版、Web 服务是否开启、端口（文档示例 1234，插件默认 1122）、WS 端口（文档 1235）、token 参数名与格式、`/cover` 可用性、RSS 正文接口文档缺失。

**方案：能力探测 + 优雅降级**，探测结果缓存到 `PluginSettingsStorage`，地址变更时重探。

| 探测项 | 方式 | 不可用时 |
|---|---|---|
| 连通性 + 鉴权 | `/getBookshelf` 校验 `isSuccess` | 显示具体错误 + 重试按钮 |
| WS 端口 | 探测 `web端口 + 1` 与固定 `1235`，取首个可达者 | 隐藏「在线搜书」入口 |
| 封面 | `/cover?path=` 抽样 | 书架退化为纯文字列表 |
| 插图 | `/image` 抽样 | 正文图片降级为占位符 |
| 写操作 | `/saveBook`、`/deleteBook` 试探 | 隐藏「加入书架 / 移除」入口 |
| 替换规则 | `/getReplaceRules` | 隐藏规则页签 |
| 协议回退 | 无协议地址先按 `http://`，失败后重试 `https://` | 提示协议不匹配，引导用户补全地址 |
| TLS 证书 | 请求时捕获握手异常 | 提示证书不受信任 + truststore 导入指引，**不跳过校验** |

**验证环境**：联调测试地址（见 2.1 节），用于验证远端真实数据场景；该地址仅作验证用途，不写入代码、不作为默认值。
**对照组**：`127.0.0.1:1122` 本地实例，用于区分「插件缺陷」与「远端环境 / 网络问题」。

---

## 6. 待实测清单（阻塞项，不实测不下结论）

| 编号 | 待测内容 | 阻塞的任务 | 实测结论（2026-09-21，联调环境） |
|---|---|---|---|
| T-01 | WS 地址推导规则：`web端口 + 1`（文档 1234 → 1235），还是其他规律？服务器版与手机版是否不同？ | P4-01 | ✅ **web 端口 + 1**。服务端 `WebService.upWebServer()` 为 `HttpServer(port)` + `WebSocketServer(port + 1)`；实测 HTTP 7501 / WS 7502，`7502/searchBook` 返回 `101 Switching Protocols`。候选顺序已改为「端口 + 1 → 配置地址 → 1235」 |
| T-02 | WS 鉴权：`accessToken` 等自定义参数在握手阶段如何传递（Header / Query / 首帧）？ | P4-01 | ✅ 自定义参数按 **Header** 传递即可通过（当前实现即 Header）。另需注意：服务端要求首帧为 JSON `{"key":"关键词"}`，非 JSON 会被判「数据必须为Json格式」并关闭 |
| T-03 | `/cover`、`/image` 响应体是纯图片字节还是 JSON 包裹 base64？`Content-Type`？ | P3-04、P3-05 | ✅ **纯图片字节**：`/cover` 返回 `image/png`，84×112，20864 字节，可直接 `ImageIO.read`。失败时例外——HTTP 200 + JSON `errorMsg`，已在 `HttpClientFactory.getBytes` 识别并抛异常 |
| T-04 | `/image` 的 `width` 参数是否触发服务端缩放（决定客户端是否需自行缩放） | P3-05 | ✅ **不缩放**：带 `width=400` 与不带返回同样 225×300，故客户端自行按上限 320px 等比缩放 |
| T-05 | `/saveBook`、`/deleteBook` 请求体字段与 `BookDTO` 是否完全对齐 | P4-04 | ✅ 对齐。`saveBook` 后 `/getChapterList` 触发 `refreshToc` 可正常建目录；`deleteBook` 按 `bookUrl` 主键删除（与 payload 其他字段无关） |
| T-06 | 手机版与服务器版接口支持度差异清单 | P5-01 | ⬜ 未验证（仅服务器版部署可用，无手机版对照环境） |
| T-07 | `/testReplaceRule` 请求体格式（`{rule, text}`）实测确认 | P4-02 | ✅ 字段名为 `rule` / `text`，但 **`rule` 必须是 ReplaceRule JSON（串或对象）**，只传 pattern 会被判「格式不对」。已改为传 `ReplaceRuleDTO` 序列化结果，正则与字面量规则均实测通过 |
| T-08 | 在联调验证环境实测 `/cover`、`/image`、`/getChapterList`、`/getBookContent`、`/saveBookProgress` 的实际响应 | P3-04、P3-05 | ✅ 全部可用：`/getChapterList` 返回数组（1390 章）、`/getBookContent` 返回纯文本（含内联 SVG 段评图标，已单独处理）、`/image` 取图需 **`url=书址 & path=图片地址`** |
| T-09 | HTTPS 自建环境的证书场景验证（联调环境为 HTTP，无法覆盖此项）：正规 CA 与自签名两种情况的提示与 truststore 指引 | P1-08 | ⬜ 未验证（联调环境为明文 HTTP；已知 `https` 打到只开 HTTP 的端口会被判为协议不匹配而非证书问题） |

### 6.1 本轮新增实测发现

| 项 | 发现 | 处理 |
|---|---|---|
| WS 消息分片 | 服务端 34 条结果被 JDK `WebSocket` 拆成 2034 次 `onText` 回调，未拼接则逐片解析全失败（表现为「能连上但搜不到书」） | 按 `last` 标志拼接后再解析（`SearchBookWebSocketClient`） |
| 搜书结果为累计快照 | 服务端每条消息都是完整列表而非增量，按增量累加会成倍重复（实测 11 本重复成 148 条） | 快照替换 + 按 `bookUrl` 去重 |
| 试读须先入库 | 服务端 `refreshToc` 要求书籍已在库，否则回「未在数据库找到对应书籍」 | 试读前 `saveBook`，返回书架时清理（`TrialReadService`） |
| 内联 SVG 装饰图标 | 部分书源把段评数量做成内联 SVG（单章 596 个、109KB），会被当作图片显示并参与分页 | `ImageMarkup.sanitizeForReading` 提取其文本，分页前清理（单章 109KB → 1.4KB，页码 46 → 2） |
| IDE 代理劫持 | IDE 自身 HTTP 代理会写入 JVM 全局代理，HTTP 与 WS 请求均被拦截（实测 407 / 空响应） | HTTP 与 WS 客户端均强制 `NO_PROXY` |

---

## 7. 验证方式

| 类型 | 手段 |
|---|---|
| 编译 | `./gradlew build`，新引入告警清零 |
| 单测 | `TextLayoutEngine`、`ApiUtil` 参数构造、`ChapterCacheService` LRU 淘汰 |
| 多窗口 | 双 project 并行操作；日志打点面板 hash、订阅者计数、事件归属 |
| 视觉 | `./gradlew runIde` 沙箱实机验证明暗主题 |
| 覆盖率 | `./gradlew koverReport` |
| 兼容性 | 真实设备 + 服务器版实测，产出差异清单 |

---

## 8. 风险与应对

| 风险 | 影响 | 应对 |
|---|---|---|
| Hutool 升级引入传递依赖变化 | 构建失败或行为差异 | `./gradlew dependencies` 前后对比；P1-01 单独提交便于回滚 |
| 真实排版分页性能（长章节） | 切章卡顿 | 二分测宽控制复杂度；分页在后台线程执行，完成后回 EDT 更新 |
| 分页改 Project 级遗漏调用点 | 编译错误或行为不一致 | 以编译器报错为驱动全量迁移，共 6 处已知调用点 |
| 共享位置与本地定位互相触发 | 事件风暴 / 抖动 | 写入前比较值是否变化；同步写入时不重复发布分页事件 |
| 图片缓存内存增长 | IDE 内存占用升高 | 内存 LRU 设字节上限，磁盘缓存带 TTL 与容量上限 |
| WS 兼容性未实测 | P4-01 可能不可交付 | T-01、T-02 前置实测，未通过则该功能下线并保留其余计划 |
| 环境差异（协议 / 端口 / 部署形态各异） | 证书校验、协议拼接、WS 端口推导均可能与文档示例不符 | 协议回退与证书提示由 P1-07、P1-08 兜底；HTTPS 场景由 T-09 专项验证 |
| 远端地址受网络与服务器可用性影响 | 开发期联调不稳定，难以判定是插件缺陷还是环境问题 | 以本地 `127.0.0.1:1122` 实例作对照组，两者对比定位 |
| 多窗口修复影响现有单窗口体验 | 回归 | 每个 P0 任务独立提交，逐项验收 |

---

## 9. 执行顺序与提交粒度

```
P0（地基，8 项，逐项独立提交）
  └─→ P1（API 层与依赖，含地址规范化与 TLS 处理）
        └─→ P2（真实排版分页）
              └─→ P3（界面增强，可与其他项并行拆分）
                    └─→ P4（功能扩展，依赖 T-01~T-09 实测结论）
                          └─→ P5（兼容性验证与发布）
```

- 每个任务单独提交，提交信息遵循仓库现有约定（`feat:` / `fix:` / `refactor:`）
- P0、P1 完成前不启动 P3 的视觉改造
- P4 任务按实测结论动态调整，未通过实测的条目移出本版范围

---

## 10. 实施记录（2026-09-21）

### 10.1 完成情况

| 阶段 | 状态 | 说明 |
|---|---|---|
| P0（8 项） | ✅ 代码完成 | P0-01~P0-05 沿用上一轮记录；P0-06 改为 `AppLifecycleListener`；P0-07/08 由 `Command.project` + `PaginationEvent.project` 支撑 |
| P1（8 项） | ✅ 代码完成 | Hutool 升至 5.8.36；新增 `ApiException` / `HttpClientFactory` / `AddressNormalizer`；异步任务统一走 `AppExecutorUtil` |
| P2（7 项） | ✅ 代码完成 | 新增 `TextLayoutEngine`（含单测）与 `PaginationCoordinator`；分页器降为 Project 级并按视图隔离 |
| P3（12 项） | ✅ 代码完成 | 目录 / 书签 / 卡片视图 / 封面 / 插图 / 加载骨架屏 / 设置页分组 / 快捷键 / 状态栏组件 |
| P4（6 项） | ⚠️ 代码完成，接口待实测 | 搜书、替换规则、书源管理、书架写操作、阅读统计、书签笔记均已实现；接口形态依赖 T-01~T-09 实测确认 |
| P5（5 项） | ⚠️ 部分完成 | P5-04 构建、单测、Kover、`verifyPlugin` 已执行；P5-01/02/03 的实机矩阵需真实设备 |

### 10.2 与计划的实现差异

| 项 | 差异与原因 |
|---|---|
| P0-06 | 平台不存在 `com.intellij.openapi.application.AppLifecycleListener`，且 `com.intellij.ide.AppLifecycleListener.appStarted()` 被标记为内部 API（`verifyPlugin` 可检出）。最终方案：`StartupActivity` 尽早触发一次 + `CommandBus.dispatch` 懒加载兜底，注册状态为 Application 级静态单例并用 `AtomicBoolean` 保证幂等，等效达成「不依赖首个 project 生命周期」 |
| P1-03 | Hutool 仅提供 `HttpRequest.setConnectionTimeout/setReadTimeout` 的请求级设置，无全局静态设置；已改为每个请求显式设置 3s / 10s |
| P2-04 | 除「按窗口隔离」外，同一窗口内 ToolWindow 与行内阅读的分页结果也需隔离（两者可视尺寸不同），故 `PaginationManager` 按 `Mode` 维护多份会话 |
| P2-07 | 「内容偏移 ↔ 文档位置」的换算集中在 `TextBodyPanel`，插入图片时按占位符数量补偿，避免各处重复拼接标题长度 |
| P3-05 | 图片按行内图标插入并占用 1 个字符位；加载失败保留占位字符，保证文档长度稳定、偏移换算不漂移 |
| P3-11 | `FileSaverDescriptor` 在 252 上已弃用，导出书源改为「选择目录 + 固定文件名」，规避弃用 API 且不牺牲可用性 |
| P4-01 | 搜书每次新建 WebSocket 连接、用完即关，避免 Application 级连接在多窗口间串扰 |
| P5-03 | 未主动探测写操作（会产生副作用），改为「调用失败且错误为接口不存在时」记录能力缺失并隐藏入口 |

### 10.3 未实机验证项（阻塞结论，不实测不下结论）

| 编号 | 待验证内容 | 本轮进展 |
|---|---|---|
| V-01 | 双窗口并行操作下的面板归属、订阅计数、页码互不覆盖（P0 整体验收） | ⬜ 仍需双开 project 实机确认 |
| V-02 | resize 与字体变更后的重排是否严格保持字符位置（P2-06） | ⬜ 需实机确认 |
| V-03 | 含图片、emoji、超长无空格串章节的实际排版效果（P2-02、P3-05） | ⚠️ 部分覆盖：emoji 与超长串已由单测覆盖；含内联 SVG 章节的排版已用真实数据验证（109KB → 1.4KB） |
| V-04 | 封面冷启动 20 本书时 EDT 是否流畅（P3-04） | ⬜ 需实机确认 |
| V-06 | T-01~T-09 各项接口实测（搜书 WS 端口与鉴权、`/cover` 与 `/image` 响应形态、写操作字段、`/testReplaceRule` 请求体） | ✅ 已实测 T-01~T-05、T-07、T-08（结论见第 6 节）；T-06、T-09 仍缺对照环境 |

### 10.4 自动化验证结论

| 项 | 结果 |
|---|---|
| `./gradlew build` | ✅ 通过（编译无告警 + 单测 + Kover + 打包） |
| `./gradlew test` | ✅ 通过，**59 个用例** |
| `./gradlew verifyPlugin` | ✅ 通过，4 个 IDE 版本全部 `Compatible` |
| 兼容性矩阵 | `IC-242.26775.15`、`IC-243.28141.18`、`IC-251.29188.11`、`IC-252.28539.13` |
| API 使用 | 无内部 API 使用、无弃用 API 使用 |
| 构建产物 | `build/distributions/legado-reader-1.6.0.zip` |
| 单测覆盖范围 | `TextLayoutEngine`（13）、`ImageMarkup`（16）、`AddressNormalizer`（8）、`ReadingStatsStorage`（7）、`ChapterCacheService`（6）、`ApiCapabilityService`（6）、`PageDataDisplay`（3） |
| V-05 结论 | 平台 API 全部为公开稳定接口，`verifyPlugin` 无 API 兼容性问题 |

### 10.5 新增单测说明

| 测试类 | 覆盖点 |
|---|---|
| `TextLayoutEngineTest` | 空内容、单页容纳、按高度切页、页区间连续且完整覆盖、**代理对不被拆分**、极窄宽度不死循环、优先在空白处断行、空行占高、非法尺寸退化为单页 |
| `AddressNormalizerTest` | 补协议、保留显式协议、去尾斜杠、去空白、`host:port` 不误判协议、协议切换、拼接不产生 `//` |
| `ChapterCacheServiceTest` | 缓存命中不回源、未命中回源并写入、按书隔离、LRU 淘汰最久未用项、清空、空键忽略 |
| `ReadingStatsStorageTest` | 结算累计、多段累加、开启新会话先结算旧会话、零长度忽略、无会话结算无副作用、阅读中实时可见、重置清空 |
| `ApiCapabilityServiceTest` | 默认可用、接口不存在触发降级、临时故障不降级、嵌套异常可识别、成功恢复、地址切换重置 |

### 10.6 验证命令

```bash
./gradlew build            # 编译 + 单测 + Kover + 打包
./gradlew test             # 单元测试
./gradlew verifyPlugin     # 推荐 IDE 版本兼容性验证
./gradlew runIde           # 沙箱实机验证（V-01 ~ V-04）
```

### 10.7 行内阅读与正文插图补充实现（2026-09-21）

计划落地后，实践中暴露的显示问题与补充实现：

| 项 | 问题 | 实现 |
|---|---|---|
| 行内分页口径 | 行内内容追加在代码行末尾、只有 1 个可见行，按编辑器宽高排版会把整章压成 5 页、单页 677 字 | 改用固定字数分页（`PaginationContext.byCharCount` + `TextLayoutEngine.layoutByCharCount`），默认 30 字/页，设置项 `inlineCharsPerLine`（5~200）；真实数据 5 页 → 106 页，单页 ≤30 字 |
| 行内多窗口 | `handleChapterLoaded` 会跳过「当时没有打开编辑器」的窗口，这些窗口之后一直空白 | `EditorLineReaderService` 改为 Application Service，新增 `ensurePagination(project)`；绘制器发现本窗口无分页时惰性补建（按会话内容 + 共享偏移定位），并以 `initializing` 集合防重复 |
| 正文插图开关 | 无开关，且关闭后段评无法单独控制 | 新增设置项 `enableBodyImage`（默认开启），关闭时不请求图片、段评数量一并隐藏；开关语义统一由 `PluginSettingsStorage.showBodyImage(state)` 决定 |
| 插图尺寸 | 图片铺满面板宽度，影响阅读 | 显示宽度上限 320px（`TextBodyPanel.MAX_IMAGE_WIDTH_PX`），小于上限的图保持原尺寸不放大 |
| 内联 SVG 段评 | 源站把段评数量做成内联 SVG，被当作图片请求且 base64 参与排版 | `ImageMarkup.sanitizeForReading(content, keepSegmentComment)`：提取 SVG 内 `<text>` 作为行内文本（开启时形如 `[99+]`），非 SVG 的 data URI 丢弃；整理置于分页之前（`ContentPreparer`） |
| 行内隐藏段评 | 行内阅读不宜出现评论数 | 仅在显示层去除（`ImageMarkup.stripSegmentComments` 由 `PageData.formatForDisplay` 调用），不改动原文，避免分页偏移与阅读进度漂移 |
| 设置即时生效 | 切换插图开关后正文不刷新 | `MainPanelEventHandler.reprepareContent` 从章节缓存取原文按新设置重新整理并写回会话，再重排；`EditorLineReaderService` 亦改为按会话内容重排 |
| 进度偏移越界 | 整理后正文变短，服务端保存的偏移可能超出长度，会被当作末页跳到章尾 | `SelectBookHandler.resumePosition` 校验偏移范围，越界按章首处理并记日志 |
| 规则前后对照 | `ApiUtil.testReplaceRule` 传 pattern 会被服务端判「格式不对」，且无调用方（死代码） | 契约改为接收 `ReplaceRuleDTO`（实测正则/字面量均通过）；设置页「净化测试」在恰好一条规则生效时自动与服务端对照，不一致时提示 |
| 快捷键设置（P3-12 延伸） | 快捷键只能在 IDE 的 Keymap 页面改，插件内只提供跳转链接 | 新增设置页「快捷键」分组（`ShortcutPanel` + `ShortcutCaptureDialog`）：12 个插件动作可设置 / 清除 / 恢复默认，键盘组合与鼠标按键（含滚轮）均可录入 |

