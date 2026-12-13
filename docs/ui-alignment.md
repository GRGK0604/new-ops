# UI 与动效对齐审计报告（Native Android vs Demo A 原型）

> 审计基准：`/Users/dahetao/Desktop/newapi/design-demos/a-material.html`（配合 `design-demos/shared/data.js`）
> 审计对象：`/Users/dahetao/Desktop/newapi/app/src/main/java/com/newapi/ops/`
> 视觉取证：
> - 原型截图与动效逐帧：Headless Chrome（390×844 @3x）输出于 `/tmp/ui-audit/proto/` 及 `/tmp/ui-audit/frames/proto_*`
> - App 截图与录屏抽帧：`emulator-5554`（1080×2400, 420dpi）输出于 `/tmp/ui-audit/app/` 及 `/tmp/ui-audit/frames/app_*`
>
> 优先级定义：
> - **P0**：用户明确点名或肉眼极显著的结构/动效偏差
> - **P1**：交互或视觉上明显可感知的差异
> - **P2**：细节打磨（间距、圆角、字号、微动效、边界态）

---

## 1. 审计总览与统计

本次共审计 **21 个模块、39 项差异**（P0: **12**，P1: **20**，P2: **7**）。核心根因集中在四点：
1. **顶栏与收起架构完全偏离**：App 采用了 Material 3 `LargeTopAppBar`（104dp→56dp 不透明折叠），而原型是「单行 56dp 浮层顶栏 + 上滑后背景/标题/筛选条淡出上移 + 按钮原地变身悬浮毛玻璃圆钮」。
2. **搜索框与 `fexp` 筛选动效降级**：搜索框从「顶栏内由搜索图标向左水平推开窗口（文字静止被边缘揭示）」被改为「顶栏下方垂直展开第二行输入框」；`fexp` 可展开筛选从「按钮宽度过渡 + 标签淡出淡入 + 箭头 90° 旋转 + 选项 clip-path 错峰滑入 + 深色滑块延迟显现」被改为无动画的 `if/else` 硬切换。
3. **全局视觉语言偏“卡片化”**：原型整体为极简无卡片无分割线设计（`.dl`、`.menu`、`.wallet`、`.summary`、概览区块均靠留白分隔），App 大量包裹 `bg2` 圆角卡片与 `HorizontalDivider`。
4. **导航框架变更**：原型使用左侧抽屉（`drawer` + 全屏右滑跟手手势，抽屉底部切站点），App 改为 5 项底部 `NavigationBar`（并在多选模式出现双底栏叠加）。

---

## 2. 顶部栏与上滑收起态（用户点名 · 首要项）

参考截图：
- 原型展开/收起：`/tmp/ui-audit/proto/03_channels_top.png`、`/tmp/ui-audit/proto/04_channels_compact.png`、`/tmp/ui-audit/proto/14_tokens_compact.png`、`/tmp/ui-audit/proto/27_dark_channels_compact.png`、`/tmp/ui-audit/frames/proto_compact_02.png`
- App 展开/收起：`/tmp/ui-audit/app/03_channels_top.png`、`/tmp/ui-audit/app/04_channels_compact.png`、`/tmp/ui-audit/app/13_tokens_top.png`、`/tmp/ui-audit/app/14_tokens_compact.png`、`/tmp/ui-audit/app/27_dark_tokens_compact.png`、`/tmp/ui-audit/frames/app_scroll/0018.png`

### 2.1 [P0] 顶栏基础形态与高度（LargeTopAppBar vs 单行浮层 `.top`）
- **原型规格**（`a-material.html:80-84, 175-178, 920-924`）：
  - `.top` 绝对定位于主内容区顶部（`position: absolute; top: 0; left: 0; right: 0; z-index: 3`），`.screen` 通过 `padding-top: var(--top-h)` 留白，列表内容可以滚到顶栏背后。
  - `.bar` 为**单行固定高度 56px**（`padding: 0 6px 0 4px; gap: 2px`），左菜单钮（40×40）+ 标题 `<h1>`（`20px / 24px / 600`）+ 右操作钮（40×40）。**不存在 104dp 大标题态**。
  - 滚动超过 `2px` 且未进入 compact 时，`.top.lined` 显示底部 1px 分隔线（`box-shadow: 0 1px 0 var(--line)`，颜色与阴影 `200ms cubic-bezier(.4,0,.2,1)` 过渡）。
- **App 现状**（`ui/components/TopBar.kt:33-90`）：
  - 使用 M3 `LargeTopAppBar`，`expandedHeight = 104.dp`、`collapsedHeight = 56.dp`，标题在展开时为 `26.sp / 32.sp`。
  - 使用 `Scaffold(topBar = ...)` 的线性垂直布局，列表位于 `innerPadding` 下方，内容永远无法穿透到顶栏按钮后方。
  - `TopBar.kt:54-62` 在 `collapsedFraction > 0.5f` 时硬切换字号（`26.sp` → `20.sp`），无平滑插值，滚动中会出现字号跳变；且短列表（如 `ChannelsScreen` 仅 5 条）折叠后无法通过向下滑动恢复展开（实测见 `/tmp/ui-audit/app/04b_channels_back_top.png`）。
- **差异**：高度、标题形态、层次（浮层 vs 占位）及折叠机制完全不同。
- **Compose 实现建议**：
  - 放弃 `LargeTopAppBar`，改用 `Box` 叠加结构：底层 `LazyColumn`（`contentPadding = PaddingValues(top = topBarTotalHeight)`），顶层叠加自定义 `FloatingTopOverlay`（`Modifier.align(Alignment.TopCenter)`）。
  - 标题行固定 `56.dp` + `statusBarsPadding()`，标题固定 `20.sp / 24.sp / SemiBold`。
  - 底部 1dp 分隔线改用 `animateColorAsState(if (isScrolled && !compact) colors.line else Color.Transparent, Motion.standardTween(Motion.Medium))` 渐显，避免 `if (showDivider)` 硬闪。

### 2.2 [P0] 上滑收起动画与触发滞回阈值（`setCompact`）
- **原型规格**（`a-material.html:183-196, 925-929, 2325-2335`）：
  - **触发规则**（带滞回防抖，非跟随手指像素）：
    - `y < 48px` → `acc = 0; setCompact(false)`
    - 向下滚动内容（手指上滑 `dy > 0`）：累计 `acc = max(0, acc) + dy`，超过 `24px` 触发 `setCompact(true)`
    - 向上滚动内容（手指下滑 `dy < 0`）：累计 `acc = min(0, acc) + dy`，超过 `-36px` 触发 `setCompact(false)`
    - 搜索打开 / 多选模式 / 抽屉打开时禁止进入 `compact`（`setCompact` 直接 return）。
  - **收起动效时序**（`.top.compact`）：
    - `.top` 背景色 `var(--bg) → transparent`、`box-shadow → none`（`200ms --ease-io`），且 `pointer-events: none` 让中间空白区域可穿透滚动/点击列表。
    - `.ttl`（标题）与 `.filters`（筛选条）：**淡出 `120ms linear`**（`--t1`），同时**向上位移**（`.ttl`: `translateY(-6px)`，`.filters`: `translateY(-10px)`，`300ms cubic-bezier(.2,0,0,1)`），`pointer-events: none`。
    - 展开回来时顺序相反：`.ttl` 与 `.filters` **延迟 `120ms`（`--t1`）后再 `200ms --ease-io` 淡入**，位移 `300ms --ease` 归零，实现「旧出 t1 → 新进 t2」。
- **App 现状**（`TopBar.kt:33-90`，`ChannelsScreen.kt:135, 169-243`，`TokensScreen.kt:122, 173-239`，`LogsScreen.kt:115, 159-218`）：
  - 使用 `TopAppBarDefaults.exitUntilCollapsedScrollBehavior()`，只把 104dp 大标题缩成 56dp 实心底栏；标题不消失、筛选条不收起、顶栏背景永远不透明。
- **差异**：完全缺失「整块顶栏退隐、标题+筛选条淡出上移」的紧凑态交互。
- **Compose 实现建议**：
  - 编写自定义 `NestedScrollConnection`（`rememberCompactTopBarState`）：在 `onPreScroll`/`onPostScroll` 中跟踪 `firstVisibleItemIndex`/`scrollOffset` 与累计滚动增量 `accPx`（按 density 换算 `48.dp` / `24.dp` / `-36.dp` 阈值），输出 `isCompact: Boolean`。
  - 用 `updateTransition(targetState = isCompact)` 驱动：
    - `topBgColor`: `colors.bg` ↔ `Color.Transparent`（`200ms EaseStandard`）
    - `titleAlpha` / `filtersAlpha`: 进入 compact 时 `tween(120, easing = LinearEasing)`；退出 compact 时 `tween(200, delayMillis = 120, easing = EaseStandard)`
    - `titleTranslationY`: `0.dp` ↔ `-6.dp`（`300ms EaseEmphasized`）
    - `filtersTranslationY`: `0.dp` ↔ `-10.dp`（`300ms EaseEmphasized`）
  - 当 `isCompact == true` 时，移除顶栏背景与筛选条的 clickable/pointerInput 拦截（外层 `Box` 不拦截触摸，仅按钮自身可点）。

### 2.3 [P0] 上滑收起后顶部按钮变身悬浮毛玻璃圆钮
- **原型规格**（`a-material.html:26, 47, 85-89, 184-196`）：
  - 作用对象：顶栏所有 `.bar > .ib`（左侧菜单钮、右侧排序/筛选/通知/设置钮）以及搜索框按钮 `.sbox .sw`（40×40px，圆角 20px）。
  - 浅色玻璃 token：`--glass: rgba(247,250,249,.62)`、`--glass-line: rgba(22,29,27,.08)`、`--glass-fx: blur(16px) saturate(1.7)`。
  - 深色玻璃 token：`--glass: rgba(30,37,35,.58)`、`--glass-line: rgba(225,230,228,.10)`、`--glass-fx: blur(16px) saturate(1.7)`。
  - 过渡属性（全部 `200ms cubic-bezier(.4,0,.2,1)`）：
    - `background-color`: `transparent → var(--glass)`
    - `backdrop-filter`: `blur(0px) saturate(1) → blur(16px) saturate(1.7)`
    - `box-shadow`: `none → inset 0 0 0 0.5px var(--glass-line), 0 2px 10px rgba(0,0,0,.08)`（0.5px 内描边 + 柔和投影）
    - 图标前景色 `color`: `var(--ink-2) → var(--ink)`（收起后对比度提高）
    - 红/主色角标 `.ib .bd` 的外环描边：`box-shadow: 0 0 0 2px var(--bg) → 0 0 0 0 transparent`（避免在半透明毛玻璃上出现不透明白/黑圈）。
  - 按压反馈：`.ib:active` 瞬时（`0s`）变为 `var(--bg-3)`。
- **App 现状**（`ui/theme/Color.kt:79-80, 116-117`）：
  - `AppColors` 中已定义了 `glass`（`0x9EF7FAF9` / `0x941E2523`）和 `glassLine`（`0x14161D1B` / `0x1AE1E6E4`），但**全项目零处引用**！
  - 顶栏按钮均为标准 `IconButton`，无背景圆底、无毛玻璃、无描边、无投影、无颜色加深过渡。
- **差异**：用户明确点名的核心视觉特征完全未实现。
- **Compose 实现建议**：
  - 引入 **Haze** 库（`dev.chrisbanes.haze:haze` + `haze-materials`，支持 `minSdk = 26`，在 Android 12+ 使用原生 `RenderEffect` 实时背景模糊 + 饱和度，Android 11 及以下自动降级为半透明背景）：
    - 给底层可滚动内容容器加 `Modifier.hazeSource(state = hazeState)`。
    - 封装 `GlassIconButton(compact: Boolean, hazeState: HazeState, ...)`（`size(40.dp)` + `CircleShape`）：
      - 随 `compact` 动画 `glassProgress: Float`（`200ms EaseStandard`），控制 `HazeStyle(backgroundColor = colors.glass, blurRadius = 16.dp * glassProgress, tint = HazeTint(colors.glass.copy(alpha = colors.glass.alpha * glassProgress)))`。
      - Android 12+ 可叠加 `ColorMatrix.setToSaturation(1f + 0.7f * glassProgress)` 或使用 Haze 的 `noiseFactor = 0f` + 自定义 tint。
      - `shadow(elevation = (3.dp * glassProgress), shape = CircleShape, ambientColor = Color.Black.copy(0.08f), spotColor = Color.Black.copy(0.08f))` + `border(0.5.dp, colors.glassLine.copy(alpha = glassProgress), CircleShape)`。
      - 图标 tint 由 `animateColorAsState(if (compact) colors.ink else colors.ink2, Motion.standardTween(Motion.Medium))` 驱动。
      - 角标外环 `border(2.dp, colors.bg.copy(alpha = 1f - glassProgress), CircleShape)`。

