# 架构与代码规范

New-API 安卓管理客户端。界面实现位于 `app/java/com/new-api/ops/ui/`，接口约定见 `docs/api.md`。

## 技术栈

- Kotlin + Jetpack Compose（Material 3），单 Activity。
- 网络：OkHttp + kotlinx.serialization，自己包一层很薄的 `ApiClient`，不用 Retrofit。
- 导航：navigation-compose + 左侧滑出抽屉导航（`NavigationDrawer.kt`）。
- 状态：每个页面一个 `ViewModel`，对外暴露 `StateFlow<XxxState>`；界面用 `collectAsStateWithLifecycle()` 读取。
- 本地存储：`SharedPreferences` 的 `sites_json` 只存站点元数据。每个站点的凭证与用户资料由 Android Keystore 托管的 AES-GCM 密钥单独加密。升级时自动迁移旧记录，解密失败时保留站点并提示重新登录。主题、渠道排序等纯 UI 偏好由 `UiPreferences` 管理。
- 不引入依赖注入框架：`App`（Application）持有应用级的 `AppContainer`；`AppNavHost.kt` 中的 `ShellStoreHolder` 按 `siteId:sessionVersion` 为每个站点外壳创建独立的 `ViewModelStoreOwner` 和 `SiteSession`，显式传入各页面 `ViewModel` 的 `factory`。

## 目录

```
app/java/com/new-api/ops/
  App.kt                 Application + AppContainer（仅应用级依赖：HTTP、SiteStore、UiPreferences、公开状态缓存）
  SiteSession.kt         站点级会话：SiteApis、跨页一次性请求、revision 与角标刷新通知
  MainActivity.kt
  data/
    ApiClient.kt         请求构造、鉴权头与会话刷新
    ApiResponse.kt       响应读取、信封解析、错误类型与路由缺失判定
    SiteStore.kt         站点列表、当前站点、凭证与 sessionVersion
    SiteSessionCipher.kt 站点会话加解密与站点地址、登录代次校验
    preferences/         ThemeMode.kt、ThemeColor.kt、UiPreferences.kt
    model/               接口数据类，一个领域一个文件：Channel.kt、Token.kt、Log.kt、User.kt …
    XxxApi.kt            一个领域一个文件，只放 suspend 函数，例如 ChannelApi.kt
  ui/
    theme/               Color.kt、Type.kt、UiTextStyles.kt、Motion.kt、Theme.kt
    common/              PagingState.kt、UiMessage.kt、StatusLevel.kt、SheetSubmitState.kt、SecurityVerification.kt、TimeRange.kt（日志 / 概览共用的时间范围预设）
    state/               纯逻辑状态原语：paging/PageSession.kt、Selection.kt、ReadGeneration.kt
    components/          跨页面复用的 UI 组件（GlassSurface、FloatingTopBar、FloatingFilters、SubPageScaffold、Buttons、ExpandableFilterStrip、TimeRangeStrip、DateRangePickerSheet、FieldReveal …）
    nav/                 AppNavHost 持有站点外壳与 ShellStoreHolder，MainTabsShell 协调抽屉与标签，DrawerBadgesViewModel 合并角标刷新并分页去重计数，ShellRoutes 按功能注册路由，SubScreen 定义子页转场
    home/                概览页、图表、公告弹层、时间窗解析（UsageWindow）及聚合纯函数
    channels/            渠道列表、详情、表单、模型映射编辑及统一投影提交/测速/批量编辑协调器；表单的扩展选项由 ChannelSettingSpecs.kt 的声明式字段规格表驱动，ChannelSettingsCodec.kt 负责 `setting` / `settings` 编解码与请求构造
    tokens/              令牌列表、详情、表单、创建结果页
    logs/                LogsViewModel 管筛选，LogPageQuery 解析查询并取统计，LogPages 统一提交分页和投影，AuditLogLoader 协调实际范围，AuditActions 按领域解释动作
    settings/            应用设置、主题选择、站点管理、偏好与关于页
    me/                  个人页、站点切换、弹层及 me/security/（账号安全）
    admin/               管理员页：codes/、groups/、pricing/、system/、users/
    login/               连接站点、账号密码与两步验证
  util/                  Format.kt、QuotaConversion.kt、Clipboard.kt、Coroutines.kt、SiteUrl.kt
```

