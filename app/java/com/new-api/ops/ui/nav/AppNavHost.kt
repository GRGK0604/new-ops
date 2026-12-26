package com.newapi.ops.ui.nav

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.SiteStore
import com.newapi.ops.data.model.Site
import com.newapi.ops.ui.admin.codes.GeneratedCodesResultScreen
import com.newapi.ops.ui.admin.codes.RedemptionsScreen
import com.newapi.ops.ui.admin.codes.RedemptionsViewModel
import com.newapi.ops.ui.admin.groups.GroupsScreen
import com.newapi.ops.ui.admin.pricing.ModelPricingScreen
import com.newapi.ops.ui.admin.system.SystemSettingsScreen
import com.newapi.ops.ui.admin.users.UserDetailScreen
import com.newapi.ops.ui.admin.users.UsersScreen
import com.newapi.ops.ui.channels.ChannelDetailScreen
import com.newapi.ops.ui.channels.ChannelFormScreen
import com.newapi.ops.ui.channels.ChannelsScreen
import com.newapi.ops.ui.components.BackIconButton
import com.newapi.ops.ui.components.DrawerMenuButton
import com.newapi.ops.ui.components.showMessage
import com.newapi.ops.ui.home.HomeScreen
import com.newapi.ops.ui.login.LoginScreen
import com.newapi.ops.ui.logs.AuditDetailScreen
import com.newapi.ops.ui.logs.LogDetailScreen
import com.newapi.ops.ui.logs.LogsScreen
import com.newapi.ops.ui.logs.LogsViewModel
import com.newapi.ops.ui.me.MeScreen
import com.newapi.ops.ui.me.security.AccountSecurityScreen
import com.newapi.ops.ui.settings.AboutScreen
import com.newapi.ops.ui.settings.AppSettingsScreen
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.tokens.TokenDetailScreen
import com.newapi.ops.ui.tokens.TokenFormScreen
import com.newapi.ops.ui.tokens.TokensScreen
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class TopLevelTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val adminOnly: Boolean = false,
) {
    Home("home", "概览", Icons.Outlined.Dashboard),
    Channels("channels", "渠道", Icons.Outlined.Dns, adminOnly = true),
    Tokens("tokens", "令牌", Icons.Outlined.Key),
    Logs("logs", "日志", Icons.AutoMirrored.Outlined.ReceiptLong),
    Me("me", "我的", Icons.Outlined.Person),
    Settings("settings", "应用设置", Icons.Outlined.Settings),
}

private const val ROUTE_CHANNEL_DETAIL = "channel_detail/{channelId}"
private const val ROUTE_CHANNEL_FORM_NEW = "channel_form/new"
private const val ROUTE_CHANNEL_FORM_EDIT = "channel_form/edit/{channelId}"

private const val ROUTE_TOKEN_DETAIL = "token_detail/{tokenId}"
private const val ROUTE_TOKEN_FORM_NEW = "token_form/new"
private const val ROUTE_TOKEN_FORM_EDIT = "token_form/edit/{tokenId}"

private const val ROUTE_LOG_DETAIL = "log_detail/{logKey}"
private const val ROUTE_AUDIT_DETAIL = "audit_detail/{auditKey}"

private const val ROUTE_ADMIN_USERS = "admin/users"
private const val ROUTE_ADMIN_USER_DETAIL = "admin/users/{userId}"
private const val ROUTE_ADMIN_CODES = "admin/codes"
private const val ROUTE_ADMIN_CODES_RESULT = "admin/codes/result"
private const val ROUTE_ADMIN_GROUPS = "admin/groups"
private const val ROUTE_ADMIN_PRICING = "admin/pricing"
private const val ROUTE_ADMIN_SYSTEM = "admin/system"
private const val ROUTE_ME_SECURITY = "me/security"
private const val ROUTE_SETTINGS_ABOUT = "settings/about"

private enum class LoginOverlay {
    None,
    Settings,
    About,
}