### 2.4 [P1] 顶栏切换页面 / 进出多选时的 `swapIn` 微浮入动效
- **原型规格**（`a-material.html:90-92, 886, 1059`）：
  - `.bar.swap > *, .filters.swap > *` 播放 `@keyframes swapIn { from { opacity: 0; transform: translateY(4px); } }`，时长 `200ms cubic-bezier(.2,0,0,1)`（仅在顶栏“身份”切换时触发，如切换 Tab 或进出多选）。
- **App 现状**（`ChannelsScreen.kt:171-177`, `TokensScreen.kt:175-181`）：
  - 进出多选用 `AnimatedContent` 仅做 `fadeIn/fadeOut`，无 `translateY(4.dp)` 轻浮入；切换 Tab 时由于每个 Tab 各自持有独立 `Scaffold`，仅靠 `NavHost` 的整页 `fadeIn/fadeOut`，缺少顶栏与筛选条子元素统一的 `4dp` 上浮入场。
- **Compose 实现建议**：
  - `AnimatedContent` 的 `enter` 改为 `fadeIn(Motion.enterTween(Motion.Medium)) + slideInVertically(Motion.enterTween(Motion.Medium)) { with(density) { 4.dp.roundToPx() } }`。

---

## 3. 搜索框展开与收起动效（用户点名 · 首要项）

参考截图与帧序列：
- 原型：`/tmp/ui-audit/proto/05_channels_search_open.png`、`/tmp/ui-audit/frames/proto_search_open_02.png`、`/tmp/ui-audit/frames/proto_search_open_05.png`
- App：`/tmp/ui-audit/app/05_channels_search_open.png`、`/tmp/ui-audit/frames/app_search/0015.png`、`/tmp/ui-audit/frames/app_search/0020.png`

### 3.1 [P0] 搜索框定位与“水平推窗揭示”动画（`.sbox` / `.sw` / `.sf` / `.si`）
- **原型规格**（`a-material.html:97-120, 906-918, 1907-1919`）：
  - **位置**：位于**顶栏内部同一行**（`top: 8px; height: 40px; left: 50px` [紧邻左侧菜单按钮]；`right: var(--sr)` [右边缘锚定搜索槽位 `.sslot` 的右边缘]），展开时**直接覆盖标题 `.ttl`**，完全不推挤下方的筛选条和列表！
  - **双层逆向位移“揭示窗”原理**：
    - 外窗 `.sw`：`border-radius: 20px; overflow: hidden; right: 0`。收起时 `left: var(--off)`（宽 40px，刚好框住搜索图标）；打开时 `left: 0`（宽 `--sw`），背景 `transparent → var(--bg-2)`（`200ms --ease-io`）。
    - 内输入区 `.sf`：宽度固定为满宽 `--sw`，收起时 `transform: translateX(-var(--off))`（与外窗 `.sw` 的 `left` 精确抵消），打开时 `transform: none`。因此**输入框文字与 placeholder 在屏幕坐标系中保持完全静止**，像窗帘被向左拉开一样逐字显露，没有任何文字挤压或平移抖动！
    - 搜索图标 `.si`（40×40px）：收起时 `translateX(var(--off))` 停在右侧槽位；打开时 `translateX(2px)` 紧贴窗口左缘滑到最左侧，颜色 `var(--ink-2) → var(--ink-3)`，内部 SVG 同步缩小 `scale(1 → 0.82)`。
    - 关闭按钮 `.sx`（36×36px，位于右侧 `right: 2px`）：打开时延迟 `120ms`（`--t1`）再 `200ms --ease-io` 淡入；收起时 `120ms linear` 立即淡出。
    - 顶栏标题 `.ttl`：打开搜索时（`.bar.searching .ttl`）`120ms linear` 淡出至 `opacity: 0`；关闭搜索时延迟 `120ms` 再 `200ms --ease-io` 淡入。
    - **非对称时长**：展开 `--tm: 300ms`（`--t3`）；收起 `.sbox.closing` `--tm: 260ms`，均用 `cubic-bezier(.2,0,0,1)`。
    - **收起时延迟清文本**：关闭搜索 300ms 后才清空 `<input>` 的显示值，防止收起动画中途文字突然闪空。
    - **紧凑态兼容**：当处于 `compact` 态且搜索未打开时，`.sbox .sw`（40×40 圆形窗口）自动承接毛玻璃背景与阴影，点击展开时可无缝从毛玻璃圆钮展开为搜索框（原型 `setCompact` 阻止搜索态下进入 compact；如果是在 compact 态点击搜索，需要退出 compact 或保持可见，原型里在 compact 态点搜索 `S.searching = true`，`.sbox.open .sw` 覆盖背景）。
- **App 现状**（`ui/components/SearchField.kt:113-135`，`ChannelsScreen.kt:190-195, 217-223`，`TokensScreen.kt:194-199, 221-227`，`LogsScreen.kt:165-170, 190-196`，`UsersScreen.kt:143-148, 159-165`，`RedemptionsScreen.kt:189-194, 209-215`）：
  - `ExpandableSearchBar` 放在 `CollapsibleTopBar` **下方**，使用 `expandVertically(300ms) + fadeIn(200ms)` 向下撑开一行 56dp 区域（44dp 框 + 12dp padding），把筛选条和整个列表往下推。
  - 顶栏上的搜索图标原地切换成 `Icons.Default.Close`，输入框内的搜索图标是静态新出现的，无任何图标位移或缩放。
  - 搜索打开时未自动 `FocusRequester.requestFocus()`，也未同步隐藏顶栏标题。
  - 关闭按钮 `X` 仅在 `query.isNotEmpty()` 时才出现，而不是搜索框打开即显示（用于关闭搜索）。
- **差异**：属于完全不同的 UI 结构与动效模式，是用户点名的最核心问题之一。
- **Compose 实现建议**：
  - 在 `FloatingTopOverlay` 的 56dp 顶栏行内叠加 `MorphingSearchBox`：
    - 使用 `BoxWithConstraints` 测量可用展开宽度 `expandedWidth`（从左侧导航钮右侧到搜索槽位右边缘）与折叠位移 `collapsedOffset = expandedWidth - 40.dp`。
    - 用 `animateFloatAsState(targetValue = if (isSearching) 1f else 0f, animationSpec = tween(if (isSearching) 300 else 260, easing = EaseEmphasized))` 驱动进度 `p`：
      - 外窗 `Box`（`height(40.dp)`、`clip(RoundedCornerShape(20.dp))`、`align(Alignment.CenterEnd)`）：宽 `lerp(40.dp, expandedWidth, p)`，背景色在 `transparent / glass` ↔ `colors.bg2` 间 `200ms EaseStandard` 过渡。
      - 内输入层 `Box`（`requiredWidth(expandedWidth)`，左对齐于屏幕目标位置）：`Modifier.graphicsLayer { translationX = -(1f - p) * collapsedOffsetPx }`（或用 `layout` 固定在右侧 `requiredWidth` 内逆向偏移），使文字和 placeholder 在窗口展开时**绝对静止被揭示**。
      - 搜索图标 `Box(40.dp)` 独立于裁切层外（或在顶层）：`graphicsLayer { translationX = lerp(collapsedOffsetPx, 2.dp.toPx(), p) }`，内部 `Icon` 做 `scale = lerp(1f, 0.82f, p)`，颜色 `ink2 ↔ ink3`（compact 未展开时 `ink`）。
      - 关闭按钮 `sx`（`36.dp`）：`alpha` 打开时 `tween(200, delayMillis = 120, EaseStandard)`，收起时 `tween(120, LinearEasing)`；点击关闭搜索并延迟 300ms 再清理输入框视觉残留（避免收起中途文字突闪）。
      - 顶栏标题 `alpha` 同步反相（打开搜索 `120ms linear` 淡出，关闭搜索 `delay 120ms + 200ms EaseStandard` 淡入）。
      - 搜索打开时自动 `focusRequester.requestFocus()` 弹出软键盘，关闭时 `focusManager.clearFocus()`。

### 3.2 [P2] 搜索框内字号、高度与输入防抖
- **原型规格**（`a-material.html:101, 111, 531, 2321`）：
  - 顶栏搜索框高 `40px`（圆角 `20px`），页内搜索框 `.psearch` 高 `44px`（圆角 `22px`），文字均为 `15.5px`，输入防抖 `280ms`。
- **App 现状**（`SearchField.kt:50-51, 73`）：
  - 统一使用 `44.dp / 22.dp`（页内搜索符合 `.psearch`，但顶栏搜索框应为 `40.dp / 20.dp`）。
- **Compose 实现建议**：顶栏 `MorphingSearchBox` 用 `40.dp / 20.dp`，页内 `SearchField` 保持 `44.dp / 22.dp`。

---

## 4. 筛选行与可展开筛选按钮（`fexp`）

参考截图与帧序列：
- 原型：`/tmp/ui-audit/proto/06_channels_fexp_open.png`、`/tmp/ui-audit/proto/18_logs_fexp_open.png`、`/tmp/ui-audit/frames/proto_fexp_open_02.png`
- App：`/tmp/ui-audit/app/06_channels_fexp_open.png`、`/tmp/ui-audit/app/18_logs_fexp_open.png`、`/tmp/ui-audit/frames/app_fexp/`

### 4.1 [P0] `fexp` 展开/收起全套编排动效完全缺失
- **原型规格**（`a-material.html:147-166, 995-1042, 1920-1927`）：
  - 用于「渠道分组（`chGroup`）」和「日志时间（`lgRange`）」。
  - **触发按钮（`.fexp-btn`）**：
    - 展开时背景变为 `var(--bg-2)`、文字 `var(--ink)`（`200ms --ease-io`）；非默认条件生效且收起时为 `var(--primary-soft)` / `var(--on-primary-soft)`。
    - 箭头图标 `.i` 旋转 `0deg → 90deg`（指向左 `<`，`300ms --ease`）。
    - **标签文字与宽度变形（`setFexpLabel`）**：当文字在「`vip` / `近 1 天`」与「`分组` / `时间`」间切换时，按钮宽度在 `300ms --ease` 内平滑过渡到新宽度；同时旧文字 `120ms linear` 淡出至 `0`，120ms 时替换文字再淡入（旧出 t1 → 新进 t2）。
  - **后面被覆盖的筛选项（`.fexp-rest`）**：
    - 展开时：`opacity: 1 → 0`（`120ms linear`）+ `translateX(0 → 16px)`（`200ms --ease-in`），`pointer-events: none`。
    - 收起时：延迟 `120ms` 后 `opacity: 0 → 1`（`200ms --ease-io`）+ `translateX(16px → 0)`（`300ms --ease`）。
  - **推出的选项组（`.fexp-opts`）**：
    - 绝对定位在触发按钮右侧 `left: calc(100% + 6px)`，展开时滚动容器自动 `scrollTo({ left: 0, behavior: 'smooth' })`。
    - 容器裁切揭示：收起 `clip-path: inset(0 100% 0 0 round 15px)`（`200ms --ease-in`）；展开延迟 `120ms` 后 `inset(0 -4px 0 0 round 15px)`（`300ms --ease`）。
    - **逐项错峰入场**：每个选项 `.fc` 带序号 `--i`，收起态 `opacity: 0; translateX(-8px)`；展开时延迟 `120ms + i * 24ms`，`opacity` 用 `200ms --ease-io`、`transform` 用 `300ms --ease` 滑入。
    - **展开选项组内的深色滑块 `.ind`**：延迟 `120ms + selectedIndex * 24ms + 60ms` 后再 `200ms --ease-io` 淡入。
    - **点击选项后的停留反馈**（`a-material.html:1921-1927`）：选中新选项后，先让深色滑块滑过去（`fexpSync`），**停留 `260ms`** 让用户看清选中结果，再自动收起 `setFexpOpen(null)`！若选「自定义」（日志时间），先收起 `fexp`，**延迟 `140ms`** 再弹出日期范围弹层。
- **App 现状**（`ChannelsScreen.kt:438-489`，`LogsScreen.kt:369-460`）：
  - 用 `if (groupExpanded) { ... } else { ... }` 直接硬替换整个右侧区域，**零动画**。
  - 触发按钮箭头 `Icons.Default.KeyboardArrowDown` 不会旋转（展开后仍朝下），按钮宽度与标签文字硬跳变。
  - 展开后的选项用的是独立 `AppFilterChip`，没有滑动的深色指示器 `FilterPillGroup`。
  - 点击选项后立刻 `groupExpanded = false` 瞬间收起，没有 260ms 确认停留。