一个页面一个文件夹，通常是 `XxxScreen.kt` + `XxxViewModel.kt`。页面或组件太长时在同一包内拆出 `XxxRow.kt`、`XxxSheets.kt` 等文件，不要预先拆。允许为单一复杂职责提纯函数（如 `ChannelRowPresenter`、`LogQueryResolver`、`NoticeParser`、`UsageAggregator`）或独立协调器（如 `ChannelTestRunner`、`ChannelBatchEditor`、`SecurityVerifier`），普通 CRUD 继续用薄 API。

## 状态与写入不变量

除「每个页面一个 ViewModel」外，所有跨协程、跨页面和动画状态都必须满足以下五条可检查的不变量：

1. **一个状态只有一个写入方**：避免多源互相踩踏（例如顶栏展开/收起模式只由 `TopBarGestureState` 响应纵向拖动写入；抽屉角标只由外壳中的 `DrawerBadgesViewModel` 统计，监听渠道/令牌 revision、手动刷新与前台恢复，随外壳的 `ViewModelStore` 销毁取消；弹层草稿、提交状态与错误由对应的 ViewModel 管理）。
2. **会话结果必须匹配登录代次**：请求上下文与会话清理绑定 `siteId` 与 `sessionVersion`（登录流程绑定尝试代次）；旧代次响应不得覆盖当前会话或把用户带回已退出的流程。`ShellStoreHolder` 按 `siteId:sessionVersion` 隔离 `SiteSession` 与 `ViewModelStore`，切站或登出后旧外壳随动画结束销毁，跨页筛选与高亮随会话释放。
3. **追加只用首屏查询**：列表分页通过 `PageSession` 将已提交查询（含时间窗）、原始游标、结果和阶段封装在同一快照内；加载下一页只能使用当前展示首屏的那次查询，首屏失败或切换查询时禁止沿用旧游标追加。
4. **服务端修改后旧读不能回填**：详情页与设置页使用 `ReadGeneration`（或读代次）追踪整对象拉取；发起新读、开始写操作和完成写操作时作废旧读，防止在途的慢 GET 覆盖刚提交的业务修改。定价页通过当前会话的 `SiteApis` 读取和保存配置。保存与部分保存后的权威重读共用同步闸门，恢复读结束后才允许重试。
5. **投影必须匹配当前输入版本**：在后台线程计算的展示投影（如令牌的筛选/排序投影、日志按站点币种生成的分段）提交前必须核对完整输入版本，过期结果直接丢弃或按最新输入重算。渠道列表的原始数据、测速中集合、会话测速结果和行投影统一经 `commitProjection` 提交；保留未变行的实例复用。

审计日志分别记录请求偏好与已展示范围。`AuditLogLoader` 随主列表返回实际 All/Self 范围，辅助失败计数使用同一范围；首屏成功时才同步权限提示和可用筛选项，刷新失败保留旧范围。追加页范围必须与首屏一致，发生降级时丢弃追加并重新加载首屏。

渠道搜索只在首屏关键词无结果时尝试模型匹配，后续页与启用、禁用计数沿用首屏确定的匹配字段。普通日志按 Request ID 查询时，首屏和追加页都在分页结束且条数与服务端总数一致后汇总非错误记录的消耗。「全部」下的错误数也在此时统计。

选项接口每次只写一张表。定价切换先写目标价格或补齐倍率，再移除原配置。签到奖励下限超过旧上限时先写上限。删除分组先撤下用户可选项，再删除倍率。中途失败时回读实际配置，重试仅写差异。分组管理页新建分组已写入倍率时，保留草稿并按编辑流程重试。回读失败时可在弹层内重新加载配置，取得完整配置后再保存。Root 取得完整配置后可删除仅剩用户可选项的分组，始终保护 default。

批量生成兑换码时，服务端可能在 `success:false` 的 `data` 中返回部分已生成的码。结果页保留这些码供复制，并提示核对实际数量。没有有效结果时，弹层保留草稿并显示错误。

## 焦点、键盘与交互状态

