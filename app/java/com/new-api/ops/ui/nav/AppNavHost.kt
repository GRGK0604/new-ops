package com.newapi.ops.ui.nav

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.slideInHorizontally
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
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.SiteStore
import com.newapi.ops.data.model.Site
import com.newapi.ops.ui.components.BackIconButton
import com.newapi.ops.ui.components.showMessage
import com.newapi.ops.ui.login.LoginScreen
import com.newapi.ops.ui.settings.AboutScreen
import com.newapi.ops.ui.settings.AppSettingsScreen
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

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

private enum class LoginOverlay {
    None,
    Settings,
    About,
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
    val appScope = rememberCoroutineScope()
    val showAppMessage: (String) -> Unit = remember(appScope, snackbarHostState) {
        { msg -> appScope.launch { snackbarHostState.showMessage(msg) } }
    }
    val addingSite = rememberSaveable { mutableStateOf(false) }
    val loginOverlay = rememberSaveable { mutableStateOf(LoginOverlay.None) }
    val loginNonce = rememberSaveable { mutableIntStateOf(0) }
    val shellHolder: ShellStoreHolder = viewModel()

    ShellNotifications(container, snackbarHostState)

    val site = currentSite
    val loggedOut = site == null || !site.isLoggedIn
    val showLogin = loggedOut || addingSite.value
    LaunchedEffect(loggedOut) {
        if (loggedOut) shellHolder.deactivate()
    }
    LaunchedEffect(showLogin) {
        if (!showLogin) loginOverlay.value = LoginOverlay.None
    }

    val handleRemoveSite = rememberSiteRemoval(container, site, showLogin, snackbarHostState, showAppMessage)

    // 登录页 ↔ 外壳、站点 A ↔ 站点 B：旧的 t1 淡出，新的 t2 淡入。同一外壳内站点资料更新不触发过渡。
    AnimatedContent(
        targetState = site.takeIf { !showLogin },
        contentKey = { shown -> shown?.let { shellKeyOf(it) } ?: "login" },
        transitionSpec = { Motion.contentSwap() },
        label = "shell_swap",
    ) { shownSite ->
        if (shownSite == null) {
            LoginFlow(
                container,
                site,
                sites,
                addingSite,
                loginNonce,
                loginOverlay,
                showLogin,
                snackbarHostState,
                handleRemoveSite,
                showAppMessage,
            )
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
                        loginNonce.intValue++
                        addingSite.value = true
                    },
                )
            }
        }
    }
}

private fun shellKeyOf(site: Site): String = "${site.id}:${site.sessionVersion}"

@Composable
private fun ShellNotifications(container: AppContainer, snackbarHostState: SnackbarHostState) {
    val containerContext = androidx.compose.ui.platform.LocalContext.current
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
}

@Composable
private fun rememberSiteRemoval(
    container: AppContainer,
    site: Site?,
    showLogin: Boolean,
    snackbarHostState: SnackbarHostState,
    showAppMessage: (String) -> Unit,
): (Site) -> Unit {
    var removedSiteName by remember { mutableStateOf<String?>(null) }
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

    return { target ->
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
}

@Composable
private fun LoginOverlayContent(
    overlay: LoginOverlay,
    container: AppContainer,
    site: Site?,
    sites: List<Site>,
    addingSite: MutableState<Boolean>,
    loginNonce: MutableIntState,
    loginOverlay: MutableState<LoginOverlay>,
    showLogin: Boolean,
    canGoBack: Boolean,
    snackbarHostState: SnackbarHostState,
    handleRemoveSite: (Site) -> Unit,
    showAppMessage: (String) -> Unit,
) {
    when (overlay) {
        LoginOverlay.None -> LoginScreen(
            container = container,
            initialUrl = if (!addingSite.value) site?.baseUrl else null,
            reloginSiteId = if (!addingSite.value) site?.id else null,
            loginNonce = loginNonce.intValue,
            canNavigateBack = canGoBack,
            savedSites = sites,
            onBack = { addingSite.value = false },
            onSelectExistingSite = { siteId ->
                container.siteStore.selectSite(siteId)
                addingSite.value = false
            },
            onLoginSuccess = {
                addingSite.value = false
                loginNonce.intValue++
            },
            snackbarHostState = snackbarHostState,
            showSnackbarHost = showLogin && loginOverlay.value == LoginOverlay.None,
            onOpenSettings = if (!addingSite.value) {
                { loginOverlay.value = LoginOverlay.Settings }
            } else {
                null
            },
        )
        LoginOverlay.Settings -> AppSettingsScreen(
            container = container,
            activeSessionSiteId = null,
            snackbarHostState = snackbarHostState,
            navigationIcon = { BackIconButton { loginOverlay.value = LoginOverlay.None } },
            onSelectSite = { target ->
                container.siteStore.selectSite(target.id)
                addingSite.value = false
                loginOverlay.value = LoginOverlay.None
            },
            onRemoveSite = handleRemoveSite,
            onAddSite = {
                addingSite.value = true
                loginNonce.intValue++
                loginOverlay.value = LoginOverlay.None
            },
            onOpenAbout = { loginOverlay.value = LoginOverlay.About },
            onShowMessage = showAppMessage,
            showSnackbarHost = showLogin && loginOverlay.value == LoginOverlay.Settings,
        )
        LoginOverlay.About -> AboutScreen(
            currentSite = null,
            siteStatus = null,
            snackbarHostState = snackbarHostState,
            onBack = { loginOverlay.value = LoginOverlay.Settings },
            showSnackbarHost = showLogin && loginOverlay.value == LoginOverlay.About,
        )
    }
}

@Composable
private fun LoginFlow(
    container: AppContainer,
    site: Site?,
    sites: List<Site>,
    addingSite: MutableState<Boolean>,
    loginNonce: MutableIntState,
    loginOverlay: MutableState<LoginOverlay>,
    showLogin: Boolean,
    snackbarHostState: SnackbarHostState,
    handleRemoveSite: (Site) -> Unit,
    showAppMessage: (String) -> Unit,
) {
    val canGoBack = addingSite.value && site?.isLoggedIn == true
    val colors = AppTheme.colors
    val shadowAlpha = if (colors.isDark) 0.50f else 0.16f
    BackHandler(enabled = loginOverlay.value != LoginOverlay.None) {
        loginOverlay.value = when (loginOverlay.value) {
            LoginOverlay.About -> LoginOverlay.Settings
            LoginOverlay.Settings, LoginOverlay.None -> LoginOverlay.None
        }
    }
    AnimatedContent(
        targetState = loginOverlay.value,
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
            LoginOverlayContent(
                overlay,
                container,
                site,
                sites,
                addingSite,
                loginNonce,
                loginOverlay,
                showLogin,
                canGoBack,
                snackbarHostState,
                handleRemoveSite,
                showAppMessage,
            )
        }
    }
}