- **差异**：整套标志性的展开筛选编排动效在 App 中几乎为零。
- **Compose 实现建议**：
  - 封装通用组件 `ExpandableFilterChip` + `FilterRowWithExpandable`：
    - 触发按钮：用 `animateContentSize(Motion.moveTween(Motion.Slow))` 处理宽度变形；内部文字用 `AnimatedContent` 配 `fadeIn(tween(200, 120, EaseStandard)) togetherWith fadeOut(tween(120, easing = LinearEasing))`；箭头用 `animateFloatAsState(if (expanded) 90f else 0f, Motion.moveTween(Motion.Slow))` 配 `graphicsLayer { rotationZ = it }`。
    - 右侧用同一坐标系的 `Box` 叠放 `restContent` 与 `optionsContent`（外层套 `horizontalScroll`，展开时 `LaunchedEffect(expanded) { if (expanded) scrollState.animateScrollTo(0) }`）：
      - `restContent`：`graphicsLayer` 控制 `alpha`（收起 `120ms linear`；恢复 `delay 120ms + 200ms EaseStandard`）和 `translationX`（`0 ↔ 16.dp`）。
      - `optionsContent`：外层用 `drawWithContent { clipRect(right = size.width * clipProgress) { this@drawWithContent.drawContent() } }` 实现从左向右裁切揭示；内部每项 `i` 用独立 `animateFloatAsState` 或 `Transition` 带 `delayMillis = 120 + i * 24` 做 `alpha`（200ms）+ `translationX(-8.dp → 0)`（300ms）；选中态复用 `FilterPillGroup`（其深色滑块在 `delayMillis = 120 + selIdx * 24 + 60` 后淡入）。
    - 选中选项后在协程内 `delay(260); expanded = false`；选「自定义」时 `expanded = false; delay(140); showRangePicker = true`。

### 4.2 [P1] 筛选条选项计数、间距与触控热区
- **原型规格**（`a-material.html:127-137, 1047-1058, 1072`）：
  - `.filters` 内边距 `padding: 0 12px 8px`，芯片间距 `gap: 2px`。
  - 渠道与令牌主筛选芯片带右侧计数 `<span class="n num">`（如 `全部 186`、`启用 165`、`已禁用 21`；字重 `400`，`opacity: .75`）。
  - 芯片通过 `::before { inset: -7px -2px }` 将 30px 视觉高度扩展到 **44px 触控热区**。
  - 分隔竖线 `.fsep`：`width: 1px; margin: 6px 2px`（在 30px 行内高 18px）。
- **App 现状**（`FilterChipRow.kt:44-51, 87-128`，`ChannelsScreen.kt:436`，`TokensScreen.kt:164`）：
  - `FilterPillGroup` 不支持计数显示（`AppFilterChip` 有 `count` 参数，但 `ChannelsScreen`/`TokensScreen` 使用 `FilterPillGroup` 时完全未传计数）。
  - 视觉高 `30.dp`，未扩展到 44–48dp 最小触控热区（Compose `clickable` 无 `minimumInteractiveComponentSize`）。
  - `FilterChipRow` 间距 `4.dp`、垂直 padding `vertical = 4.dp`。
- **Compose 实现建议**：
  - 给 `FilterPillGroup` 增加 `counts: List<Int?>? = null` 支持（渠道和令牌可传已知计数，或在接口未返回分状态计数时保留槽位/显示已知总数）。
  - 给筛选条与芯片加 `minHeight(44.dp)` 外层触控热区或利用 Compose `TouchTarget` 扩展，同时保持视觉胶囊高度 `30.dp`。

---

## 5. 全局动效 Token、时序规则与 Reduced Motion

### 5.1 [P1] “旧出 t1 → 新进 t2”规则执行不一致
- **原型规格**（`a-material.html:28-32`）：
  - `--ease: cubic-bezier(.2,0,0,1)`（进入与位移）、`--ease-in: cubic-bezier(.3,0,.8,.15)`（离场）、`--ease-io: cubic-bezier(.4,0,.2,1)`（原地变化）。
  - `--t1: 120ms`、`--t2: 200ms`、`--t3: 300ms`。
  - **核心编排原则**：「同一次变化里旧内容先用 t1 淡出，新内容再用 t2 淡入（即新内容需 `delayMillis = 120`）；空间位移一律 t3」。
- **App 现状**（`ui/theme/Motion.kt:1-28`，`AppNavHost.kt:350-353`，`ChannelsScreen.kt:174-175`，`ModelMappingEditor.kt:109-110`，`LoginScreen.kt:124-125`）：
  - `Motion.kt` 的三个缓动与三个时长定义与原型一致，但**没有任何 `delayMillis = Motion.Fast` 的顺序淡入辅助函数**。
  - 所有 `AnimatedContent` 均写 `fadeIn(Motion.enterTween(Motion.Medium)) togetherWith fadeOut(Motion.exitTween(Motion.Fast))`，导致新旧内容**同时叠化**而非「旧先 t1 退场、新再 t2 进场」，且淡入用 `EaseEmphasized` 而非原型淡入常用的 `EaseStandard`（`--ease-io`），淡出用 `EaseExit` 而非原型淡出常用的 `linear`。
- **Compose 实现建议**：
  - 在 `Motion.kt` 中补充标准编排方法：
    ```kotlin
    fun <T> fadeInAfterExit(durationMillis: Int = Medium): TweenSpec<T> =
        tween(durationMillis = durationMillis, delayMillis = Fast, easing = EaseStandard)
    fun <T> fadeOutFast(): TweenSpec<T> =
        tween(durationMillis = Fast, easing = LinearEasing)
    ```
  - 所有内容替换型 `AnimatedContent` 统一改为 `fadeIn(Motion.fadeInAfterExit()) togetherWith fadeOut(Motion.fadeOutFast())`。

### 5.2 [P2] Reduced Motion（减少动态效果）适配
- **原型规格**（`a-material.html:615`）：
  - `@media (prefers-reduced-motion: reduce)` 将所有 transition/animation 缩至 `0.01ms`。
- **App 现状**：
  - 未显式检查系统 `Settings.Global.ANIMATOR_DURATION_SCALE`；Compose 自身会遵循 `animator_duration_scale`（当设为 0 时 Compose 动画会即时完成），但手写的 `delay(260)` / `delay(140)` 协程等待不会自动跳过。
- **Compose 实现建议**：在涉及协同 `delay(...)` 的地方（如 `fexp` 260ms 停留、搜索清空延迟）读取 `Settings.Global.getFloat(cr, ANIMATOR_DURATION_SCALE, 1f)`，为 0 时直接跳过延迟。

---

## 6. 分段控件与滑块指示器（`IND` / `placeInd`）

参考截图：
- 原型：`/tmp/ui-audit/proto/01_home_top.png`、`/tmp/ui-audit/proto/03_channels_top.png`、`/tmp/ui-audit/proto/19_logs_daterange_sheet.png`
- App：`/tmp/ui-audit/app/01_home_top.png`、`/tmp/ui-audit/app/03_channels_top.png`、`/tmp/ui-audit/app/19_logs_daterange_sheet.png`

### 6.1 [P1] 初次渲染滑块从 0 滑入 / 缺少“新渲染直接就位”逻辑
- **原型规格**（`a-material.html:139-145, 934-960`）：
  - `.ind` 规则：「选中项变化时滑过去（`300ms --ease`），**新渲染时直接就位（`transition: none`）**」。
  - `selectedIndex < 0`（无选中项，如日志选中了额外类型或自定义日期不匹配快捷项）时 `.ind.void` 隐藏。
  - `.tabs-s`（概览近 7 天指标切换、模型重定向可视化/JSON 切换）：容器 `border-radius: 10px; padding: 2px`，按钮 `flex: none; height: 26px; padding: 0 10px; border-radius: 8px; font-size: 12px`（**按文字宽度自适应，不是等宽**！）。
- **App 现状**（`ui/components/SegmentedControl.kt:45-197`）：
  - `animatedOffset` 和 `animatedWidth` 的初始值为 `0.dp`（首次测量前 `bounds` 为空）。当 `onGloballyPositioned` 首次回调填充 `bounds[selectedIndex]` 时，`animateDpAsState` 会从 `0.dp` 动画拉长/滑到选中项位置（尤其当默认选中非第 0 项、或组件刚进入视图时可见一次明显的“从左边缘展开滑块”伪动画）！
  - `SegmentedControl(compact = true)` 仍设置 `equalWidth = true` 且调用处硬编码固定宽度（如 `HomeScreen.kt:430` `Modifier.width(196.dp)`、`ModelMappingEditor.kt:95` `Modifier.width(136.dp)`），且高度为 `30.dp`（内容 `26.dp` + padding `4.dp`），导致“消耗 / Token / 请求数”中短词周围空白过大。
  - `FilterPillGroup` 在 `selectedIndex == -1`（如 `LogsScreen.kt:367` 选中额外日志类型时）时，`activeBounds == null` 会瞬间隐藏，但再次选中时会从旧位置滑出。
- **Compose 实现建议**：
  - 在 `SlidingOptionTrack` 中用 `var hasPlacedInitial by remember(options.size) { mutableStateOf(false) }` + `Animatable`：首次获得 `activeBounds` 时用 `snapTo()` 直接就位（无动画），后续 `selectedIndex` 变更才 `animateTo(..., Motion.moveTween(Motion.Slow))`。
  - `SegmentedControl(compact = true)` 改为 `equalWidth = false`、`padding(horizontal = 10.dp)`，去掉调用方硬编码 `Modifier.width(...)`，让胶囊宽度自然贴合文字，与原型 `.tabs-s` 完全一致。
  - 日期范围选择器快捷项（`DateRangePickerSheet.kt:184-203`）改用 `FilterPillGroup` 以获得深色滑块滑动效果。

---

## 7. Chip 与三种选中态语义 + Option / Tag 形态

参考截图：
- 原型：`/tmp/ui-audit/proto/07_channels_sort_sheet.png`、`/tmp/ui-audit/proto/11_channel_form_mapping.png`、`/tmp/ui-audit/proto/16_token_form.png`
- App：`/tmp/ui-audit/app/07_channels_sort_sheet.png`、`/tmp/ui-audit/app/11_channel_form_mapping.png`、`/tmp/ui-audit/app/16_token_form.png`

### 7.1 [P1] 表单/弹层选项芯片 `SelectableChip` 圆角、高度与描边不匹配原型 `.opt`
- **原型规格**（`a-material.html:426-428, 478-479`）：
  - `.opt`：**完全胶囊形** `height: 36px; border-radius: 18px; padding: 0 14px; font-size: 13.5px; font-weight: 500`。
  - 未选中：`background: var(--bg-2); color: var(--ink-2); border: 1px solid transparent`。
  - 选中：`background: var(--primary-soft); color: var(--on-primary-soft); border-color: var(--primary)`（**100% 不透明 `--primary` 1px 描边**，文字字重不变）。
  - 「+ 新分组」按钮 `.opt.add`：`height: 36px; border-radius: 18px; background: transparent; border: 1px dashed var(--line-strong); color: var(--ink-2)`（**虚线边框 + 胶囊圆角 + 中性色文字**）。
- **App 现状**（`ui/components/FormControls.kt:428-486`，`ChannelFormScreen.kt:530-555`）：
  - `SelectableChip` 为圆角矩形：`height(34.dp)`、`RoundedCornerShape(10.dp)`、未选中文字用 `colors.ink`（比原型 `ink2` 重）、选中边框用 `colors.primary.copy(alpha = 0.45f)`（半透明偏淡）、字号 `12.5.sp` 且选中时切换 `SemiBold` 导致芯片宽度抖动。
  - 「+ 新分组」用 `RoundedCornerShape(10.dp)` + **实线边框** + `colors.primary` 绿字，与原型虚线胶囊不符。
- **Compose 实现建议**：
  - `SelectableChip` 调整为 `height(36.dp)`、`RoundedCornerShape(18.dp)`、`padding(horizontal = 14.dp)`、未选中前景色 `colors.ink2`、选中边框 `1.dp` 实色 `colors.primary`（颜色用 `animateColorAsState(..., Motion.standardTween(Motion.Medium))` 过渡）、字号 `13.5.sp` 恒定 `FontWeight.Medium`。
  - 「+ 新分组」用 `drawBehind { drawRoundRect(..., style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))) }` 画虚线胶囊边框，文字与图标用 `colors.ink2`。

### 7.2 [P2] 模型标签 `.tag` 尺寸、圆角与增删动效
- **原型规格**（`a-material.html:417, 467-473, 1995`）：
  - `.tag`：`height: 26px; border-radius: 6px; padding: 0 9px; font-size: 12.5px; background: var(--bg-2); color: var(--ink-2)`。
  - 表单可移除标签：新增时播放 `tagIn`（`scale(0.85 → 1) + fadeIn`, `200ms --ease`）；删除时先播放 `tagOut`（`scale(1 → 0.85) + fadeOut`, `120ms --ease-in`），120ms 后再从列表移除。
- **App 现状**（`ChannelDetailScreen.kt:495-506`，`ChannelFormScreen.kt:705-739`）：
  - `RoundedCornerShape(8.dp)`、文字 `colors.ink`（原型 `ink2`）、高度靠 padding 撑开不固定 26dp；增删模型芯片无 `scale(0.85)` 进出动画。
