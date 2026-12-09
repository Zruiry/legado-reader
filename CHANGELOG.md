# Changelog

Legado Reader是 [开源阅读APP](https://github.com/gedoor/legado) 的Jetbrains IDE插件版，旨在随时随地在IDE中进行阅读。比如：

- 在IDE中的窗口中
- 在任意一行代码后
- 随时隐藏/显示，任意调节颜色和大小

## [Unreleased]

### Added

- :sparkles: feat: 设置新增「多窗口阅读进度同步」，开启后翻页位置在多个 IDE 窗口间同步，新打开的阅读窗口直接回到当前章节与位置

### Fixed

- :bug: fix: 连接失败、接口报错等运行期失败不再以 ERROR 级日志触发 IDE 的「Fatal Errors」上报窗口，错误只在插件界面提示（详细堆栈仍写入 idea.log）

## [1.6.0] - 2026-09-21

### Added

- :sparkles: feat: 真实排版分页，按窗口宽度与字体折行，emoji 等代理对不再被截断
- :sparkles: feat: 新增章节目录面板，支持搜索过滤、当前章高亮、已读标记与双击跳转
- :sparkles: feat: 书架新增卡片视图，展示封面、阅读进度与「有新章」角标
- :sparkles: feat: 新增阅读位置状态栏组件，点击可展开目录
- :sparkles: feat: 支持在线搜书（WebSocket），搜索结果可试读或加入书架
- :sparkles: feat: 搜书结果双击即为试读，试读书籍会在返回书架时自动移除，需手动点击「加入书架」才会保留
- :sparkles: feat: 书架工具栏新增「从书架移除」入口，无需再进右键菜单
- :sparkles: feat: 设置新增「显示正文插图」开关，默认开启，关闭后正文只显示文字，段评数量一并隐藏
- :sparkles: feat: 段评数量等内联装饰以英文中括号行内显示（如「[99+]」），不再占用正文版面
- :sparkles: feat: 设置页新增「快捷键」分组，插件动作的快捷键可直接在插件内设置、清除与恢复默认，无需跳转 IDE 的 Keymap 页面
- :sparkles: feat: 支持书签与笔记，按字符偏移定位，窗口宽度变化后依然准确
- :sparkles: feat: 支持服务端替换规则净化正文，设置页可预览净化效果
- :sparkles: feat: 新增阅读时长统计（今日 / 本周 / 累计）
- :sparkles: feat: 支持书源导入导出
- :sparkles: feat: 正文支持插图渲染，图片加载失败降级为占位符
- :sparkles: feat: 新增章节内容缓存与预加载，断网时可继续阅读已缓存章节
- :sparkles: feat: 设置页按「阅读 / 外观 / 书源与规则 / 网络 / 高级」分组，新增排版设置与恢复默认

### Changed

- :recycle: refactor: 分页由字符数切分改为按字体度量真实排版，分页结果按窗口隔离
- :recycle: refactor: 分页管理器由 Application 级降为 Project 级，多窗口不再互相覆盖
- :recycle: refactor: 指令与分页事件携带所属窗口，其他窗口的翻页不再影响本窗口光标
- :recycle: refactor: 处理器注册与行内阅读订阅改为不依赖 project 生命周期，关闭首个窗口后新开窗口仍可用
- :recycle: refactor: 统一 HTTP 超时（连接 3s / 读取 10s）与自定义参数注入，异步任务改用 IDE 线程池
- :recycle: refactor: 行内阅读改为按固定字数分页（默认每行 30 字，可在设置中调整），原先按编辑器宽高排版会把整章压成极少数几页
- :recycle: refactor: 正文插图显示宽度限制在 320px 以内，原先会铺满面板宽度影响阅读
- :arrow_up: build: Hutool 升级至 5.8.36

### Fixed

- :bug: fix: 多窗口共用全局单例面板导致的内容串台与幽灵更新
- :bug: fix: 地址未写协议或带尾斜杠时请求失败，现按 http 兜底并在失败后回退 https
- :bug: fix: 请求失败只提示笼统文案，现展示具体原因并提供重试入口
- :bug: fix: 行内内容可能出现在错误窗口的问题
- :bug: fix: 章节加载成功后未收起加载动画，正文区一直显示「正在加载」
- :bug: fix: 在线搜书面板缺少返回书架入口，进入后无法回到书架
- :bug: fix: IDE 配置的 HTTP 代理会劫持插件请求（HTTP 与搜书 WebSocket），导致书架加载失败或搜书不可用，现统一强制直连
- :bug: fix: 服务端返回 3xx 时被判定为「响应内容为空」，现与浏览器一致跟随重定向
- :bug: fix: 用 https 访问只提供 HTTP 的端口时报「证书不受信任」，现归类为协议不匹配并给出对应提示
- :bug: fix: 搜书请求发送格式错误，服务端要求 `{"key":"..."}`，原实现发送裸关键词被直接拒绝
- :bug: fix: WebSocket 消息分片未拼接，服务端搜索结果被拆成多片后逐片解析失败，导致搜到书却显示无结果
- :bug: fix: 搜书静默阈值低于服务端批间隔（实测最大 2.2 秒），会截断最后一批结果，现放宽至 4 秒
- :bug: fix: 服务端搜完会主动关闭连接，原实现仍要等满 20 秒，现关闭即结束本轮
- :bug: fix: 搜书候选地址漏掉了配置地址本身，现按「端口 + 1 → 配置地址 → 1235」依次尝试
- :bug: fix: 搜书已连通但无结果时误报「无法连接」，现区分「搜不到」与「连不上」
- :bug: fix: 搜书结果列表成倍重复，服务端每条消息都是累计快照而原实现按增量累加，现按快照替换并按 bookUrl 去重
- :bug: fix: 搜索结果转书籍时丢失 `tocUrl`、`kind`、`wordCount`、`variable` 等字段，导致部分书源无法解析
- :bug: fix: 章节加载失败时直接展示服务端底层报错，现补充换书源重试的引导
- :bug: fix: 行内阅读显示图片标记原文，现自动去除图片标记
- :bug: fix: 正文插图一直显示占位方框，服务端要求 `url` 为书址、`path` 为图片地址，原实现两者用反导致返回「图片链接为空」
- :bug: fix: 正文中的 `[img]` 方括号图片标记取不到地址，现兼容两种写法
- :bug: fix: 二进制接口返回的 JSON 错误被当作图片数据，只留下「解码失败」，现识别并抛出服务端真实原因
- :bug: fix: 源站的内联 SVG 段评图标被当成大图显示，现提取其数量并以英文中括号行内显示（如「[99+]」），不再占满正文
- :bug: fix: 内联 SVG 的 base64 会被分页当成正文，单章页码虚高数十倍（实测 46 页 → 2 页），现于分页前清理
- :bug: fix: 切换「显示正文插图」开关后正文不刷新，现立即按新设置重新整理并重排当前章节
- :bug: fix: 行内阅读显示段评数量，现行内一律隐藏（仅显示层处理，不影响分页偏移与阅读进度）
- :bug: fix: 章节加载时没有打开编辑器的窗口，行内阅读此后一直空白，现已支持按需补建分页
- :bug: fix: 正文整理后长度变化，服务端保存的进度偏移可能越界并跳到章尾，现校验范围后按章首处理
- :bug: fix: 替换规则的前后对照接口参数格式错误且无调用方，现改为传完整规则并接入设置页对照

## [1.5.1] - 2025-12-25

### Added

- :sparkles: feat: 新增字体和行高设置，支持设置中预览字体样式 (4866872)
- :memo: docs: 增加插件的官方市场地址 (cd91d52)

### Changed

- :memo: docs: 使用README中的片段作为插件描述 (60f6977)

### Removed
- :fire: chore: 清理不必提交的配置文件 (5b2ef828)

### Fixed

- :bug: fix: 设置页修改值不会触发isModified，不会重置 (ac91417)
- :bug: fix: 正文页报错后返回书架按钮无效 (822c2f0)
- :bug: fix: 当字体大小为0时，阅读异常 (3d44d22)

## [1.5.0] - 2025-12-21

### Added

- docs: 添加 claude.md (dffa3d7)
- feat: **支持行内阅读模式，可以在代码行后阅读** (a5e06fb)

### Changed

- build: 升级 IntelliJ 插件 SDK 和 Gradle 版本，**支持最低IDE版本：2024.2** (67b7227)
- refactor: 所有 action 实现事件驱动，优化 UI 更新流程  (01e4670)(60bd4d9)
- refactor: 重构地址历史和插件设置管理，不兼容历史设置 (67763dd)
- refactor: 重构数据层 (fd214fb)
- refactor: 彻底移除 CurrentReadData 并改用 ReadingSessionManager (438d047)

[Unreleased]: https://github.com/nancheung/legado-reader/compare/v1.6.0...HEAD
[1.6.0]: https://github.com/nancheung/legado-reader/compare/v1.5.1...v1.6.0
[1.5.1]: https://github.com/nancheung/legado-reader/compare/v1.4.1...v1.5.1
[1.5.0]: https://github.com/nancheung/legado-reader/commits/v1.5.0