private val ADMIN_ROUTES = setOf(
    TopLevelTab.Channels.route,
    ROUTE_CHANNEL_DETAIL,
    ROUTE_CHANNEL_FORM_NEW,
    ROUTE_CHANNEL_FORM_EDIT,
    ROUTE_ADMIN_USERS,
    ROUTE_ADMIN_USER_DETAIL,
    ROUTE_ADMIN_CODES,
    ROUTE_ADMIN_CODES_RESULT,
    ROUTE_ADMIN_GROUPS,
    ROUTE_ADMIN_PRICING,
    ROUTE_ADMIN_SYSTEM,
)
private val ROOT_ROUTES = setOf(ROUTE_ADMIN_PRICING, ROUTE_ADMIN_SYSTEM)

/**
 * Full-width parallax push/pop (`100% -> 0` entering, `0 -> -24%` underlying, `300ms EaseEmphasized`,
 * no fade).
 */
private fun NavGraphBuilder.subScreen(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable (NavBackStackEntry) -> Unit,
) {
    composable(
        route = route,
        arguments = arguments,
        enterTransition = {
            slideInHorizontally(Motion.moveTween(Motion.Slow)) { it }
        },
        exitTransition = {
            slideOutHorizontally(Motion.moveTween(Motion.Slow)) { -(it * 0.24f).roundToInt() }
        },
        popEnterTransition = {
            slideInHorizontally(Motion.moveTween(Motion.Slow)) { -(it * 0.24f).roundToInt() }
        },
        popExitTransition = {
            slideOutHorizontally(Motion.moveTween(Motion.Slow)) { it }
        },
        content = { entry ->
            val colors = AppTheme.colors
            val shadowAlpha = if (colors.isDark) 0.50f else 0.16f
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        shadowElevation = 14.dp.toPx()
                        shape = RectangleShape
                        clip = false
                        ambientShadowColor = Color.Black.copy(alpha = shadowAlpha)
                        spotShadowColor = Color.Black.copy(alpha = shadowAlpha)
                    }
                    .background(colors.bg),
            ) {
                content(entry)
            }
        },
    )
}

/** 一个外壳：本次登录的 [SiteSession] 和只属于它的 ViewModelStore。 */
class Shell(
    val session: SiteSession,
) : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
}

/**
 * 为当前登录（`siteId:sessionVersion`）持有一个外壳：[SiteSession] 加专属的 ViewModelStore。
 * 配置变更时保留；切换站点、退出或重新登录时整体清掉，取消所有页面 ViewModel 的协程，
 * 会话内的一次性请求、角标和资源版本随之释放。
 */
class ShellStoreHolder : ViewModel() {
    private var activeKey: String? = null
    private val owners = mutableMapOf<String, Shell>()
    private val composedKeys = mutableSetOf<String>()

    fun shellFor(site: Site, container: AppContainer): Shell {
        val key = shellKeyOf(site)
        activeKey = key
        composedKeys += key
        // 「添加站点」时暂留的旧外壳：一旦进入别的外壳就清掉。
        (owners.keys - composedKeys).forEach { owners.remove(it)?.viewModelStore?.clear() }
        return owners.getOrPut(key) {
            Shell(SiteSession(site.id, site.sessionVersion, container))
        }
    }

    /** 已退出登录：当前外壳淡出后由 [release] 清掉。 */
    fun deactivate() {
        activeKey = null
    }

    /**
     * 外壳离开组合时调用（淡出结束后）。仍是当前外壳（配置变更重建、去添加站点）就保留；
     * 已被切走或已退出登录的外壳此时才清掉，避免淡出期间旧外壳在已清空的 store 里重建 ViewModel。
     */
    fun release(key: String) {
        composedKeys -= key
        if (key != activeKey) owners.remove(key)?.viewModelStore?.clear()
    }

    private fun clear() {
        owners.values.forEach { it.viewModelStore.clear() }
        owners.clear()
        composedKeys.clear()
        activeKey = null
    }

    override fun onCleared() {
        clear()
    }
}