- **Compose 实现建议**：统一封装 `ModelTagChip`（`height(26.dp)`、`RoundedCornerShape(6.dp)`、`colors.ink2`），配合 `AnimatedVisibility` 或 `LaunchedEffect` 实现 200ms 缩放入场与 120ms 缩放离场。

---

## 8. FAB（悬浮新建按钮）

参考截图：
- 原型：`/tmp/ui-audit/proto/03_channels_top.png`、`/tmp/ui-audit/frames/proto_compact_02.png`
- App：`/tmp/ui-audit/app/03_channels_top.png`、`/tmp/ui-audit/app/14_tokens_compact.png`

### 8.1 [P1] FAB 滚动收缩触发逻辑、尺寸与隐藏动画偏差
- **原型规格**（`a-material.html:383-387, 1081-1084, 2332`）：
  - 仅在「渠道」和「令牌」主列表页显示，多选时隐藏；文案固定「新建」。
  - 尺寸：`height: 52px; border-radius: 16px; padding: 0 18px 0 14px; gap: 8px; right: 16px; bottom: 20px + safe-area`。
  - **收缩触发**：`fab.classList.toggle('mini', dy > 0 && y > 40)` —— **随滚动方向切换**：向下滚且超过 40px 时收缩为 52×52 方形圆角按钮（`.fab.mini`: `padding: 0 14px; gap: 0; .lbl max-width: 0`，`200ms --ease`）；**一旦向上回滚（`dy <= 0`）立即重新展开**（不必滚回列表顶部！）。
  - **隐藏/显示动效**：`.fab.hide` 同时做 `opacity: 0`（`200ms --ease-io`）和 **`transform: scale(0.8)`**（`200ms --ease`）。
- **App 现状**（`ui/components/TopBar.kt:153-158`，`ui/components/FormControls.kt:586-610`）：
  - `rememberFabExpanded()` 写死为 `firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset < 60`，导致**向下滚一段后即使往上回滚也不会重新展开**，必须滚回顶部才展开。
  - 使用 M3 `ExtendedFloatingActionButton`（默认高 `56.dp` 而非 `52.dp`，默认自带 M3 展开/收缩缓动）。
  - `AppFab` 显隐仅做 `fadeIn/fadeOut`，**缺少 `scaleIn(initialScale = 0.8f)` / `scaleOut(targetScale = 0.8f)`**。
- **Compose 实现建议**：
  - 将 FAB 展开态与顶栏的 `NestedScrollConnection` 联动（`dy > 0 && totalScroll > 40.dp` 收缩，`dy < 0` 展开）。
  - `AppFab` 高度设为 `52.dp`（或自定义 52dp `Surface` + `AnimatedVisibility` 文字），整体显隐加上 `scaleIn(Motion.enterTween(Motion.Medium), initialScale = 0.8f) + fadeIn(Motion.standardTween(Motion.Medium))` 与 `scaleOut(Motion.enterTween(Motion.Medium), targetScale = 0.8f) + fadeOut(Motion.standardTween(Motion.Medium))`。

---

## 9. 导航架构（原型侧边抽屉 vs App 底部导航栏）

参考截图：
- 原型：`/tmp/ui-audit/proto/23_drawer_open.png`、`/tmp/ui-audit/proto/24_drawer_sites_open.png`、`/tmp/ui-audit/proto/28_dark_drawer.png`
- App：`/tmp/ui-audit/app/01_home_top.png`、`/tmp/ui-audit/app/08_channels_selmode.png`

### 9.1 [P0] 一级导航形态根本差异（侧边抽屉 vs 底部 NavigationBar）
- **原型规格**（`a-material.html:343-375, 816-880`）：
  - **无底部导航栏**，全屏内容直通手势条，视觉极其通透。
  - **左侧抽屉 `.drawer`**：宽 `min(300px, 82%)`，右侧圆角 `0 20px 20px 0`，`background: var(--bg)`，阴影 `--shadow`，遮罩 `--scrim`（`300ms --ease-io`），滑入/滑出 `translateX(-102%) ↔ 0`（`300ms --ease`）。
  - **支持全屏跟手右滑拉出 / 左滑关闭**（`a-material.html:847-879`，排除 `.filters/.chart/input/.sheet`，速度 `|v| > 0.4` 或拖过一半判定开合）。
  - 抽屉头部：40px 圆形头像 + 昵称 + `余额 $xxx`。
  - 抽屉菜单项（`.dr-item`）：高 `50px; border-radius: 25px`，选中态 `primary-soft / on-primary-soft / 600`；右侧带**实时角标**：渠道异常数（红底白字胶囊 `cnt crit`）、令牌需注意数（灰字 `cnt mute`）。
  - 抽屉底部站点切换器（`.dr-site`）：当前站点卡片（`bg-2` 14px 圆角 + 32px 主色方块头像 + 向上箭头 180° 旋转展开其他站点列表与「添加站点」，`max-height 0 ↔ 320px`, `300ms --ease`）。
- **App 现状**（`ui/nav/AppNavHost.kt:285-336`，`MeScreen.kt:299-307`）：
  - 使用 5 项 M3 `NavigationBar`（带顶部 1dp `line` 分隔线），彻底移除了侧边抽屉、左滑手势、顶栏左侧菜单按钮、渠道异常/令牌警告计数角标，并把站点切换放进「我的」二级弹窗。
  - 副作用：多选模式时 `SelectionActionBar` 只能堆在 `NavigationBar` 上方，底部双栏占去 ~140dp 高度（见 `/tmp/ui-audit/app/08_channels_selmode.png`）；且没有了左上角按钮后，上滑紧凑态只剩右上角 1–2 个毛玻璃钮，失去原型左右对称悬浮的平衡感。
- **差异**：最核心的全局导航架构分歧。
- **Compose 实现建议**：
  - **若严格对齐原型**：改用 `ModalNavigationDrawer`（`ModalDrawerSheet` 宽 `300.dp.coerceAtMost(screenWidth * 0.82f)`、`RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp)`、`drawerContainerColor = colors.bg`、`scrimColor = colors.scrim`），顶栏左侧放菜单 `GlassIconButton`，并把抽屉底部的可展开站点切换器还原，同时去掉 `NavigationBar`（多选底栏直接贴底显示）。
  - **注**：在 Android 10+ 全面屏手势导航下，系统左边缘 24dp 为返回手势区，`ModalNavigationDrawer` 原生仅响应边缘拖动易与系统返回冲突；可配合自定义水平拖拽手势（排除横向滚动的筛选条和图表区域，类似原型 `a-material.html:851`）实现页面内右滑拉出抽屉。

---

## 10. 页面推入/弹出切换动效与 Tab 切换

### 10.1 [P0] 二级页面推入/弹出缺少全宽视差（`100% → 0` 与底层 `0 → -24%`）
- **原型规格**（`a-material.html:389-394, 1303-1319`）：
  - `pushPage`：新页面 `.page` 从右侧**全宽** `translateX(100%) → translateX(0)`（`300ms --ease`，**无 fade**，自带 `--shadow` 左侧投影），同时**前一层页面**（`.page.under`）产生视差退让 `translateX(0) → translateX(-24%)`（`300ms --ease`）。
  - `popPage`：当前页滑回 `translateX(100%)`（`300ms --ease`），同时下层页从 `-24% → 0` 同步回位。
  - **一级 Tab 切换**（`a-material.html:613-614, 1079`）：非列表页（概览、我的）整页内容播放 `.enter`（`opacity: 0; translateY(6px) → none`, `300ms --ease`），配合顶栏/筛选条的 `swapIn`（`translateY(4px) → 0`, `200ms --ease`）。
- **App 现状**（`ui/nav/AppNavHost.kt:132-150, 350-354`）：
  - `subScreen` 仅定义了 `enterTransition`（`slideInHorizontally { it / 4 } + fadeIn`）和 `popExitTransition`（`slideOutHorizontally { it / 4 } + fadeOut`）：
    1. 滑动幅度仅为 `it / 4`（25% 短距淡滑），而非全宽 `it`（100%）覆盖推入；
    2. **完全缺失 `exitTransition` 和 `popEnterTransition`**，继承了 `NavHost` 默认的 `fadeOut(120ms)` / `fadeIn(200ms)`！结果推入新页时下层页不是向左视差移动 `-24%`，而是直接 120ms 淡出白闪，返回时下层页原地淡入！
  - 一级 Tab 切换为纯 `fadeIn(200ms)` / `fadeOut(120ms)`，无 `translateY(6.dp)` 微上浮。
- **差异**：页面推进层次感与原生 iOS/Material 视差推栈体感差距很大。
- **Compose 实现建议**：
  - 在 `AppNavHost.kt` 的 `subScreen` 中补全四个方向的转场：
    ```kotlin
    enterTransition = { slideInHorizontally(Motion.moveTween(Motion.Slow)) { it } },
    exitTransition = { slideOutHorizontally(Motion.moveTween(Motion.Slow)) { -(it * 0.24f).toInt() } },
    popEnterTransition = { slideInHorizontally(Motion.moveTween(Motion.Slow)) { -(it * 0.24f).toInt() } },
    popExitTransition = { slideOutHorizontally(Motion.moveTween(Motion.Slow)) { it } },
    ```
  - 并在二级页面根节点加左边缘投影或右侧推入时的遮罩感（Android 14+ 同时自然兼容 Predictive Back 手势）。
  - 一级 Tab 切入增加 `slideInVertically(Motion.moveTween(Motion.Slow)) { with(density) { 6.dp.roundToPx() } } + fadeIn(Motion.fadeInAfterExit())`。

---

## 11. 底部弹层（`sheet`）与确认对话框（`confirmDlg`）

参考截图：
- 原型：`/tmp/ui-audit/proto/07_channels_sort_sheet.png`、`/tmp/ui-audit/proto/25_confirm_dialog.png`
- App：`/tmp/ui-audit/app/07_channels_sort_sheet.png`、`/tmp/ui-audit/app/25_confirm_dialog.png`

### 11.1 [P1] 底部弹层动画参数、最大高度与内容滚动结构
- **原型规格**（`a-material.html:581-592, 1328-1347`）：
  - 遮罩 `.scrim`：`rgba(0,0,0,.32)`（浅）/ `rgba(0,0,0,.55)`（深），`opacity 0 ↔ 1`（`300ms --ease-io`）。
  - 弹层 `.sheet`：`border-radius: 20px 20px 0 0`、`max-height: calc(100% - 64px)`、`transform: translateY(100%) ↔ none`（`300ms --ease`）；顶部固定抓手区 `.grab`（`padding: 10px 20px 4px`；抓手条 `32×4px; border-radius: 2px; var(--line-strong); margin-bottom: 10px` + `h2 17px/24px/600` + `.sub 12.5px var(--ink-2)`），下方 `.sb-body` 独立滚动（`padding: 8px 20px 16px+safe`），拖动手柄向下超过 `90px` 关闭。
  - `.sheet .menu` 使用负水平边距 `margin: 0 -8px` 且 `.sheet .mi` 用 `padding: 8px; border-radius: 12px`，使菜单文字与上方标题左缘严格对齐！
- **App 现状**（`ui/components/AppBottomSheet.kt:29-91`）：
  - 使用 M3 `ModalBottomSheet`，圆角 `20.dp`、抓手 `32×4.dp`、水平内边距 `20.dp` 对齐较好。
  - **差异 1**：`ModalBottomSheet` 的入场/退场使用 M3 内置 spring 动画，不遵循 `300ms EaseEmphasized`；且未设置 `maxHeight = screenHeight - 64.dp`（也未支持 `.sheet.tall` 固定高模式，导致目标模型选择器高度不足）。
  - **差异 2**：`MenuRow` 在弹层内仍有 `padding(horizontal = 12.dp)`，未做 `-8.dp` 负边距抵消，导致弹层内的菜单文字（如 `/tmp/ui-audit/app/07_channels_sort_sheet.png` 中的「默认（优先级）」）比标题「排序方式」缩进了 `12dp`！
- **Compose 实现建议**：
  - 给 `AppBottomSheet` 增加 `tall: Boolean = false` 参数（`tall = true` 时内容区域占满 `LocalConfiguration.current.screenHeightDp.dp - 64.dp`）。
  - 弹层内使用的 `MenuRow` 去掉额外左右缩进（或容器用 `padding(horizontal = 12.dp)`、标题用 `padding(horizontal = 8.dp)`），保证标题、分组标签、菜单项文字严格左对齐。

### 11.2 [P2] 确认对话框入场缩放动效与按钮文案/间距
- **原型规格**（`a-material.html:596-604, 1349-1356`）：
  - `.dialog`：`max-width: 312px; border-radius: 24px; padding: 22px 22px 14px`；标题 `18px/600`、`margin-bottom: 8px`；正文 `14px/20px var(--ink-2)`；按钮高 `40px; padding: 0 14px; border-radius: 20px; font-weight: 600`；打开时 `scale(0.94 → 1) + opacity(0 → 1)`（`200ms --ease` / `--ease-io`）。