- **状态只管布局与可见性；焦点与键盘只响应显式的用户事件，并且在目标节点实际完成组合 / 布局之后才执行。** 不要用「某个状态为真」在进入组合时推导出聚焦或弹键盘（从详情返回、旋转屏幕、进程恢复都会重新进入组合），也不要用毫秒延时去猜组合时机。
- 搜索框（`MorphingSearchBox`）只在用户点搜索图标的那一刻聚焦；切换页面只收键盘，不关闭搜索、不清空关键词。
- 点空白处收起输入法：没有任何控件接走的一次轻点（拖动、长按、多指不算）让焦点离开输入框、键盘收起，属于显式用户事件。只在窗口内容根上挂 `Modifier.dismissKeyboardOnBlankTap()`（`MainActivity` 一处、`AppBottomSheet` 一处），页面不要自己再写；它从不消费事件，按钮、胶囊、列表行、另一个输入框照常一次点中。
- 输入框聚焦（含键盘已开时焦点换到另一个输入框）后，标签 + 输入框 + 下方提示 / 错误整组停在键盘与吸底按钮栏上方：`FormTextField`、`SearchField` 默认如此，自己拼的输入组合在组外层加 `Modifier.keepInViewWhileEditing()`。整组比可见区域还高时以光标为准，不追整组；只在聚焦、键盘高度和组高度变化时请求，不跟着每个字符滚动。
- 表单校验失败后的「展开分组 → 滚动 → 聚焦」统一用 `ui/components/FieldReveal.kt`（`RevealTarget` + `RevealOnValidationFailure`）：页面只改展开状态，等目标挂载并完成入场后再滚动聚焦。
- 可展开筛选条的展开、选中后停留再收起、返回键收起由组件自带的 `ExpandableStripState` 负责，页面不手写协程和 `BackHandler`。
- **触摸所见即所得**：任何时刻（含进出场、展开、回弹动画进行中），手指落在看得见的列表、按钮、输入框上就由它响应；容器自己的拖动只在位移超过触控阈值后接管（不 `startDragImmediately`），动画用视觉停稳即结束的 tween，不留「看着停了、状态还没落定」的长尾；命中区域靠真实布局摆放或带 `clip` 的图层跟着视觉走；遮罩的「点空白关闭」用 `Modifier.onBlankTap`（滑动不算点击）。
- 底部弹层统一用 `AppBottomSheet`，内部是 `Dialog` 窗口 + `AppSheetController`（位移的唯一写入方），不用 M3 `ModalBottomSheet`：后者把位移固定成带亚像素长尾的弹簧，长尾里按下会被弹层拖拽抢走、在列表上一滑会把弹层当场关掉，半屏时列表上滑也必然先展开弹层，这些都写死在 M3 内部。`onDismissRequest` 只在收起动画正常跑完时调用；可展开弹层的展开入口只有拖顶部栏和挂了 `expandSheetOnFocus()` 的搜索框。
- 异步表单的打开状态、草稿、提交状态和错误由当前站点的 ViewModel 持有。个人页的兑换码草稿只保留在内存中。提交期间给 `AppBottomSheet` 传入 `dismissEnabled = false`，由控制器阻止返回、遮罩和下拉收起弹层。失败后保留输入供重试。使用 `SheetSubmitState` 的表单由 `SubmitStateEffect` 对照打开时的成功序号收起，旋转重建时沿用该序号。
- 纯菜单和确认弹层的显隐用 `rememberSaveable`。
- 二次验证是服务端的要求而不是客户端的前置条件：`SecurityVerifier` 先预检，服务端没有该项验证（路由不存在或不认识该范围）时直接回调宿主执行原操作，并在 `SiteSession` 按会话记住路由缺失。

## 渠道表单的写入规则

渠道优先级按可空 Long 读写。编辑时保留未修改的 `model_mapping` 原文，无法解析时显示原始 JSON 并提示。可视化和 JSON 模式在切换与保存前校验模型名和重复映射，明确清空才覆盖已有映射。Vertex AI 服务账号预览使用完整对象，多账号数组使用第一个对象。

编辑保存不得改变用户没有碰过的服务端数据：`setting` / `settings` 以原始 JSON 对象为底，只覆盖当前类型适用且由本客户端管理的键，未知键与当前类型不展示的键保留原值；受管键都没变时原字符串逐字节带回。新增一个受管键只在 `ChannelSettingSpecs.kt` 的规格表里加一行。

## 代码风格