@Composable
fun AppShell(container: AppContainer) {
    val currentSite by container.siteStore.currentSite.collectAsStateWithLifecycle()
    val sites by container.siteStore.sites.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val containerContext = androidx.compose.ui.platform.LocalContext.current
    val appScope = rememberCoroutineScope()
    val showAppMessage: (String) -> Unit = remember(appScope, snackbarHostState) {
        { msg -> appScope.launch { snackbarHostState.showMessage(msg) } }
    }
    var addingSite by rememberSaveable { mutableStateOf(false) }
    var loginOverlay by rememberSaveable { mutableStateOf(LoginOverlay.None) }
    var loginNonce by rememberSaveable { mutableIntStateOf(0) }
    var removedSiteName by remember { mutableStateOf<String?>(null) }
    val shellHolder: ShellStoreHolder = viewModel()

    LaunchedEffect(container) {
        container.apiClient.authExpiredEvents.collect { id ->
            val active = container.siteStore.currentSite.value
            if (active?.id == id && !active.isLoggedIn) {
                snackbarHostState.showMessage("登录已过期，请重新登录")
            }
        }
    }
    LaunchedEffect(container.siteStore) {
        container.siteStore.storageWarning.collect { warning ->
            if (warning != null) {
                android.widget.Toast.makeText(containerContext, warning, android.widget.Toast.LENGTH_LONG).show()
                container.siteStore.clearStorageWarning()
            }
        }
    }

    val site = currentSite
    val loggedOut = site == null || !site.isLoggedIn
    val showLogin = loggedOut || addingSite
    LaunchedEffect(loggedOut) {
        if (loggedOut) shellHolder.deactivate()
    }
    LaunchedEffect(showLogin) {
        if (!showLogin) loginOverlay = LoginOverlay.None
    }

    // 切换站点后提示一次：外壳从站点 A 换到站点 B 时（不含从登录页进入）。
    // 放在 AppShell 层，消息不会随外壳的 ViewModel 一起被清掉。
    var shellSiteId by rememberSaveable { mutableStateOf<String?>(null) }
    val visibleShellSiteId = if (showLogin) null else site?.id
    LaunchedEffect(visibleShellSiteId) {
        val previous = shellSiteId
        shellSiteId = visibleShellSiteId
        if (previous != null && visibleShellSiteId != null && previous != visibleShellSiteId) {
            val switched = container.siteStore.getSite(visibleShellSiteId) ?: return@LaunchedEffect
            val removed = removedSiteName.takeIf { container.siteStore.getSite(previous) == null }
            removedSiteName = null
            val text = if (removed != null) {
                "已删除「$removed」，已切换到「${switched.name}」"
            } else {
                "已切换到「${switched.name}」· ${switched.user?.roleLabel ?: "未登录"}"
            }
            snackbarHostState.showMessage(text)
        }
    }

    val handleRemoveSite: (Site) -> Unit = { target ->
        val wasInVisibleShell = visibleShellSiteId == target.id
        val nextSite = SiteStore.nextSiteAfterRemoval(target.id, container.siteStore.sites.value)
        if (wasInVisibleShell && nextSite?.isLoggedIn == true) {
            removedSiteName = target.name
        }
        container.removeSite(target.id)
        if (!wasInVisibleShell || nextSite?.isLoggedIn != true) {
            showAppMessage("已删除站点「${target.name}」")
        }
    }

    // 登录页 ↔ 外壳、站点 A ↔ 站点 B：旧的 t1 淡出，新的 t2 淡入。同一外壳内站点资料更新不触发过渡。
    AnimatedContent(
        targetState = site.takeIf { !showLogin },
        contentKey = { shown -> shown?.let { shellKeyOf(it) } ?: "login" },
        transitionSpec = { Motion.contentSwap() },
        label = "shell_swap",
    ) { shownSite ->
        if (shownSite == null) {
            val canGoBack = addingSite && site?.isLoggedIn == true
            val colors = AppTheme.colors
            val shadowAlpha = if (colors.isDark) 0.50f else 0.16f
            BackHandler(enabled = loginOverlay != LoginOverlay.None) {
                loginOverlay = when (loginOverlay) {
                    LoginOverlay.About -> LoginOverlay.Settings
                    LoginOverlay.Settings, LoginOverlay.None -> LoginOverlay.None
                }
            }
            AnimatedContent(
                targetState = loginOverlay,
                transitionSpec = {
                    val pushing = targetState.ordinal > initialState.ordinal
                    val enter = if (pushing) {
                        slideInHorizontally(Motion.moveTween(Motion.Slow)) { it }
                    } else {
                        slideInHorizontally(Motion.moveTween(Motion.Slow)) { -(it * 0.24f).roundToInt() }
                    }
                    val exit = if (pushing) {
                        slideOutHorizontally(Motion.moveTween(Motion.Slow)) { -(it * 0.24f).roundToInt() }
                    } else {
                        slideOutHorizontally(Motion.moveTween(Motion.Slow)) { it }
                    }
                    ContentTransform(enter, exit, targetContentZIndex = targetState.ordinal.toFloat())
                },
                label = "login_overlay",
            ) { overlay ->
                val pageModifier = if (overlay == LoginOverlay.None) {
                    Modifier.fillMaxSize().background(colors.bg)
                } else {
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            shadowElevation = 14.dp.toPx()
                            shape = RectangleShape
                            clip = false
                            ambientShadowColor = Color.Black.copy(alpha = shadowAlpha)
                            spotShadowColor = Color.Black.copy(alpha = shadowAlpha)
                        }
                        .background(colors.bg)
                }
                Box(modifier = pageModifier) {
                    when (overlay) {
                        LoginOverlay.None -> LoginScreen(
                            container = container,
                            initialUrl = if (!addingSite) site?.baseUrl else null,
                            reloginSiteId = if (!addingSite) site?.id else null,
                            loginNonce = loginNonce,
                            canNavigateBack = canGoBack,
                            savedSites = sites,
                            onBack = { addingSite = false },
                            onSelectExistingSite = { siteId ->
                                container.siteStore.selectSite(siteId)
                                addingSite = false
                            },
                            onLoginSuccess = {
                                addingSite = false
                                loginNonce++
                            },
                            snackbarHostState = snackbarHostState,
                            showSnackbarHost = showLogin && loginOverlay == LoginOverlay.None,
                            onOpenSettings = if (!addingSite) {
                                { loginOverlay = LoginOverlay.Settings }
                            } else {
                                null
                            },
                        )
                        LoginOverlay.Settings -> AppSettingsScreen(
                            container = container,
                            activeSessionSiteId = null,
                            snackbarHostState = snackbarHostState,
                            navigationIcon = { BackIconButton { loginOverlay = LoginOverlay.None } },
                            onSelectSite = { target ->
                                container.siteStore.selectSite(target.id)
                                addingSite = false
                                loginOverlay = LoginOverlay.None
                            },
                            onRemoveSite = handleRemoveSite,
                            onAddSite = {
                                addingSite = true
                                loginNonce++
                                loginOverlay = LoginOverlay.None
                            },
                            onOpenAbout = { loginOverlay = LoginOverlay.About },
                            onShowMessage = showAppMessage,
                            showSnackbarHost = showLogin && loginOverlay == LoginOverlay.Settings,
                        )
                        LoginOverlay.About -> AboutScreen(
                            currentSite = null,
                            siteStatus = null,
                            snackbarHostState = snackbarHostState,
                            onBack = { loginOverlay = LoginOverlay.Settings },
                            showSnackbarHost = showLogin && loginOverlay == LoginOverlay.About,
                        )
                    }
                }
            }
        } else {
            val shellKey = shellKeyOf(shownSite)
            val shell = remember(shellKey) { shellHolder.shellFor(shownSite, container) }
            DisposableEffect(shellKey) {
                onDispose { shellHolder.release(shellKey) }
            }
            CompositionLocalProvider(LocalViewModelStoreOwner provides shell) {
                MainTabsShell(
                    container = container,
                    session = shell.session,
                    currentSite = shownSite,
                    sites = sites,
                    snackbarHostState = snackbarHostState,
                    onShowMessage = showAppMessage,
                    onRemoveSite = handleRemoveSite,
                    onAddSite = {
                        loginNonce++
                        addingSite = true
                    },
                )
            }
        }
    }
}