- **App 现状**（`ui/components/StateViews.kt:282-329`）：
  - 使用 M3 `AlertDialog`（默认宽 280–560dp、padding 24dp、系统默认弹窗动画非 `scale(0.94)` 200ms），视觉上整体接近（见 `/tmp/ui-audit/app/25_confirm_dialog.png`），但内边距和圆润度略显松散，且弹出为硬淡入无微缩放。
- **Compose 实现建议**：如需精确对齐，可用 `Dialog(properties = DialogProperties(usePlatformDefaultWidth = false))` + `AnimatedVisibility(scaleIn(Motion.enterTween(Motion.Medium), 0.94f) + fadeIn(Motion.standardTween(Motion.Medium)))` 包裹 `widthIn(max = 312.dp)` 卡片。

---

## 12. 列表与分组吸顶 / 分段折叠（`.sh` / `secToggle`）

参考截图：
- 原型：`/tmp/ui-audit/proto/17_logs_top.png`
- App：`/tmp/ui-audit/app/17_logs_top.png`

### 12.1 [P1] 日志分组粒度与吸顶头样式/动效差异
- **原型规格**（`a-material.html:199-207, 923, 1250-1253`）：
  - 日志按**小时**分段（如 `13:00 – 13:59`，右侧 `61 条 · $5.54`）。
  - 吸顶分组头 `.sh`：`height: 40px; padding: 0 20px; background: var(--bg); font-size: 12.5px; font-weight: 500; color: var(--ink-3)`，**无底部分割线**！
  - **动态吸顶位置**：`top` 在展开态贴在顶栏+筛选条下方（`--sticky = h`），在 compact 态**平滑上移**（`transition: top 300ms --ease`）贴近 56px 处，避免顶部留出空洞！
  - 可折叠分段（`.sh.tap`）：点击触发 `secToggle`，右侧小箭头 `.chev` 旋转 `0deg ↔ -90deg`（`200ms --ease`）。
- **App 现状**（`LogsScreen.kt:286-297, 525-566`，`ListRow.kt:296-337`）：
  - `LogsScreen` 按**天**分段（如「今天」），而非按小时分段。
  - `LogDayStickyHeader` 绘制了 1dp 底部分割线（`colors.line`），标题用 `colors.ink2` + `SemiBold`（原型是 `ink3` + `Medium` 无分割线），垂直 padding 撑开高度非固定 `40.dp`。
  - `SectionHeader` 不支持折叠/展开交互与旋转 chevron。
- **Compose 实现建议**：
  - `LogDayStickyHeader` 去掉底部 `drawLine` 分割线，固定 `height(40.dp)`、颜色改 `colors.ink3`、`FontWeight.Medium`。
  - 当引入浮层顶栏 compact 态后，使用 `animateDpAsState(if (isCompact) statusBar + 56.dp else topBarHeight, Motion.moveTween(Motion.Slow))` 联动吸顶头顶部偏移或列表 `contentPadding`。
  - 在 `SectionHeader` 中提供可选 `expanded: Boolean?` 参数，配合 `animateFloatAsState(if (expanded) 0f else -90f, Motion.enterTween(Motion.Medium))` 旋转箭头。

---

## 13. 骨架屏与加载动画（`.sk-*` / 分页 / 入场错峰）

参考截图：
- 原型：`/tmp/ui-audit/proto/03a_channels_skeleton.png`

### 13.1 [P1] 骨架屏结构与扫光曲线、缺失列表加载完成后的错峰淡入
- **原型规格**（`a-material.html:246-256, 1116-1140`）：
  - 首次加载：1 个分组标题骨架 `.sk-h`（`height: 40px; padding: 15px 20px`，内含 `84×10px` 骨架条）+ **10 行** `.sk-row`（每行 64px：8px 圆点 + 左两行随机变化宽度 `[62,84], [48,70], ...` + **右侧仅 1 条** `44–61px × 13px` 骨架条）。
  - 扫光动画：`linear-gradient(100deg, var(--sk) 30%, var(--sk-hi) 50%, var(--sk) 70%)`，`1.3s ease-in-out infinite`（非 linear）。
  - **加载更多（分页底部）**：使用 **3 行骨架屏** `.sk-row`（而非旋转菊花圆圈！）。
  - **数据就绪入场动效**：新加载出的列表项带 `.in` 类，按索引错峰淡入 `skIn { from { opacity: 0; } }`，时长 `320ms ease-out`，每项间隔 `18ms`（最多前 12 项，`Math.min(i - animFrom, 12) * 18ms`）。
- **App 现状**（`ui/components/StateViews.kt:54-167`，`ui/components/Paging.kt:216-230`）：
  - `SkeletonList` 默认 6–8 行、**缺少顶部 `.sk-h` 分组头骨架**、副标题宽度恒为 `0.38f`（原型在 54%–84% 变化）、右侧画了**2 条**骨架（原型仅 1 条）、扫光缓动用 `LinearEasing`（原型 `ease-in-out`）。
  - `pagingFooter` 加载更多时显示 M3 `CircularProgressIndicator(20.dp)`，而非 3 行骨架屏。
  - 数据加载完成后列表项直接瞬间出现，无 `320ms` / `18ms` 错峰淡入动画。
- **Compose 实现建议**：
  - 调整 `SkeletonList`：支持 `showHeader: Boolean = true`，右侧改为单条可变宽 `44–62.dp`，左两行采用原型的 10 组宽度表，扫光缓动改为 `FastOutSlowInEasing`。
  - `pagingFooter` 的 `isLoadingMore` 分支改渲染 `SkeletonList(count = 3, showHeader = false)`。
  - 给首屏及翻页新入场的 `LazyColumn` items 挂轻量的 `Modifier.staggeredFadeIn(index)`（`LaunchedEffect` 驱动 `Animatable(0f)` → `1f`，`tween(320, delayMillis = (index.coerceAtMost(12)) * 18, easing = FastOutSlowInEasing)`，仅 `graphicsLayer { alpha }` 不触发重组）。

---

## 14. Toast / Snackbar（`.snack`）

参考截图：
- 原型：`/tmp/ui-audit/proto/29_dark_toast.png`
- App：`/tmp/ui-audit/app/08_channels_selmode.png`（底部失败提示）、`StateViews.kt:332-367`

### 14.1 [P1] Snackbar 进出位移动画、悬浮避让与时长偏差
- **原型规格**（`a-material.html:605-611, 1358-1365`）：
  - 样式：`left: 12px; right: 12px; min-height: 46px; border-radius: 10px; background: var(--inverse); color: var(--on-inverse); box-shadow: var(--shadow); font-size: 13.5px; line-height: 19px; padding: 4px 6px 4px 16px`。
  - 动效：从 `translateY(12px); opacity: 0` 平滑上浮到 `none; opacity: 1`（`200ms --ease` / `--ease-io`）；底部位置变化 `.snack.high`（`bottom: 16px → 84px`）也有 `200ms --ease` 过渡。
  - **位置避让**：有 FAB（渠道/令牌列表）或处于多选模式时自动上移至 `bottom: 84px + safe-area`，不遮挡 FAB 或多选底栏。
  - 时长：无操作按钮 `2600ms`；有操作按钮（如「撤销」「启用」）`5000ms`。
- **App 现状**（`ui/components/StateViews.kt:332-367, 424-435`）：
  - 使用 M3 `SnackbarHost`：默认仅做 `scale(0.8→1) + fade` 动画，无 `translateY(12.dp)` 上浮；`SnackbarDuration.Short` 为 4000ms（原型 2600ms）、`Long` 为 10000ms（原型 5000ms）。
  - 字号继承默认 `bodyMedium`（14sp），padding 默认较大，整体比原型略厚。
- **Compose 实现建议**：
  - 自定义 `AppSnackbarHost` 内的 `AnimatedVisibility` / 自定义 host 过渡为 `slideInVertically(Motion.enterTween(Motion.Medium)) { 12.dp } + fadeIn(Motion.standardTween(Motion.Medium))` 与对应 `slideOutVertically + fadeOut`。
  - 自定义展示时长（在 `showMessage` 内用 `SnackbarDuration.Indefinite` + `delay(if (actionLabel != null) 5000L else 2600L)` 后 `dismiss()`），精确匹配原型 2.6s / 5s。

---

## 15. 开关（`.tg`）、步进器（`.stp`）与单选点（`.radio`）

参考截图：
- 原型：`/tmp/ui-audit/proto/07_channels_sort_sheet.png`、`/tmp/ui-audit/proto/11_channel_form_mapping.png`
- App：`/tmp/ui-audit/app/07_channels_sort_sheet.png`、`/tmp/ui-audit/app/11_channel_form_mapping.png`

### 15.1 [P1] 单选点 `RadioDot` 视觉结构反转（粗圆环 vs 外圈+独立实心内点）
- **原型规格**（`a-material.html:593-595`）：
  - 未选中：`20×20px` 圆环，`border: 2px solid var(--ink-3)`。
  - 选中：外圈 `border: 2px solid var(--primary)`，中间是**独立的 `10×10px` 实心 `--primary` 圆点**（外圈与内点之间有 3px 透明间隔）。
- **App 现状**（`ui/components/ListRow.kt:495-509`，`TokensScreen.kt:360-369`）：
  - 选中态用 `Modifier.border(width = 6.dp, color = colors.primary, shape = CircleShape)`，画出来是一个**极粗绿圈+中间留白洞**，与标准 RadioButton 及原型完全相反！且未选中用 `1.5.dp` `lineStrong`（原型 `2px ink-3`），且 `TokensScreen` 还重复写了一遍。
- **Compose 实现建议**：
  - 改用单节点 `Canvas` / `drawBehind` 绘制 `RadioDot`：始终画 `2.dp` 外圆环（颜色 `ink3 ↔ primary` `200ms EaseStandard`），选中时叠加居中实心圆（半径 `0.dp → 5.dp` `animateDpAsState`, `200ms EaseEmphasized`）。删除 `TokensScreen.kt:360-369` 重复实现，统一调用 `RadioDot`。

### 15.2 [P2] 开关 `ToggleRow` / `CompactSwitch` 与步进器 `Stepper` 细节差异
- **原型规格**（`a-material.html:446-456`）：
  - `.tg`：`44×26px`，圆形滑块 `20×20px`，关闭 `left: 3px; bg: var(--bg)`，开启 `translateX(18px); bg: var(--on-primary)`，`200ms --ease`，轨道 `var(--line-strong) ↔ var(--primary)` `200ms --ease-io`，滑块投影 `0 1px 2px rgba(0,0,0,.2)`。原型中**没有 38×22 的 `CompactSwitch`**（列表行内无内联开关）。
  - `.stp`：`height: 44px; border-radius: 22px; background: var(--bg-2)`，左右按钮 `44×44px`，图标 `22px`（`ic('minus')` / `ic('add')`），按压背景 `var(--bg-3)`。
- **App 现状**（`ui/components/FormControls.kt:69-210`）：
  - `ToggleRow` 尺寸 `44×26.dp`、滑块 `20.dp`、偏移 `3.dp ↔ 21.dp`、动效 `200ms` **与原型高度一致**！（仅阴影透明度为 `0.12f`，原型 `0.20f`；行内水平 padding 为 `12.dp`，原型 `.tgl-row` 在表单内为 `2px` 与其他表单标题左齐）。
  - `Stepper` 尺寸 `44.dp / 22.dp` 高度一致，仅左右图标为 `18.dp`（原型 `22px`），禁用态降为 `0.4f` 透明（比原型更友好，可保留）。
- **Compose 实现建议**：`ToggleRow` 在表单内使用时可支持 `horizontalPadding = 2.dp` 对齐表单左缘；`Stepper` 图标微调至 `20–22.dp`。

---

## 16. 多选模式（顶栏、筛选条淡化、复选框、底栏）

参考截图：
- 原型：`/tmp/ui-audit/proto/08_channels_selmode.png`
- App：`/tmp/ui-audit/app/08_channels_selmode.png`

### 16.1 [P0] 多选顶栏配色缺失（白底 vs `primary-soft` 浅绿底）
- **原型规格**（`a-material.html:93-95, 179, 889-892`）：
  - `.bar.sel` 背景切换为 **`var(--primary-soft)`**，标题与所有图标颜色切换为 **`var(--on-primary-soft)`**（`200ms --ease-io`）；顶部全选图标为 `selectAll`（虚线框选图标）。
- **App 现状**（`ui/components/SelectionBar.kt:43-78`）：
  - `SelectionTopBar` 使用 `containerColor = colors.bg`、`titleContentColor = colors.ink`、`icon = colors.ink2`，与普通顶栏底色完全一致，缺少进入多选模式的强视觉状态区分。
