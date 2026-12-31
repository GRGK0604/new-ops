package com.newapi.ops.ui.nav

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.Site
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
internal fun MainTabsShell(
    container: AppContainer,
    session: SiteSession,
    currentSite: Site,
    sites: List<Site>,
    snackbarHostState: SnackbarHostState,
    onShowMessage: (String) -> Unit,
    onRemoveSite: (Site) -> Unit,
    onAddSite: () -> Unit,
) {
    val navController = rememberNavController()
    val backStack = navController.currentBackStackEntryAsState()
    val currentRoute = backStack.value?.destination?.route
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

    val isRoot = currentSite.user?.isRoot == true
    LaunchedEffect(currentSite.isAdmin, isRoot, currentRoute) {
        if (!currentSite.isAdmin && currentRoute in ADMIN_ROUTES) {
            navController.navigateToTab(TopLevelTab.Home.route)
        } else if (!isRoot && currentRoute in ROOT_ROUTES) {
            navController.navigateToTab(TopLevelTab.Me.route)
        }
    }

    MainTabsShellContent(
        container = container,
        session = session,
        currentSite = currentSite,
        sites = sites,
        snackbarHostState = snackbarHostState,
        onShowMessage = onShowMessage,
        onRemoveSite = onRemoveSite,
        onAddSite = onAddSite,
        navController = navController,
        backStack = backStack,
        currentRoute = currentRoute,
        drawerState = drawerState,
        siteStatus = siteStatus,
        visibleTabs = visibleTabs,
        siteBadges = siteBadges,
        topLevelRoutes = topLevelRoutes,
        isTopLevel = isTopLevel,
        drawerGestureBlocked = drawerGestureBlocked,
        onDrawerGestureBlocked = { drawerGestureBlocked = it },
    )
}

@Composable
private fun MainTabsShellContent(
    container: AppContainer,
    session: SiteSession,
    currentSite: Site,
    sites: List<Site>,
    snackbarHostState: SnackbarHostState,
    onShowMessage: (String) -> Unit,
    onRemoveSite: (Site) -> Unit,
    onAddSite: () -> Unit,
    navController: NavHostController,
    backStack: State<NavBackStackEntry?>,
    currentRoute: String?,
    drawerState: AppDrawerState,
    siteStatus: com.newapi.ops.data.model.SiteStatus?,
    visibleTabs: List<TopLevelTab>,
    siteBadges: DrawerBadges,
    topLevelRoutes: Set<String>,
    isTopLevel: Boolean,
    drawerGestureBlocked: Boolean,
    onDrawerGestureBlocked: (Boolean) -> Unit,
) {
    val colors = AppTheme.colors
    val scope = rememberCoroutineScope()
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
                        navController.navigateToTab(tab.route)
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
        val routes = ShellRoutes(
            container, session, navController, backStack, currentSite, siteStatus, snackbarHostState,
            openDrawer, onDrawerGestureBlocked, onShowMessage, onRemoveSite, onAddSite,
        )
        MainTabGraph(navController, topLevelRoutes, routes)
    }
}

internal fun NavHostController.navigateToTab(route: String, preserveState: Boolean = true) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) {
            saveState = preserveState
        }
        launchSingleTop = true
        restoreState = preserveState
    }
}

@Composable
private fun MainTabGraph(navController: NavHostController, topLevelRoutes: Set<String>, routes: ShellRoutes) {
    val colors = AppTheme.colors
    val density = LocalDensity.current
    val tabEnterOffsetPx = with(density) { 6.dp.roundToPx() }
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
        // Keep predictive pop aligned with the horizontal pop transition. Navigation 2.10
        // otherwise defaults to scaleOut(0.7f).
        predictivePopEnterTransition = {
            slideInHorizontally(Motion.moveTween(Motion.Slow)) { width ->
                -(width * 0.24f).roundToInt()
            }
        },
        predictivePopExitTransition = {
            slideOutHorizontally(Motion.moveTween(Motion.Slow)) { width -> width }
        },
    ) {
        with(routes) {
            home()
            channels()
            tokens()
            logs()
            account()
            adminUsers()
            adminCodes()
            adminSettings()
        }
    }
}
