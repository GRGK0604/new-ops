# 架构与代码规范

New-API 安卓管理客户端。界面实现位于 `app/src/main/java/com/new-api/ops/ui/`，接口约定见 `docs/api.md`。

## 技术栈

- Kotlin + Jetpack Compose（Material 3），单 Activity。
- 网络：OkHttp + kotlinx.serialization，自己包一层很薄的 `ApiClient`，不用 Retrofit。
- 导航：navigation-compose + 左侧滑出抽屉导航（`NavigationDrawer.kt`）。
- 状态：每个页面一个 `ViewModel`，对外暴露 `StateFlow<XxxState>`；界面用 `collectAsStateWithLifecycle()` 读取。
- 本地存储：`SharedPreferences` 的 `sites_json` 只存站点元数据。每个站点的凭证与用户资料由 Android Keystore 托管的 AES-GCM 密钥单独加密。升级时自动迁移旧记录，解密失败时保留站点并提示重新登录。纯 UI 偏好由 `UiPreferences` 管理。
- 不引入依赖注入框架：`App`（Application）持有应用级的 `AppContainer`；`AppNavHost.kt` 中的 `ShellStoreHolder` 按 `siteId:sessionVersion` 为每个站点外壳创建独立的 `ViewModelStoreOwner` 和 `SiteSession`，显式传入各页面 `ViewModel` 的 `factory`。

## 目录

```
app/src/main/java/com/new-api/ops/
  App.kt                 Application + AppContainer（仅应用级依赖：HTTP、SiteStore、UiPreferences、公开状态缓存）
  SiteSession.kt         站点级会话：SiteApis、跨页一次性请求、revision 与角标刷新通知
  SessionBadges.kt       会话角标统计：监听资源版本、合并刷新、分页去重计数
  MainActivity.kt
  data/
    ApiClient.kt         请求、信封解析、错误类型、鉴权头与刷新
    SiteStore.kt         站点列表、当前站点、凭证与 sessionVersion
    SiteSessionCipher.kt 站点会话加解密与站点地址、登录代次校验
    preferences/         ThemeMode.kt、UiPreferences.kt（沿用原 prefs 与 key）
    model/               接口数据类，一个领域一个文件：Channel.kt、Token.kt、Log.kt、User.kt …
    XxxApi.kt            一个领域一个文件，只放 suspend 函数，例如 ChannelApi.kt
  ui/
    theme/               Color.kt、Type.kt、UiTextStyles.kt、Motion.kt、Theme.kt
    common/              PagingState.kt、UiMessage.kt、StatusLevel.kt、SheetSubmitState.kt、SecurityVerification.kt、TimeRange.kt（日志 / 概览共用的时间范围预设）
    state/               纯逻辑状态原语：paging/PageSession.kt、Selection.kt、ReadGeneration.kt
    components/          跨页面复用的 UI 组件（GlassSurface、FloatingTopBar、FloatingFilters、SubPageScaffold、Buttons、TimeRangeStrip、DateRangePickerSheet …）
    nav/                 路由、侧滑抽屉导航、外壳、ShellStoreHolder 与 DrawerBadgesViewModel
    home/                概览页、图表、公告弹层、时间窗解析（UsageWindow）及聚合纯函数
    channels/            渠道列表、详情、表单、模型映射编辑及统一投影提交/测速/批量编辑协调器
    tokens/              令牌列表、详情、表单、创建结果页
    logs/                日志列表、详情、查询解析/分段投影与 AuditLogLoader 实际范围协调
    me/                  个人页、站点切换、弹层及 me/security/（账号安全）
    admin/               管理员页：codes/、groups/、pricing/、system/、users/
    login/               连接站点、账号密码与两步验证
  util/                  Format.kt、QuotaConversion.kt、Clipboard.kt、Coroutines.kt、SiteUrl.kt
```

一个页面一个文件夹，通常是 `XxxScreen.kt` + `XxxViewModel.kt`。页面或组件太长时在同一包内拆出 `XxxRow.kt`、`XxxSheets.kt` 等文件，不要预先拆。允许为单一复杂职责提纯函数（如 `ChannelRowPresenter`、`LogQueryResolver`、`NoticeParser`、`UsageAggregator`）或独立协调器（如 `ChannelTestRunner`、`ChannelBatchEditor`、`SecurityVerifier`），普通 CRUD 继续用薄 API。

## 状态与写入不变量

除「每个页面一个 ViewModel」外，所有跨协程、跨页面和动画状态都必须满足以下五条可检查的不变量：

1. **一个状态只有一个写入方**：避免多源互相踩踏（例如顶栏展开/收起模式只由 `TopBarGestureState` 响应纵向拖动写入；抽屉角标只由外壳中的 `DrawerBadgesViewModel` 统计，监听渠道/令牌 revision、手动刷新与前台恢复，随外壳的 `ViewModelStore` 销毁取消；弹层提交中/错误/关闭信号统一收归 ViewModel 的 `SheetSubmitState`）。
2. **会话结果必须匹配登录代次**：请求上下文与会话清理绑定 `siteId` 与 `sessionVersion`（登录流程绑定尝试代次）；旧代次响应不得覆盖当前会话或把用户带回已退出的流程。`ShellStoreHolder` 按 `siteId:sessionVersion` 隔离 `SiteSession` 与 `ViewModelStore`，切站或登出后旧外壳随动画结束销毁，跨页筛选与高亮随会话释放。
3. **追加只用首屏查询**：列表分页通过 `PageSession` 将已提交查询（含时间窗）、原始游标、结果和阶段封装在同一快照内；加载下一页只能使用当前展示首屏的那次查询，首屏失败或切换查询时禁止沿用旧游标追加。
4. **服务端修改后旧读不能回填**：详情页与设置页使用 `ReadGeneration`（或读代次）追踪整对象拉取；发起新读、开始写操作和完成写操作时作废旧读，防止在途的慢 GET 覆盖刚提交的业务修改。定价页通过 `PricingOperations` 显式接收读取和保存操作；保存与部分保存后的权威重读共用同步闸门，恢复读结束后才允许重试。
5. **投影必须匹配当前输入版本**：在后台线程计算的展示投影（如令牌的筛选/排序投影、日志按站点币种生成的分段）提交前必须核对完整输入版本，过期结果直接丢弃或按最新输入重算。渠道列表的原始数据、测速集合、行内错误和行投影统一经 `commitProjection` 提交；保留未变行的实例复用。

审计日志分别记录请求偏好与已展示范围。`AuditLogLoader` 随主列表返回实际 All/Self 范围，辅助失败计数使用同一范围；首屏成功时才同步权限提示和可用筛选项，刷新失败保留旧范围。追加页范围必须与首屏一致，发生降级时丢弃追加并重新加载首屏。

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

规则：同一次变化里，旧内容先用 t1 淡出，新内容再用 t2 淡入；所有空间位移都用 t3。三种选中样式：

- 深色滑块：互斥选项里当前选中的那一个。
- primary-soft：有非默认的筛选条件生效。
- bg-2：控件处于展开或正在输入的状态。

## 颜色

照搬原型 `:root` 和 `[data-theme=dark]` 里的变量，放进 `ui/theme/Color.kt`，通过 `AppColors`（CompositionLocal）提供 Material 3 `ColorScheme` 之外的语义色：`good`、`warn`、`slow`、`crit`、`off`、图表系列色 `s1`~`s6`、`ink2`、`ink3`、`line` 等。