- **Compose 实现建议**：`SelectionTopBar`（以及状态栏背景区）使用 `containerColor = colors.primarySoft`、`titleContentColor = colors.onPrimarySoft`、`navigationIconContentColor = colors.onPrimarySoft`、`actionIconContentColor = colors.onPrimarySoft`。

### 16.2 [P0] 多选模式下筛选条被移除导致列表跳动（应保留并淡化至 0.38）
- **原型规格**（`a-material.html:180-181`）：
  - `.top.sel .filters { opacity: .38; pointer-events: none; transition: opacity var(--t2) var(--ease-io); }` —— 筛选条**保持占位**并平滑变淡为 38% 不可点，列表零位移。
- **App 现状**（`ChannelsScreen.kt:225`，`TokensScreen.kt:229`，`RedemptionsScreen.kt:217`）：
  - 用 `if (!uiState.isSelecting)` 直接销毁整个筛选条，导致进入/退出多选瞬间整页列表上下跳动 `38dp`。
- **Compose 实现建议**：始终渲染筛选条，通过 `animateFloatAsState(if (isSelecting) 0.38f else 1f, Motion.standardTween(Motion.Medium))` 挂 `graphicsLayer { alpha = it }`，并配合 `pointerInput` / `enabled = !isSelecting` 禁用点击。

### 16.3 [P1] 多选复选框形态、对齐与多选底栏样式
- **原型规格**（`a-material.html:212-220, 377-382, 1292-1297`）：
  - 复选框 `.ck`：**`18×18px` 圆角方形（`border-radius: 4px; border: 2px solid var(--ink-3)`）**，顶部对齐（`align-self: flex-start; margin-top: 2px`），选中填充 `var(--primary)` + 12px 白色对勾。
  - 多选底栏 `.selbar`：`background: var(--bg-2); border-top: 1px solid var(--line); height: 60px + safe-area`，从 `translateY(100%) → 0`（`300ms --ease`，**无 fade**）；按钮文字 `11.5px / 500`，图标 `22px`。
  - 渠道多选底栏操作：`测速`、`分组`、`启用`、`禁用(danger)`；令牌多选底栏操作：`启用`、`禁用`、`删除(danger)`。
- **App 现状**（`SelectionBar.kt:88-169`，`ChannelsScreen.kt:252-275`，`TokensScreen.kt:248-262`）：
  - `SelectionCheckCircle` 为 **22dp 圆形**、边框 `1.5dp lineStrong`、垂直居中。
  - `SelectionActionBar` 背景为 `colors.bg`（原型 `bg-2`），且在有底部 `NavigationBar` 时叠在 `NavigationBar` 上方。
  - 渠道多选底栏为 `[启用, 禁用, 分组, 删除]`（缺批量测速），令牌多选底栏为 `[复制 Key, 删除]`（缺批量启用/禁用）。
- **Compose 实现建议**：
  - 将 `SelectionCheckCircle` 改为 `SelectionCheckbox`：`18.dp`、`RoundedCornerShape(4.dp)`、`2.dp` `colors.ink3` 边框、顶部对齐（`Alignment.Top` + `padding(top = 2.dp)`）。
  - `SelectionActionBar` 底色改为 `colors.bg2`，高度 `60.dp` + `navigationBarsPadding()`；若移除底部 `NavigationBar`（或进入多选时隐藏底部 `NavigationBar`），则多选底栏直接贴底滑入，消除双底栏堆叠。

---

## 17. 表单控件与模型重定向编辑器（`.map-*`）

参考截图：
- 原型：`/tmp/ui-audit/proto/10_channel_form.png`、`/tmp/ui-audit/proto/11_channel_form_mapping.png`、`/tmp/ui-audit/proto/16_token_form.png`
- App：`/tmp/ui-audit/app/10_channel_form.png`、`/tmp/ui-audit/app/11b_channel_form_mapping_row.png`、`/tmp/ui-audit/app/16_token_form.png`

### 17.1 [P0] 模型重定向视觉行 `.map-r` 外观与交互动效完全偏离
- **原型规格**（`a-material.html:481-501, 1609-1626, 2220-2238`）：
  - **无外层卡片容器**！直接放置在页面背景上（行间距 `gap: 16px`），每条为 3 列 Grid（`22px 1fr 36px; gap: 6px`）：
    - 上行：左侧+中间跨两列是**胶囊形描边输入框**（`height: 40px; border-radius: 20px; border: 1px solid var(--line-strong); bg: var(--bg)`），右侧是 `36×36px` 删除 `×` 按钮。
    - 下行：左列 `22px` 放缩进折线箭头 `subArrow`（18px, `--ink-3`），右侧跨两列是**胶囊形无边框填充选择按钮** `.map-to`（`height: 40px; border-radius: 20px; background: var(--bg-2); border: none` + 右侧下箭头），用「描边=可输入 vs 填充=点击选择」形成清晰视觉区分！
  - **三项标志性动效**：
    1. 新增一行：`mapIn`（`opacity: 0; translateY(-6px) → none`, `200ms --ease`）并自动聚焦请求模型输入框。
    2. 删除一行：先播放 `tagOut`（`opacity: 1→0; scale(1→0.85)`, `120ms --ease-in`），120ms 后再移除。
    3. 从目标模型选择弹层选完返回：**被更新的 `.map-to` 胶囊播放 `mapFlash`**（`background: var(--primary-soft) → var(--bg-2)`, `700ms --ease-io`），给出极其明确的高亮落点反馈！
  - 「可视化 ↔ JSON」切换：内容区播放 `.fi > *`（`swapIn`: `opacity: 0; translateY(4px) → none`, `200ms --ease`）。
  - 底部操作行：「`+ 添加映射`」为满宽左按钮（`flex: 1; height: 40px; border-radius: 20px; bg: var(--bg-2)`），右侧为「填入模板」链接。
- **App 现状**（`ui/channels/ModelMappingEditor.kt:115-323`）：
  - `MappingVisualRow` 把每条映射包在一个 `bg2` `14.dp` 圆角大卡片里，内部输入框和目标选择框都是 `bg` 底 + `1.dp line` 边框 + `10.dp` 矩形圆角——彻底抹平了原型「描边输入框 vs 填充胶囊选择钮」的视觉分层！
  - 新增行无 `mapIn`、删除行无 `tagOut`、选完目标模型返回**无 `primary-soft` 700ms 闪烁高亮**！
  - 「添加映射」按钮是内容宽度包裹（`height: 36.dp`）而非 `flex: 1` 40dp 按钮。
- **Compose 实现建议**：
  - 移除 `MappingVisualRow` 外层的 `bg2` 卡片；上行用 `40.dp` 高度 `RoundedCornerShape(20.dp)` 的自定义 `BasicTextField`（`1.dp lineStrong` 描边）；下行选择钮用 `40.dp` `RoundedCornerShape(20.dp)` 无边框 `colors.bg2` 填充。
  - 给 `MappingRow` 增删配 `AnimatedVisibility`（入场 `fadeIn + slideInVertically(-6.dp)`, 200ms；离场 `fadeOut + scaleOut(0.85f)`, 120ms）；记录 `flashedRowId`，选完目标模型后用 `Animatable(Color)` 从 `colors.primarySoft` 在 `700ms EaseStandard` 缓动回 `colors.bg2`。

### 17.2 [P1] 表单输入框、高级选项折叠与错误聚焦滚动
- **原型规格**（`a-material.html:421-434, 474-476, 1563-1572`）：
  - `.input`：`height: 48px; border-radius: 12px; border: 1px solid var(--line-strong); font-size: 16px`，聚焦时 `border-color: var(--primary); box-shadow: 0 0 0 1px var(--primary)`（平滑 `200ms --ease-io`）；多行 `textarea.input` 高 `84px`。
  - `.addrow`（添加模型行）：输入框为胶囊形 `height: 40px; border-radius: 20px; font-size: 14px`，右侧「添加」按钮 `height: 40px`。
  - 高级选项触发条 `.adv-t`：高度 `48px`，带**顶部 1px `var(--line)` 分隔线**，仅一行文字（无副标题），箭头旋转 `300ms --ease`；展开区域使用 `grid-template-rows: 0fr ↔ 1fr`（`300ms --ease`）。
  - 表单校验失败 `cfErr`：自动展开折叠中的高级选项、给对应字段加 `.bad` 红框、平滑滚入视口居中并聚焦，用户一输入即移除红框。
- **App 现状**（`FormControls.kt:213-282, 522-583`，`ChannelFormScreen.kt:468-495`，`TokenFormScreen.kt:352-357`）：
  - `OutlinedTextField` 默认最小高度为 `56.dp`（比原型 `48px` 高一截），导致表单拉长、一屏容纳字段减少。
  - `ChannelFormScreen` 添加模型输入框为 `56.dp` / `12.dp` 矩形框（非 `40.dp` / `20.dp` 胶囊）。
  - `CollapsibleSection` 缺少顶部 `HorizontalDivider(color = colors.line)`，箭头旋转用 `200ms`（原型 `300ms`），`TokenFormScreen` 还多加了副标题行。
  - 校验失败仅在底部或字段下标红，未自动展开折叠区并滚动聚焦到出错字段。
- **Compose 实现建议**：
  - 将 `AppTextField` 改为基于 `BasicTextField` 的自定义 `48.dp` 高度输入框（`RoundedCornerShape(12.dp)`，边框宽度 `1.dp ↔ 2.dp` 与颜色 `lineStrong ↔ primary` 用 `200ms EaseStandard` 动画），既精准对齐 48dp 又减少 M3 `OutlinedTextField` 冗余内部 padding。
  - 添加模型行使用 `40.dp` / `RoundedCornerShape(20.dp)` 胶囊框；`CollapsibleSection` 顶部补 `HorizontalDivider(colors.line)`、箭头旋转时长改 `Motion.Slow (300ms)`。

---

## 18. 目标模型选择弹层（`.mp-*` / `.sheet.tall`）

参考截图：
- 原型：`/tmp/ui-audit/proto/12_model_picker_sheet.png`
- App：`/tmp/ui-audit/app/12_model_picker_sheet.png`

### 18.1 [P1] 弹层高度不足、高亮样式与骨架屏形态差异
- **原型规格**（`a-material.html:509-524, 1628-1648`）：
  - `.sheet.tall` 固定高度 `calc(100% - 64px)`，几乎全屏展开，顶部搜索框 `.mp-s` 吸顶，列表区占满剩余高度。
  - 列表项 `.mp-r`：高 `44px; border-radius: 12px`，当前选中项仅文字变 `var(--primary); font-weight: 600` + 右侧对勾（**无浅绿底色**）；搜索命中高亮 `<mark>` 为**无背景色**、文字 `var(--primary); font-weight: 600`；「直接使用」行 `.mp-r.cu` 也无背景色，仅 `var(--primary)` 图标与文字。
  - 加载态骨架屏 `.mp-sk`：9 行单条文本骨架（高 `44px`，只有一条 `12px` 随机宽 38–82% 骨架条，无圆点和右侧栏），加载完成后列表整体播放 `.fi`（`swapIn`, `200ms`）。
- **App 现状**（`ui/channels/ModelMappingEditor.kt:327-530`）：
  - 弹层非固定高，列表限制 `heightIn(max = 360.dp)`，仅占半屏（见 `/tmp/ui-audit/app/12_model_picker_sheet.png`）。
  - 当前选中项和「直接使用」行都加了 `primarySoft` 背景块；搜索匹配高亮 `highlightMatch` 也加了 `primarySoft` 背景底色，视觉更重。
  - 加载态复用了双行带圆点的 `SkeletonList(count = 5)`，与单行模型列表结构不匹配。
- **Compose 实现建议**：
  - 使用 `AppBottomSheet(tall = true)` 让弹层占 `screenHeight - 64.dp`，`LazyColumn` 用 `Modifier.weight(1f)` 填满。
  - 选中行/自定义行去掉背景色，高亮 `<mark>` 仅设 `SpanStyle(color = colors.primary, fontWeight = FontWeight.SemiBold)`。
  - 加载态改用 9 行单条 `44.dp` 模型骨架屏，加载完成后用 `AnimatedContent` 轻浮入。

---

## 19. 自定义日期范围选择器（`.rp-*`）

参考截图：
- 原型：`/tmp/ui-audit/proto/19_logs_daterange_sheet.png`
- App：`/tmp/ui-audit/app/19_logs_daterange_sheet.png`