private fun shellKeyOf(site: Site): String = "${site.id}:${site.sessionVersion}"

@Composable
private fun MainTabsShell(
    container: AppContainer,
    session: SiteSession,
    currentSite: Site,
    sites: List<Site>,
    snackbarHostState: SnackbarHostState,
    onShowMessage: (String) -> Unit,
    onRemoveSite: (Site) -> Unit,
    onAddSite: () -> Unit,
) {
    val colors = AppTheme.colors
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val drawerState = rememberAppDrawerState()
    var drawerGestureBlocked by remember { mutableStateOf(false) }

    val badgesViewModel: DrawerBadgesViewModel = viewModel(factory = DrawerBadgesViewModel.factory(container, session))
    val siteBadges by badgesViewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { session.requestBadgesRefresh() }
    val statuses by container.statuses.collectAsStateWithLifecycle()
    val siteStatus = statuses[currentSite.id]

    val visibleTabs = remember(currentSite.isAdmin) {
        TopLevelTab.entries.filter { !it.adminOnly || currentSite.isAdmin }
    }
    val topLevelRoutes = remember { TopLevelTab.entries.map { it.route }.toSet() }
    val isTopLevel = currentRoute == null || currentRoute in topLevelRoutes

    LaunchedEffect(currentRoute) {
        drawerGestureBlocked = false
        if (!isTopLevel && drawerState.isOpen) {
            drawerState.close()
        }
    }

    fun navigateToTab(route: String, preserveState: Boolean = true) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = preserveState
            }
            launchSingleTop = true
            restoreState = preserveState
        }
    }

    val isRoot = currentSite.user?.isRoot == true
    LaunchedEffect(currentSite.isAdmin, isRoot, currentRoute) {
        if (!currentSite.isAdmin && currentRoute in ADMIN_ROUTES) {
            navigateToTab(TopLevelTab.Home.route)
        } else if (!isRoot && currentRoute in ROOT_ROUTES) {
            navigateToTab(TopLevelTab.Me.route)
        }
    }

    val showGlobalMessage: (String) -> Unit = onShowMessage
    val tabEnterOffsetPx = with(density) { 6.dp.roundToPx() }

    AppDrawerContainer(
        drawerState = drawerState,
        gesturesEnabled = isTopLevel && !drawerGestureBlocked,
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg),
        drawerContent = { onClose ->
            AppDrawerContent(
                currentSite = currentSite,
                sites = sites,
                siteStatus = siteStatus,
                visibleTabs = visibleTabs,
                currentRoute = currentRoute,
                badges = siteBadges,
                isDrawerOpen = drawerState.isOpen,
                // 切 Tab 只切路由：输入焦点和键盘在打开抽屉时已经收起；被切走页面的搜索状态与关键词随
                // saveState 保留，切回时搜索框仍展开显示原关键词，但不会弹键盘（聚焦只响应点击搜索图标）。
                onSelectTab = { tab ->
                    if (navController.currentDestination?.route != tab.route) {
                        navigateToTab(tab.route)
                    }
                    onClose()
                },
                // 等抽屉收完再切换外壳，抽屉的关闭动画不会随旧外壳一起被打断。
                onSwitchSite = { targetId ->
                    scope.launch {
                        drawerState.close()
                        container.siteStore.selectSite(targetId)
                    }
                },
                onAddSite = {
                    scope.launch {
                        drawerState.close()
                        onAddSite()
                    }
                },
            )
        },
    ) { openDrawer ->
        NavHost(
            navController = navController,
            startDestination = TopLevelTab.Home.route,
            modifier = Modifier
                .fillMaxSize()
                .background(colors.bg),
            enterTransition = {
                fadeIn(Motion.fadeInAfterExit()) +
                    slideInVertically(Motion.moveTween(Motion.Slow)) { tabEnterOffsetPx }
            },
            exitTransition = {
                if (targetState.destination.route !in topLevelRoutes) {
                    slideOutHorizontally(Motion.moveTween(Motion.Slow)) { -(it * 0.24f).roundToInt() }
                } else {
                    fadeOut(Motion.fadeOutFast())
                }
            },
            popEnterTransition = {
                if (initialState.destination.route !in topLevelRoutes) {
                    slideInHorizontally(Motion.moveTween(Motion.Slow)) { -(it * 0.24f).roundToInt() }
                } else {
                    fadeIn(Motion.fadeInAfterExit()) +
                        slideInVertically(Motion.moveTween(Motion.Slow)) { tabEnterOffsetPx }
                }
            },
            popExitTransition = {
                fadeOut(Motion.fadeOutFast())
            },
        ) {
            composable(TopLevelTab.Home.route) {
                HomeScreen(
                    container = container,
                    session = session,
                    snackbarHostState = snackbarHostState,
                    onOpenDrawer = openDrawer,
                    onBlockDrawerGesture = { drawerGestureBlocked = it },
                    showSnackbarHost = currentRoute == TopLevelTab.Home.route || currentRoute == null,
                )
            }
            composable(TopLevelTab.Channels.route) {
                ChannelsScreen(
                    container = container,
                    session = session,
                    snackbarHostState = snackbarHostState,
                    onOpenDrawer = openDrawer,
                    onBlockDrawerGesture = { drawerGestureBlocked = it },
                    showSnackbarHost = currentRoute == TopLevelTab.Channels.route,
                    onOpenDetail = { id ->
                        navController.navigate("channel_detail/$id")
                    },
                    onCreateChannel = {
                        navController.navigate(ROUTE_CHANNEL_FORM_NEW)
                    },
                    onManageGroups = {
                        navController.navigate(ROUTE_ADMIN_GROUPS)
                    },
                )
            }
            subScreen(
                route = ROUTE_CHANNEL_DETAIL,
                arguments = listOf(navArgument("channelId") { type = NavType.LongType }),
            ) { entry ->
                val channelId = entry.arguments?.getLong("channelId") ?: return@subScreen
                ChannelDetailScreen(
                    container = container,
                    session = session,
                    channelId = channelId,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onShowMessage = showGlobalMessage,
                    onBack = { navController.popBackStack() },
                    onEdit = { id -> navController.navigate("channel_form/edit/$id") },
                    onOpenChannel = { newId -> navController.navigate("channel_detail/$newId") },
                    onViewLogs = { chId ->
                        session.requestLogFilter(channelId = chId)
                        navigateToTab(TopLevelTab.Logs.route, preserveState = false)
                    },
                )
            }
            subScreen(ROUTE_CHANNEL_FORM_NEW) { entry ->
                ChannelFormScreen(
                    container = container,
                    session = session,
                    channelId = null,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onShowMessage = showGlobalMessage,
                    onBack = { navController.popBackStack() },
                )
            }
            subScreen(
                route = ROUTE_CHANNEL_FORM_EDIT,
                arguments = listOf(navArgument("channelId") { type = NavType.LongType }),
            ) { entry ->
                val channelId = entry.arguments?.getLong("channelId") ?: return@subScreen
                ChannelFormScreen(
                    container = container,
                    session = session,
                    channelId = channelId,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onShowMessage = showGlobalMessage,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(TopLevelTab.Tokens.route) {
                TokensScreen(
                    container = container,
                    session = session,
                    snackbarHostState = snackbarHostState,
                    onOpenDrawer = openDrawer,
                    onBlockDrawerGesture = { drawerGestureBlocked = it },
                    showSnackbarHost = currentRoute == TopLevelTab.Tokens.route,
                    onOpenDetail = { id -> navController.navigate("token_detail/$id") },
                    onCreateToken = { navController.navigate(ROUTE_TOKEN_FORM_NEW) },
                )
            }
            subScreen(
                route = ROUTE_TOKEN_DETAIL,
                arguments = listOf(navArgument("tokenId") { type = NavType.LongType }),
            ) { entry ->
                val tokenId = entry.arguments?.getLong("tokenId") ?: return@subScreen
                TokenDetailScreen(
                    container = container,
                    session = session,
                    tokenId = tokenId,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onShowMessage = showGlobalMessage,
                    onBack = { navController.popBackStack() },
                    onEdit = { id -> navController.navigate("token_form/edit/$id") },
                    onViewLogs = { tokenName ->
                        session.requestLogFilter(tokenName = tokenName)
                        navigateToTab(TopLevelTab.Logs.route, preserveState = false)
                    },
                )
            }
            subScreen(ROUTE_TOKEN_FORM_NEW) { entry ->
                TokenFormScreen(
                    container = container,
                    session = session,
                    tokenId = null,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onShowMessage = showGlobalMessage,
                    onBack = { navController.popBackStack() },
                )
            }
            subScreen(
                route = ROUTE_TOKEN_FORM_EDIT,
                arguments = listOf(navArgument("tokenId") { type = NavType.LongType }),
            ) { entry ->
                val tokenId = entry.arguments?.getLong("tokenId") ?: return@subScreen
                TokenFormScreen(
                    container = container,
                    session = session,
                    tokenId = tokenId,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onShowMessage = showGlobalMessage,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(TopLevelTab.Logs.route) {
                LogsScreen(
                    container = container,
                    session = session,
                    snackbarHostState = snackbarHostState,
                    onOpenDrawer = openDrawer,
                    onBlockDrawerGesture = { drawerGestureBlocked = it },
                    showSnackbarHost = currentRoute == TopLevelTab.Logs.route,
                    onOpenDetail = { logKey -> navController.navigate("log_detail/$logKey") },
                    onOpenAuditDetail = { auditKey -> navController.navigate("audit_detail/$auditKey") },
                )
            }
            subScreen(
                route = ROUTE_LOG_DETAIL,
                arguments = listOf(navArgument("logKey") { type = NavType.StringType }),
            ) { entry ->
                val logKey = entry.arguments?.getString("logKey").orEmpty()
                val logsBackStackEntry = remember(entry) {
                    runCatching { navController.getBackStackEntry(TopLevelTab.Logs.route) }.getOrNull()
                }
                val log = if (logsBackStackEntry != null) {
                    val logsVm: LogsViewModel = viewModel(
                        viewModelStoreOwner = logsBackStackEntry,
                        factory = LogsViewModel.factory(container, session),
                    )
                    remember(logsVm, logKey) { logsVm.findEntry(logKey) }
                } else {
                    null
                }
                LogDetailScreen(
                    container = container,
                    site = currentSite,
                    entry = log,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onBack = { navController.popBackStack() },
                    onOpenChannel = { chId -> navController.navigate("channel_detail/$chId") },
                )
            }
            subScreen(
                route = ROUTE_AUDIT_DETAIL,
                arguments = listOf(navArgument("auditKey") { type = NavType.StringType }),
            ) { entry ->
                val auditKey = entry.arguments?.getString("auditKey").orEmpty()
                val logsBackStackEntry = remember(entry) {
                    runCatching { navController.getBackStackEntry(TopLevelTab.Logs.route) }.getOrNull()
                }
                val audit = if (logsBackStackEntry != null) {
                    val logsVm: LogsViewModel = viewModel(
                        viewModelStoreOwner = logsBackStackEntry,
                        factory = LogsViewModel.factory(container, session),
                    )
                    remember(logsVm, auditKey) { logsVm.findAuditEntry(auditKey) }
                } else {
                    null
                }
                AuditDetailScreen(
                    container = container,
                    site = currentSite,
                    entry = audit,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onBack = { navController.popBackStack() },
                    onOpenChannel = { chId -> navController.navigate("channel_detail/$chId") },
                )
            }
            composable(TopLevelTab.Me.route) {
                MeScreen(
                    container = container,
                    session = session,
                    snackbarHostState = snackbarHostState,
                    onOpenDrawer = openDrawer,
                    showSnackbarHost = currentRoute == TopLevelTab.Me.route,
                    onAddSite = onAddSite,
                    onRemoveSite = onRemoveSite,
                    onOpenUsers = { navController.navigate(ROUTE_ADMIN_USERS) },
                    onOpenCodes = { navController.navigate(ROUTE_ADMIN_CODES) },
                    onOpenGroups = { navController.navigate(ROUTE_ADMIN_GROUPS) },
                    onOpenPricing = { navController.navigate(ROUTE_ADMIN_PRICING) },
                    onOpenSystemSettings = { navController.navigate(ROUTE_ADMIN_SYSTEM) },
                    onOpenSecurity = { navController.navigate(ROUTE_ME_SECURITY) },
                    onOpenAppSettings = { navigateToTab(TopLevelTab.Settings.route) },
                )
            }
            composable(TopLevelTab.Settings.route) {
                AppSettingsScreen(
                    container = container,
                    activeSessionSiteId = currentSite.id,
                    snackbarHostState = snackbarHostState,
                    navigationIcon = { DrawerMenuButton(openDrawer) },
                    onSelectSite = { target ->
                        if (target.id != currentSite.id) {
                            container.siteStore.selectSite(target.id)
                        }
                    },
                    onRemoveSite = onRemoveSite,
                    onAddSite = onAddSite,
                    onOpenAbout = { navController.navigate(ROUTE_SETTINGS_ABOUT) },
                    onShowMessage = showGlobalMessage,
                    showSnackbarHost = currentRoute == TopLevelTab.Settings.route,
                )
            }
            subScreen(ROUTE_SETTINGS_ABOUT) { entry ->
                AboutScreen(
                    currentSite = currentSite,
                    siteStatus = siteStatus,
                    snackbarHostState = snackbarHostState,
                    onBack = { navController.popBackStack() },
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                )
            }
            subScreen(ROUTE_ME_SECURITY) { entry ->
                AccountSecurityScreen(
                    container = container,
                    session = session,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onBack = { navController.popBackStack() },
                )
            }
            subScreen(ROUTE_ADMIN_USERS) { entry ->
                UsersScreen(
                    container = container,
                    session = session,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onBack = { navController.popBackStack() },
                    onOpenUser = { id -> navController.navigate("admin/users/$id") },
                )
            }
            subScreen(
                route = ROUTE_ADMIN_USER_DETAIL,
                arguments = listOf(navArgument("userId") { type = NavType.LongType }),
            ) { entry ->
                val userId = entry.arguments?.getLong("userId") ?: return@subScreen
                UserDetailScreen(
                    container = container,
                    session = session,
                    userId = userId,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onShowMessage = showGlobalMessage,
                    onBack = { navController.popBackStack() },
                )
            }
            subScreen(ROUTE_ADMIN_CODES) { entry ->
                val codesVm: RedemptionsViewModel = viewModel(
                    viewModelStoreOwner = entry,
                    factory = RedemptionsViewModel.factory(container, session),
                )
                RedemptionsScreen(
                    container = container,
                    session = session,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onBack = { navController.popBackStack() },
                    onOpenGeneratedResult = { navController.navigate(ROUTE_ADMIN_CODES_RESULT) },
                    viewModel = codesVm,
                )
            }
            subScreen(ROUTE_ADMIN_CODES_RESULT) { entry ->
                val codesBackStackEntry = remember(entry) {
                    runCatching { navController.getBackStackEntry(ROUTE_ADMIN_CODES) }.getOrNull()
                }
                val generatedResult = if (codesBackStackEntry != null) {
                    val codesVm: RedemptionsViewModel = viewModel(
                        viewModelStoreOwner = codesBackStackEntry,
                        factory = RedemptionsViewModel.factory(container, session),
                    )
                    val codesState by codesVm.state.collectAsStateWithLifecycle()
                    codesState.generatedResult
                } else {
                    null
                }
                GeneratedCodesResultScreen(
                    result = generatedResult,
                    siteStatus = siteStatus,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onDone = { navController.popBackStack() },
                )
            }
            subScreen(ROUTE_ADMIN_GROUPS) { entry ->
                GroupsScreen(
                    container = container,
                    session = session,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onBack = { navController.popBackStack() },
                    onViewChannels = { groupName ->
                        session.requestChannelGroupFilter(group = groupName)
                        navigateToTab(TopLevelTab.Channels.route, preserveState = false)
                    },
                )
            }
            subScreen(ROUTE_ADMIN_PRICING) { entry ->
                ModelPricingScreen(
                    container = container,
                    session = session,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onBack = { navController.popBackStack() },
                )
            }
            subScreen(ROUTE_ADMIN_SYSTEM) { entry ->
                SystemSettingsScreen(
                    container = container,
                    session = session,
                    snackbarHostState = snackbarHostState,
                    showSnackbarHost = navBackStackEntry?.id == entry.id,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
