package com.newapi.ops.ui.nav

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.Site
import com.newapi.ops.data.model.SiteStatus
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
import com.newapi.ops.ui.components.DrawerMenuButton
import com.newapi.ops.ui.home.HomeScreen
import com.newapi.ops.ui.logs.AuditDetailScreen
import com.newapi.ops.ui.logs.LogDetailScreen
import com.newapi.ops.ui.logs.LogsScreen
import com.newapi.ops.ui.logs.LogsViewModel
import com.newapi.ops.ui.me.MeScreen
import com.newapi.ops.ui.me.security.AccountSecurityScreen
import com.newapi.ops.ui.settings.AboutScreen
import com.newapi.ops.ui.settings.AppSettingsScreen
import com.newapi.ops.ui.tokens.TokenDetailScreen
import com.newapi.ops.ui.tokens.TokenFormScreen
import com.newapi.ops.ui.tokens.TokensScreen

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

internal val ADMIN_ROUTES = setOf(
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
internal val ROOT_ROUTES = setOf(ROUTE_ADMIN_PRICING, ROUTE_ADMIN_SYSTEM)

internal class ShellRoutes(
    private val container: AppContainer,
    private val session: SiteSession,
    private val navController: NavHostController,
    backStack: State<NavBackStackEntry?>,
    private val currentSite: Site,
    private val siteStatus: SiteStatus?,
    private val snackbarHostState: SnackbarHostState,
    private val openDrawer: () -> Unit,
    private val blockDrawerGesture: (Boolean) -> Unit,
    private val showGlobalMessage: (String) -> Unit,
    private val onRemoveSite: (Site) -> Unit,
    private val onAddSite: () -> Unit,
) {
    private val navBackStackEntry by backStack
    private val currentRoute get() = navBackStackEntry?.destination?.route

    fun NavGraphBuilder.home() {
        composable(TopLevelTab.Home.route) {
            HomeScreen(
                container = container,
                session = session,
                snackbarHostState = snackbarHostState,
                onOpenDrawer = openDrawer,
                onBlockDrawerGesture = blockDrawerGesture,
                showSnackbarHost = currentRoute == TopLevelTab.Home.route || currentRoute == null,
            )
        }
    }

    fun NavGraphBuilder.channels() {
        composable(TopLevelTab.Channels.route) {
            ChannelsScreen(
                container = container,
                session = session,
                snackbarHostState = snackbarHostState,
                onOpenDrawer = openDrawer,
                onBlockDrawerGesture = blockDrawerGesture,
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
                    navController.navigateToTab(TopLevelTab.Logs.route, preserveState = false)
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
    }

    fun NavGraphBuilder.tokens() {
        composable(TopLevelTab.Tokens.route) {
            TokensScreen(
                container = container,
                session = session,
                snackbarHostState = snackbarHostState,
                onOpenDrawer = openDrawer,
                onBlockDrawerGesture = blockDrawerGesture,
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
                    navController.navigateToTab(TopLevelTab.Logs.route, preserveState = false)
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
    }

    fun NavGraphBuilder.logs() {
        composable(TopLevelTab.Logs.route) {
            LogsScreen(
                container = container,
                session = session,
                snackbarHostState = snackbarHostState,
                onOpenDrawer = openDrawer,
                onBlockDrawerGesture = blockDrawerGesture,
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
    }

    fun NavGraphBuilder.account() {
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
                onOpenAppSettings = { navController.navigateToTab(TopLevelTab.Settings.route) },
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
    }

    fun NavGraphBuilder.adminUsers() {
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
    }

    fun NavGraphBuilder.adminCodes() {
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
    }

    fun NavGraphBuilder.adminSettings() {
        subScreen(ROUTE_ADMIN_GROUPS) { entry ->
            GroupsScreen(
                container = container,
                session = session,
                snackbarHostState = snackbarHostState,
                showSnackbarHost = navBackStackEntry?.id == entry.id,
                onBack = { navController.popBackStack() },
                onViewChannels = { groupName ->
                    session.requestChannelGroupFilter(group = groupName)
                    navController.navigateToTab(TopLevelTab.Channels.route, preserveState = false)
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