### 19.1 [P1] 起止卡片违背 `bg-2` 输入态语义、无月份滑动/点选反馈动效、色带边界未圆角封口
- **原型规格**（`a-material.html:537-571, 1697-1748`）：
  - **快捷范围行 `.rp-q`**：内嵌 `.fgrp`，具备**深色滑块滑动指示器**。
  - **起止卡片 `.rp-end`**（`grid-template-columns: 1fr 24px 1fr`）：
    - 未激活端：**透明背景、无边框**，日期文字为 muted `var(--ink-3)`（`16px/24px/600`），时间胶囊 `height: 32px; border-radius: 16px; background: var(--bg-3)`。
    - 激活端（正在编辑的一端）：**`background: var(--bg-2)`、无边框**（严格遵循「浅灰底 = 正在输入/编辑态」设计规范！），日期文字切换为 `var(--ink)`，时间胶囊升起为 `background: var(--raised); box-shadow: 0 1px 2px rgba(0,0,0,.06)`。所有颜色切换带 `200ms --ease-io`。
  - **日历网格与动画**：
    - 每格高 `42px`，内圆 `36×36px`，色带 `top: 3px; bottom: 3px`（高 `36px`）。
    - **行边界圆角封口**（`a-material.html:562-565`）：周一格（`7n+1`）的 `in`/`re` 左侧封圆角 `18px 0 0 18px; left: 3px`；周日格（`7n`）的 `in`/`rs` 右侧封圆角 `0 18px 18px 0; right: 3px`；**起点落在周日或终点落在周一时隐藏色带**（不留断头色块）。
    - **月份切换动画**：向后切月 `.rp-grid.fr`（`opacity: 0; translateX(32px) → none`）、向前切月 `.rp-grid.fl`（`translateX(-32px) → none`），`300ms --ease`。
    - **点击日期回弹动效**：刚点中的日期 `.dc.hit > span` 播放 `dcHit`（`scale(0.8 → 1)`, `200ms --ease`）。
    - 底部摘要左对齐（`12px var(--ink-3)`），按钮高 `40px`。
- **App 现状**（`ui/components/DateRangePickerSheet.kt`（原 `ui/logs/`，行号为迁移前））：
  - 快捷范围是独立 `AppFilterChip`，无滑动深色指示器。
  - `RangeEndpointCard` 未激活端有 `bg2` 底 + `1dp line` 边框；激活端用 `primarySoft(0.55f)` + `1.5dp primary` 绿框（颜色体系混用），时间胶囊为 `6dp` 方角且绿字。
  - 日历切月零动画、点击日期零缩放反馈、周一/周日行边界为直角、起点在周日或终点在周一时露出半格断头色带。
  - 摘要居中显示（`ink2`），底部按钮为 `48dp`。
- **Compose 实现建议**：
  - 快捷范围改用 `FilterPillGroup`。
  - `RangeEndpointCard` 去掉所有边框：背景 `animateColorAsState(if (active) colors.bg2 else Color.Transparent, Motion.standardTween(Motion.Medium))`，日期文字 `ink ↔ ink3`，时间按钮改为 `height(32.dp)` `RoundedCornerShape(16.dp)`、`bg3 ↔ raised`（激活加 `1.dp` shadow）。
  - 月份切换用 `AnimatedContent(targetState = shownMonth)`：`slideInHorizontally(Motion.moveTween(Motion.Slow)) { dir * 32.dp.roundToPx() } + fadeIn(Motion.enterTween(Motion.Slow))` 配反向淡出。
  - 点击日期记录 `lastHitDate` 并用 `Animatable(0.8f).animateTo(1f, Motion.enterTween(Motion.Medium))` 驱动 `graphicsLayer { scaleX; scaleY }`。
  - 色带绘制中对 `c == 0`（周一）和 `c == 6`（周日）分别应用左侧/右侧 `18.dp` 胶囊圆角与 `3.dp` 内缩，且当 `(isStart && c == 6)` 或 `(isEnd && c == 0)` 时不绘制半格色带。

---

## 20. 图表（近 7 天柱状图与模型消耗堆叠条）

参考截图：
- 原型：`/tmp/ui-audit/proto/01_home_top.png`、`/tmp/ui-audit/proto/26_dark_home.png`
- App：`/tmp/ui-audit/app/01_home_top.png`、`/tmp/ui-audit/app/26_dark_home.png`

### 20.1 [P1] 柱状图配色、选中值颜色、指标标签与堆叠条圆角差异
- **原型规格**（`a-material.html:299-316, 1160-1191`）：
  - 柱状图高度 `150px`，左留白 `padL = 34px`，柱宽 `min(24px, slot * 0.5)`，顶部圆角 `4px`。
  - 未选中柱子填充：`color-mix(in srgb, var(--primary) 28%, var(--bg-2))`（浅色实测约为柔和灰青色 `#ACCBC6`，深色约为 `#37534E`，不透明实色混合）。
  - 柱顶选中数值标签 `.vlabel`：`11.5px; font-weight: 600; fill: var(--ink)`（**墨黑色/浅灰白，不是主色绿色**）。
  - 指标分段按钮文案：`消耗 / Tokens / 请求`。
  - 堆叠占比条 `.stack`：每段独立圆角 `border-radius: 2px`，首段 `4px 2px 2px 4px`，末段 `2px 4px 4px 2px`（**不是整条裁切 5dp 圆角**）；图例色点为 **`8×8px` 圆角方块（`border-radius: 2px`）**而非圆形！图例行高 `30px`，模型名用正文无衬线字（非等宽），右侧百分比固定宽 `36px`、金额固定宽 `62px` 垂直严格对齐。
- **App 现状**（`ui/home/HomeScreen.kt:371, 479-632, 673-734`）：
  - 柱状图高 `164.dp`、`padLeft = 40.dp`、`barW = min(26.dp, slot*0.52)`；未选中柱用 `colors.primary.copy(alpha = 0.22f / 0.28f)`（与 `bg` 混合，略淡）；柱顶数值标签用 `colors.primary` 绿字（原型 `var(--ink)`）；指标标签写为 `消耗 / Token / 请求数`。
  - 堆叠条用外层 `clip(RoundedCornerShape(5.dp))`，各段内部无 2dp 圆角；图例色点是 `CircleShape`（原型 `2.dp` 圆角小方块）；图例模型名用了 `MonoTextStyle`，且百分比与金额无固定列宽导致多行时不齐。
  - 柱状图切换指标或点选日期时，柱高和选中高亮为硬重绘（可在不违背原型的前提下给柱高加 200ms 过渡，或至少对齐配色/尺寸）。
- **Compose 实现建议**：
  - 未选中柱色改用 `androidx.compose.ui.graphics.lerp(colors.bg2, colors.primary, 0.28f)` 精确还原 CSS `color-mix`。
  - 柱顶数值 `valPaint.color = colors.ink.toArgb()`；高度 `150.dp`、`padLeft = 34.dp`；指标文案改为 `消耗 / Tokens / 请求`。
  - 堆叠条各段按首/中/末分别设 `RoundedCornerShape(4.dp, 2.dp, 2.dp, 4.dp)` / `2.dp` / `RoundedCornerShape(2.dp, 4.dp, 4.dp, 2.dp)`；图例色块改 `RoundedCornerShape(2.dp)`；右侧百分比与金额分别设 `widthIn(min = 36.dp)` 与 `widthIn(min = 64.dp)` 右对齐。

---

## 21. 深色模式与主题切换

参考截图：
- 原型：`/tmp/ui-audit/proto/26_dark_home.png`、`/tmp/ui-audit/proto/27_dark_channels_compact.png`、`/tmp/ui-audit/proto/28_dark_drawer.png`
- App：`/tmp/ui-audit/app/26_dark_home.png`、`/tmp/ui-audit/app/27_dark_tokens_compact.png`

### 21.1 [P2] 色彩 Token 整体高度一致，但深色阴影与悬浮玻璃尚未落地
- **原型规格**（`a-material.html:34-49`）：
  - 所有 33 个浅色/深色色彩 Token 已定义。深色 `--shadow: 0 2px 6px rgba(0,0,0,.5), 0 8px 24px rgba(0,0,0,.4)`，深色毛玻璃 `--glass: rgba(30,37,35,.58)` / `--glass-line: rgba(225,230,228,.10)`。
- **App 现状**（`ui/theme/Color.kt:47-119`，`ui/theme/Theme.kt:27-54`）：
  - 经逐项比对，`LightAppColors` 与 `DarkAppColors` 的全部十六进制色值与原型 `:root` / `[data-theme="dark"]` **100% 精确一致**，状态栏与导航栏图标浅深自适应（`isAppearanceLightStatusBars = !darkTheme`）正确。
  - 仅在两处存在视觉差异：① 深色 compact 悬浮毛玻璃按钮未实现（见 2.3）；② `SegmentedControl` 在深色下 `pillShadow` 使用固定 `0.10f` 黑色阴影，在深色 `bg2(#181E1D)` 上几乎不可见，建议深色提升至 `0.35f`。

---

## 22. 各页面静态版式与信息架构差异

### 22.1 [P1] 概览页（`HomeScreen`）
参考截图：`/tmp/ui-audit/proto/01_home_top.png` vs `/tmp/ui-audit/app/01_home_top.png`
- **顶栏操作缺失**：原型右上角有公告铃铛图标按钮（`ic('bell')`，点击弹站点公告 sheet，`a-material.html:899, 1904`）；App `HomeScreen.kt:117` 无任何顶栏操作按钮。
- **多余分割线与卡片**：原型概览全页**无一条分割线**，仅靠 `.block { margin-top: 40px }` 留白区分三大区块（今日消耗 / 近 7 天 / 今日模型消耗）；App 在区块间插入 3 条 `HorizontalDivider`（`HomeScreen.kt:144, 162, 179`），把页面割裂成传统表单块。
- **余额胶囊位置与额外渠道健康区块**：原型把余额放在抽屉头部与「我的」页，概览页首屏**无右上角余额胶囊**，也**无底部「渠道健康」三卡片区块**（App 在 `HomeScreen.kt:258-271` 增加了余额胶囊，在 `HomeScreen.kt:176-231` 增加了渠道健康区块）。若保留这些实用扩展，建议保持无分割线留白节奏并评估是否去除冗余余额胶囊。
- **KPI 细项差异**：原型 `.kpis b` 字号 `17px`、成功率文字保持 `var(--ink)` 墨黑色、`meta-line` 含「平均耗时 1.24s」；App `KpiStatCell` 字号 `19.sp`、成功率按阈值变绿/黄/红（`HomeScreen.kt:314-319`）、缺平均耗时（视后端字段可用性决定）。

### 22.2 [P0] 渠道列表页（`ChannelsScreen`）
参考截图：`/tmp/ui-audit/proto/03_channels_top.png` vs `/tmp/ui-audit/app/03_channels_top.png`
- **行右侧布局彻底改变**：
  - 原型（`a-material.html:1212-1220`）：极简三列 —— `8px` 状态圆点 + `名称 #ID / 仅渠道类型(或报错原因)` + **右侧纯文本延迟**（`718ms` / `失败` / `未测速` / `14px` 旋转圈）。
  - App（`ChannelsScreen.kt:493-656`）：右侧塞入了带底色的「`⚡ 测速`」胶囊按钮 + 一个「`CompactSwitch` 内联开关」，并且副标题把 `type · group · statusTag` 全部拼进去（错误时甚至出现 3 行文字），导致每行高度膨胀、视觉噪音大增，也失去了原型的呼吸感。
- **状态筛选 Tab 数量不同**：原型是 3 项（`全部 / 启用 / 已禁用`），App 是 4 项（`全部 / 启用 / 手动禁用 / 自动禁用`）。
- **排序与筛选弹层缺项**：App `ChannelSortFilterSheet`（`ChannelsScreen.kt:660-751`）缺少原型的「测速全部启用渠道」和「管理分组」快捷操作；且点击排序项不是像原型那样即时应用并关闭弹层，而是需要再点「完成」。

### 22.3 [P0] 令牌列表页（`TokensScreen`）
参考截图：`/tmp/ui-audit/proto/13_tokens_top.png` vs `/tmp/ui-audit/app/13_tokens_top.png`
- **行布局彻底改变**：
  - 原型（`a-material.html:1231-1238`）：左 `8px` 圆点 + 中间仅两行（`名称` + `有效期/状态`）+ 右侧（`剩余额度` 或 `无限`，下方是 `56×3px` 迷你进度条 `.mini`，普通用 `--ink-3` 灰条、警告用 `--warn`、耗尽用 `--crit`）。
  - App（`TokensScreen.kt:401-590`）：中间堆了 **4 层**（名称 + 剩/已用文字 + `72%` 宽的绿色进度条 + 有效期·分组），右侧又塞了「`复制`」胶囊按钮 +「`CompactSwitch` 开关」，行高从原型 64px 膨胀至 ~88–96dp，视觉密度过高！
- **状态筛选 Tab 与排序图标不同**：原型是 `全部 / 可用 / 需注意 / 已停用`（右上角图标 `tune`）；App 是 `全部 / 启用 / 禁用 / 过期 / 耗尽`（右上角图标 `Sort`）。