- 命名直观：`channels`、`isTesting`、`selectedIds`，不要 `data1`、`tmp`、`mgr`。不用匈牙利前缀，也不用 `I` 开头的接口。
- 精简：只为真实的复用做抽象。没有第二个实现的就不写接口；没有第二处调用的就不提函数。不写空的基类、Use Case 层、Mapper 层。
- 接口数据类直接作为界面模型使用；只有确实需要派生字段时，才在数据类上加计算属性。
- 错误：`ApiClient` 把失败统一转成 `ApiException(message)`，ViewModel 捕获后交给界面显示 snackbar 或错误状态。不要层层包装 `Result`。
- 文案全部中文，写清楚结果，比如「已禁用渠道 #9」，不要写「操作成功」。
- 构建与静态检查使用 Gradle 和 Lint；手势、动画与完整链路以真机连真实 New-API 验证为准。

## 性能约定

- 列表一律用 `LazyColumn`，并给 `items(key = { it.id }, contentType = …)`；分页采用滚到底部自动加载下一页。
- 跟滚动或动画相关的值，用 lambda 版 Modifier 延迟读取（`Modifier.offset { }`、`graphicsLayer { }`、`drawBehind { }`），避免整页重组。
- 由其他状态推导出来的值用 `derivedStateOf`，例如顶栏分割线是否显示。顶栏的展开/收起模式只由内容区的纵向拖动决定（`TopBarGestureState`），多选只覆盖显示模式。
- 状态类用不可变的 `data class`，集合字段用 `List`/`Set`（依赖 Compose 编译器的 strong skipping）。
- 跨组件复用的预分配 `TextStyle` 统一放在 `ui/theme/UiTextStyles.kt`；单文件专属样式在各自文件顶部声明为 `private val`。
- 图表用 `Canvas` 自己画，不引入图表库。
- release 构建开启 R8（`isMinifyEnabled` + `isShrinkResources`），并带上 `profileinstaller`。

## 动效（对应原型里的 token）

| 原型 | Compose |
| --- | --- |
| `--ease` cubic-bezier(.2,0,0,1) | `EaseEmphasized = CubicBezierEasing(.2f, 0f, 0f, 1f)`，用于进入和位移 |
| `--ease-in` (.3,0,.8,.15) | `EaseExit`，用于离场 |
| `--ease-io` (.4,0,.2,1) | `EaseStandard`，用于原地变化 |
| `--t1` 120ms / `--t2` 200ms / `--t3` 300ms | `Motion.Fast` / `Motion.Medium` / `Motion.Slow` |

同一次变化里，旧内容先用 t1 淡出，新内容再用 t2 淡入。按时间播放的页面位移使用 t3 EaseEmphasized。抽屉和弹层拖动后的剩余位移由 `Motion.settleDuration` 按剩余距离比例的平方根缩短到 120–300ms，已经到位时无需动画。确认弹窗的遮罩和卡片共用过渡，退出完成后只回调一次。

主导航与登录页的设置、关于页面使用各自的 NavHost，共用预测性返回转场。左右边缘的位移方向相反，前页随系统进度移动整屏，底页保留 24% 视差。令牌和渠道表单仅在保存中或有未保存修改时拦截返回。抽屉和弹层分别预览自己的关闭动作，取消时恢复，确认关闭弹层时保持缩放直到退出。

筛选条展开时相邻选项最多错开 24ms，首尾选项最多错开 120ms。反向时从当前透明度和位移续播。首屏内容和筛选项淡入至 20% 后接收轻点，滑动不受此限制。骨架淡出后即可移除，真实内容和图表继续入场。搜索框和骨架扫光跟随 Compose 提供的系统动画倍率。

三种选中样式如下。

- 深色滑块：互斥选项里当前选中的那一个。
- primary-soft：有非默认的筛选条件生效。
- bg-2：控件处于展开或正在输入的状态。

## 颜色

照搬原型 `:root` 和 `[data-theme=dark]` 里的变量，放进 `ui/theme/Color.kt`，通过 `AppColors`（CompositionLocal）提供 Material 3 `ColorScheme` 之外的语义色：`good`、`warn`、`slow`、`crit`、`off`、图表系列色 `s1`~`s6`、`ink2`、`ink3`、`line` 等。