### 22.4 [P1] 日志列表页（`LogsScreen`）
参考截图：`/tmp/ui-audit/proto/17_logs_top.png` vs `/tmp/ui-audit/app/17_logs_top.png`
- **顶部统计条卡片化**：原型 `.summary`（`a-material.html:240-241, 1255`）是单行无底色文本 `600 条 · 消耗 $81.74 · 错误 45`；App `LogStatSummaryBar`（`LogsScreen.kt:463-496`）做成了 `bg2` 圆角卡片四列（匹配 / 消耗 / RPM / TPM）。
- **日志行细节差异**：
  - 原型（`a-material.html:167-171, 1259-1266`）：正常消费行**无绿点**（仅错误行显示红点 `.dot.crit`，正常行 `.dot` 透明占位保持左对齐！），模型名 `17px / 24px` 非等宽，副行仅显示图标化 `↓28K ↑722 ⏱606`（12px SVG 图标），无「流式」绿色标签。
  - App（`LogsScreen.kt:569-716`）：每条消费行都画实心绿点、加了绿底「流式」标签、模型名 `14.sp` 等宽体、副行把 `tokenName · ↓xx ↑xx · 缓存 · 耗时` 用文本符号拼成一长串。
- **筛选日志弹层**：原型底部操作为「导出 + 查看结果」，App 为「重置 + 查看结果」（且多了文本框与管理员用户名筛选，属于对接真实接口的功能增强）。

### 22.5 [P1] 我的页（`MeScreen`）
参考截图：`/tmp/ui-audit/proto/22_me_top.png` vs `/tmp/ui-audit/app/22_me_top.png`
- **顶栏右上角设置入口缺失**：原型右上角有应用设置齿轮钮 `ic('settings')`（进入「应用设置」页：`通知 / 安全 / 桌面小组件 / 清除缓存 / 版本`）；App `MeScreen.kt:143` 顶栏无操作按钮，改为在列表底部放「关于」行。
- **钱包区卡片化与按钮形态**：
  - 原型（`a-material.html:324-331, 1275-1279`）：**无卡片背景**，平铺在页面上；下方操作按钮「兑换码」「每日签到」为**内容宽度胶囊**（`height: 36px; border-radius: 18px; background: var(--bg-2)`）。
  - App（`MeScreen.kt:218-277`）：整块包在 `bg2` `18.dp` 卡片内，两个按钮 `weight(1f)` 撑满宽、`height: 38.dp`、`RoundedCornerShape(12.dp)` 矩形圆角、`bg` 白底（签到后变绿底）。
- **菜单分组顶部间距**：原型 `.grp-t` 为 `margin: 36px 4px 4px`（大留白呼吸感），App `SectionLabel` 仅 `topPadding = 18.dp`。

### 22.6 [P1] 详情页统一卡片化偏差（`ChannelDetail` / `TokenDetail` / `LogDetail` / `UserDetail`）
参考截图：
- `/tmp/ui-audit/proto/09_channel_detail.png` vs `/tmp/ui-audit/app/09_channel_detail.png`
- `/tmp/ui-audit/proto/15_token_detail.png` vs `/tmp/ui-audit/app/15_token_detail.png`
- `/tmp/ui-audit/proto/21_log_detail.png` vs `/tmp/ui-audit/app/21_log_detail.png`
- **原型规格**（`a-material.html:398-419`）：
  - 所有详情页遵循同一套**无卡片、无分割线**极简排版：
    - 头部 `.d-head`（`padding: 8px 4px 24px`）+ 双按钮行 `.btns`（`height: 40px; border-radius: 20px; gap: 8px; margin-bottom: 28px`）
    - 键值列表 `.dl`（`margin: 0 4px 28px; min-height: 40px`，左 key 用 `--ink-3` `14.5px`，右 value 用 `--ink` `font-weight: 500`，**无底色、无分割线**）
    - 模型重定向展示 `.map-v` 与底部菜单 `.menu` 也均**无卡片背景**。
- **App 现状**：
  - `DetailKeyValueList`（`ListRow.kt:409-447`，用于令牌详情、日志详情）和 `UserDetailScreen.kt:204-239` 全部包进 `bg2` `16.dp` 圆角卡片 + 行间 `HorizontalDivider`。
  - `ChannelDetailScreen.kt:350-444` 虽无卡片底色，但每行间画了 `HorizontalDivider(showDivider = true)`，按钮高度为 `44.dp`（原型 `40px`），重定向列表包进了 `bg2` 卡片且右侧目标模型用了 `colors.primary`（原型为 `ink-2 → ink`）。
  - `TokenDetailScreen.kt:389-488` 连「模型限制 / IP 白名单」和底部菜单 4 项都各自套了 `bg2` 卡片，且重复放了「编辑令牌」入口（顶栏已有编辑按钮）。
- **Compose 实现建议**：
  - 重构 `DetailKeyValueList`：移除 `bg2` 背景与行间 `HorizontalDivider`，行高 `40.dp`，左标签色 `colors.ink3`、右值 `14.5.sp / FontWeight.Medium / colors.ink`，区块间用 `28.dp` 垂直留白分隔；详情操作按钮高度统一为 `40.dp / RoundedCornerShape(20.dp)`；底部菜单直接裸排于 `colors.bg` 上。

### 22.7 [P2] 管理员二级页面版式差异（用户 / 兑换码 / 分组 / 模型定价 / 系统设置 / 账户安全）
- **`UsersScreen`（`ui/admin/users/UsersScreen.kt:134-187`）**：原型使用固定 `CompactTopBar` + 页内常驻 `.psearch` 搜索框（无筛选芯片、无新建用户 FAB）；App 改成了 `LargeTopAppBar` + 折叠搜索 + 状态/角色/分组筛选条 + FAB。建议按需保留实用管理筛选功能，但顶栏统一对齐原型浮层紧凑风格。
- **`RedemptionsScreen`（`ui/admin/codes/RedemptionsScreen.kt:180-235`）**：原型用 `CompactTopBar` + 底部粘性主按钮「批量生成」（`foot`），生成结果推入带绿色勾选圆徽的全屏成功页；App 改用 `LargeTopAppBar` + 右下 FAB + 底部弹层展示生成结果。
- **`GroupsScreen`（`ui/admin/groups/GroupsScreen.kt:106-188`）**：原型无状态圆点（`.dot` 透明占位）、顶部提示为无底色 `hint` 文字、底部粘性主按钮「新建分组」；App 给提示加了 `bg2` 卡片+图标、每行加了绿/灰圆点、底部按钮改成右下 FAB。
- **`ModelPricingScreen`（`ui/admin/pricing/ModelPricingScreen.kt:168-182`）**：原型按厂商分组（Anthropic / OpenAI / Google / DeepSeek / 国内厂商）展示 `.sh` 分组头，模型名用等宽字体 `14.5px`；App 仅分「未设置 / 已配置」两大段且模型名未用等宽体。
- **`AccountSecurityScreen`（`ui/me/security/AccountSecurityScreen.kt:111-367`）**：原型是 4 项极简菜单行（两步验证 / Passkey / 登录设备 / 修改密码），点击「登录设备」再 push 二级页；App 直接把 2FA 信息卡片 + 会话列表卡片平铺在单页内（考虑到真实 API 仅暴露 2FA 状态和会话管理，属于合理的真机接口裁剪，可去掉多余 `bg2` 卡片改为扁平列表以统一视觉语言）。

---

## 23. Web 专属机制与原生 Android 适配建议（不照搬项）

以下原型特征属于 Web/HTML 演示产物或浏览器限制，**不应机械照搬**，建议按原生 Android 规范适配：

1. **原型 `.wallet .top` CSS 选择器冲突 Bug（切勿照搬）**
   - 原型 `a-material.html:176` 定义 `.top { position: absolute; top: 0; ... }` 本意针对 `#top` 顶栏，却意外命中了「我的」页内 `a-material.html:325, 1276` 的 `<div class="top">`（钱包余额行），导致 `/tmp/ui-audit/proto/22_me_top.png` 中余额行错位覆盖在顶部标题栏上。Android 实现时钱包行应正常位于头像下方流式排布。
2. **自定义状态栏 / 手势条 DOM（`.statusbar` / `.gesture` / `body.framed`）**
   - 仅用于 iframe 展示框；Android 保持 `enableEdgeToEdge()` + `WindowInsets.statusBars` / `WindowInsets.navigationBars` 即可。
3. **三套加载动画切换器（`loader=skeleton|progress|morph`）**
   - 原型中 `progress`（顶部细条+三波浪点）和 `morph`（72 顶点多边形 clip-path 变形）是供设计评审挑选的对比方案，最终默认且定稿的是 `skeleton`（骨架屏）。App 只需精雕骨架屏（含首屏、翻页 3 行骨架、18ms 错峰淡入），无需做三套切换。
4. **左边缘滑动呼出抽屉与 Android 系统返回手势冲突**
   - 原型在全屏幕监听 `pointerdown` 右滑拉出抽屉（`a-material.html:849`）。Android 10+ 左右边缘 24dp 为系统 Predictive Back 返回热区，应让系统保留屏幕边缘返回，同时在主页面内容区内部（排除横向滚动的筛选条和图表）监听右滑打开抽屉，并正确处理 `BackHandler` 优先关闭抽屉 / `fexp` / 搜索框 / 多选态（对应原型 `a-material.html:2340` 的 Escape 优先级链：`fexp → sheet → drawer → page → sel → search`）。
5. **Android 12 以下（API 26–30）实时毛玻璃降级**
   - `minSdk = 26`，原生 `RenderEffect.createBlurEffect` 仅支持 API 31+。使用 **Haze** 库时，API 31+ 启用真 `blur(16.dp)` + `glass` 叠加，API 26–30 自动降级为稍高不透明度的半透明填充（如 `bg.copy(alpha = 0.88f)` + `0.5.dp glassLine` 描边 + 阴影），确保低版本可读且无掉帧。
6. **原生 `<input type="time">` 弹窗（日期范围选择器）**
   - 原型依赖浏览器原生时间输入控件；Android 保留现有的点击胶囊弹出 M3 `TimePicker`（或紧凑滚轮/输入框），仅将触发胶囊的外观改为原型的无边框圆角胶囊样式即可。
7. **真实后端数据与演示 Mock 的功能差异**
   - 如登录分步验证（Turnstile 检测、RSA-OAEP 加密、安全验证弹层 `SecurityVerifySheet`）、日志的 `Request ID` 复制、按次计费模式、普通管理员只读分组等，均是真实 New-API 接口所需的合理增强，保留功能同时将其容器样式对齐原型无卡片极简风格即可。

---

## 24. 按优先级汇总索引

| 优先级 | 编号与项目 | 关键源码位置 |
| --- | --- | --- |
| **P0** | 2.1 单行浮层顶栏（去 `LargeTopAppBar`） | `ui/components/TopBar.kt:33-90` |
| **P0** | 2.2 上滑收起滞回触发与标题/筛选条淡出上移动效 | `TopBar.kt`, `Channels/Tokens/LogsScreen.kt` |
| **P0** | 2.3 上滑后顶栏按钮变身悬浮毛玻璃圆钮（Haze） | `TopBar.kt`, `ui/theme/Color.kt:79,116` |
| **P0** | 3.1 搜索框顶栏内水平推窗揭示动画（文字静止） | `ui/components/SearchField.kt:113-135` |
| **P0** | 4.1 `fexp` 展开筛选编排动效（宽度/字/箭头/错峰/停留） | `ChannelsScreen.kt:438`, `LogsScreen.kt:369` |
| **P0** | 9.1 导航架构对齐（左侧抽屉 vs 底部导航栏） | `ui/nav/AppNavHost.kt:285-336` |
| **P0** | 10.1 二级页面全宽推入 + `-24%` 底层视差动效 | `ui/nav/AppNavHost.kt:132-150` |
| **P0** | 16.1 多选顶栏 `primary-soft` 浅绿底色 | `ui/components/SelectionBar.kt:43-78` |
| **P0** | 16.2 多选态保留筛选条并淡化至 0.38（消除列表跳动） | `Channels/Tokens/RedemptionsScreen.kt` |
| **P0** | 17.1 模型重定向无卡片两行胶囊布局 + `mapIn`/`tagOut`/`mapFlash` | `ui/channels/ModelMappingEditor.kt:115-323` |
| **P0** | 22.2 渠道列表行回归极简延迟展示（去行内测速胶囊与开关） | `ChannelsScreen.kt:493-656` |
| **P0** | 22.3 令牌列表行回归极简额度+右侧迷你进度条（去行内按钮与开关） | `TokensScreen.kt:401-590` |
| **P1** | 2.4, 4.2, 5.1, 6.1, 7.1, 8.1, 11.1, 12.1, 13.1, 14.1, 15.1, 16.3, 17.2, 18.1, 19.1, 20.1, 22.1, 22.4, 22.5, 22.6 | 见各节正文（共 20 项） |
| **P2** | 3.2, 5.2, 7.2, 11.2, 15.2, 21.1, 22.7 | 见各节正文（共 7 项） |


