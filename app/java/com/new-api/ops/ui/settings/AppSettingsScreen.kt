package com.newapi.ops.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.BuildConfig
import com.newapi.ops.R
import com.newapi.ops.data.model.Site
import com.newapi.ops.ui.channels.ChannelSort
import com.newapi.ops.ui.common.TimeRange
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppSnackbarHost
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.FloatingBarScreen
import com.newapi.ops.ui.components.GlassButtonScope
import com.newapi.ops.ui.components.LocalMenuBleed
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.RadioDot
import com.newapi.ops.ui.components.SectionLabel
import com.newapi.ops.ui.theme.AppTheme
import java.io.File

private enum class SettingsPicker {
    HomeRange,
    LogRange,
    ChannelSort,
}

@Composable
fun AppSettingsScreen(
    container: AppContainer,
    activeSessionSiteId: String?,
    snackbarHostState: SnackbarHostState,
    navigationIcon: @Composable GlassButtonScope.() -> Unit,
    onSelectSite: (Site) -> Unit,
    onRemoveSite: (Site) -> Unit,
    onAddSite: () -> Unit,
    onOpenAbout: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val viewModel: AppSettingsViewModel = viewModel(factory = AppSettingsViewModel.factory(container))
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val sites by viewModel.sites.collectAsStateWithLifecycle()
    val currentSite by viewModel.currentSite.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val themeColor by viewModel.themeColor.collectAsStateWithLifecycle()
    val dynamicColor by viewModel.dynamicColor.collectAsStateWithLifecycle()
    val amoledDark by viewModel.amoledDark.collectAsStateWithLifecycle()
    val defaultHomeRangeRaw by viewModel.defaultHomeRange.collectAsStateWithLifecycle()
    val defaultLogRangeRaw by viewModel.defaultLogRange.collectAsStateWithLifecycle()
    val channelSortRaw by viewModel.channelSort.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val cacheDirs = remember(context) {
        listOfNotNull(context.cacheDir, context.externalCacheDir).distinct()
    }
    val listState = rememberLazyListState()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val defaultHomeRange = remember(defaultHomeRangeRaw) { TimeRange.fromStoredHomeDefault(defaultHomeRangeRaw) }
    val defaultLogRange = remember(defaultLogRangeRaw) { TimeRange.fromStoredLogDefault(defaultLogRangeRaw) }
    val channelSort = remember(channelSortRaw) { ChannelSort.fromStoredName(channelSortRaw) }
    val activeSite = sites.firstOrNull { it.id == activeSessionSiteId }
    val showChannelSort = activeSite == null || activeSite.isAdmin

    var siteToDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var activePicker by rememberSaveable { mutableStateOf<SettingsPicker?>(null) }
    var showResetConfirm by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel, cacheDirs) { viewModel.refreshCacheSize(cacheDirs) }

    FloatingBarScreen(
        title = "应用设置",
        listState = listState,
        navigationIcon = navigationIcon,
        snackbarHost = if (showSnackbarHost) { { AppSnackbarHost(snackbarHostState) } } else null,
        modifier = modifier,
    ) { topContentPadding ->
        CompositionLocalProvider(LocalMenuBleed provides 12.dp) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = topContentPadding + 6.dp,
                    bottom = 12.dp + navBarBottom,
                ),
            ) {
                appearanceSettings(viewModel, themeMode, themeColor, dynamicColor, amoledDark)
                siteSettings(sites, activeSessionSiteId, currentSite?.id, onSelectSite, onAddSite) { siteToDeleteId = it }
                preferenceSettings(defaultHomeRange, defaultLogRange, channelSort, showChannelSort) { activePicker = it }
                storageSettings(viewModel, uiState, cacheDirs, onShowMessage) { showResetConfirm = true }
                aboutSettings(onOpenAbout)
            }
        }
    }

    ConfirmSiteRemoval(sites, siteToDeleteId, activeSessionSiteId, onRemoveSite) { siteToDeleteId = null }
    if (showResetConfirm) {
        ResetPreferencesDialog(viewModel, onShowMessage) { showResetConfirm = false }
    }
    DefaultPicker(activePicker, viewModel, defaultHomeRange, defaultLogRange, channelSort) { activePicker = null }
}

private fun LazyListScope.preferenceSettings(
    defaultHomeRange: TimeRange,
    defaultLogRange: TimeRange,
    channelSort: ChannelSort,
    showChannelSort: Boolean,
    onPick: (SettingsPicker) -> Unit,
) {
    item(key = "sec_prefs", contentType = "header") {
        SectionLabel("默认偏好", horizontalPadding = 0.dp)
    }

    item(key = "pref_home_range", contentType = "menu") {
        MenuRow(
            title = "概览默认时段",
            trailingText = defaultHomeRange.chipLabel,
            showChevron = true,
            onClick = { onPick(SettingsPicker.HomeRange) },
        )
    }

    item(key = "pref_log_range", contentType = "menu") {
        MenuRow(
            title = "日志默认时段",
            trailingText = defaultLogRange.chipLabel,
            showChevron = true,
            onClick = { onPick(SettingsPicker.LogRange) },
        )
    }

    if (showChannelSort) {
        item(key = "pref_channel_sort", contentType = "menu") {
            MenuRow(
                title = "渠道默认排序",
                trailingText = channelSort.label,
                showChevron = true,
                onClick = { onPick(SettingsPicker.ChannelSort) },
            )
        }
    }
}

private fun LazyListScope.storageSettings(
    viewModel: AppSettingsViewModel,
    uiState: AppSettingsState,
    cacheDirs: List<File>,
    onShowMessage: (String) -> Unit,
    onReset: () -> Unit,
) {
    item(key = "sec_storage", contentType = "header") {
        SectionLabel("数据与存储", horizontalPadding = 0.dp)
    }

    item(key = "clear_cache", contentType = "menu") {
        val cacheBytes = uiState.cacheSizeBytes
        val trailing = when {
            uiState.isClearingCache -> "清理中…"
            cacheBytes != null -> formatCacheSize(cacheBytes)
            else -> "计算中…"
        }
        MenuRow(
            title = "清除缓存",
            subtitle = "清理本地临时文件与内存中的站点状态缓存",
            trailingText = trailing,
            onClick = {
                if (!uiState.isClearingCache) {
                    viewModel.clearCache(cacheDirs) { freed ->
                        val msg = if (freed > 0L) {
                            "已清除本地缓存（释放 ${formatCacheSize(freed)}）"
                        } else {
                            "已清除本地缓存"
                        }
                        onShowMessage(msg)
                    }
                }
            },
        )
    }

    item(key = "reset_prefs", contentType = "menu") {
        MenuRow(
            title = "恢复默认设置",
            subtitle = "重置外观与默认偏好，不会删除已保存站点",
            onClick = onReset,
        )
    }
}

private fun LazyListScope.aboutSettings(onOpenAbout: () -> Unit) {
    item(key = "sec_about", contentType = "header") {
        SectionLabel("关于", horizontalPadding = 0.dp)
    }

    item(key = "about_entry", contentType = "menu") {
        MenuRow(
            title = "关于 ${stringResource(R.string.app_name)}",
            trailingText = "v${BuildConfig.VERSION_NAME}",
            showChevron = true,
            onClick = onOpenAbout,
        )
    }

    item(key = "footer", contentType = "footer") {
        Text(
            text = "${stringResource(R.string.app_name)} · v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            color = AppTheme.colors.ink3,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp, bottom = 16.dp),
        )
    }
}

@Composable
private fun ResetPreferencesDialog(
    viewModel: AppSettingsViewModel,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ConfirmDialog(
        title = "恢复默认设置",
        message = "确定要将主题模式、主题色、莫奈取色与默认偏好恢复为初始值吗？已保存的站点和登录状态不会被删除。",
        confirmText = "恢复默认",
        onConfirm = {
            onDismiss()
            viewModel.resetPreferences()
            onShowMessage("已恢复默认应用设置")
        },
        onDismiss = onDismiss,
    )
}

@Composable
private fun DefaultPicker(
    activePicker: SettingsPicker?,
    viewModel: AppSettingsViewModel,
    defaultHomeRange: TimeRange,
    defaultLogRange: TimeRange,
    channelSort: ChannelSort,
    onDismiss: () -> Unit,
) {
    when (activePicker) {
        SettingsPicker.HomeRange -> RadioOptionSheet(
            title = "概览默认时段",
            subtitle = "重新打开应用或切换站点后作为默认时段生效",
            options = TimeRange.HomeDefaultPresets,
            selected = defaultHomeRange,
            labelOf = { it.chipLabel },
            onSelect = viewModel::setDefaultHomeRange,
            onDismiss = onDismiss,
        )
        SettingsPicker.LogRange -> RadioOptionSheet(
            title = "日志默认时段",
            subtitle = "重新打开应用或切换站点后作为默认时段生效",
            options = TimeRange.LogDefaultPresets,
            selected = defaultLogRange,
            labelOf = { it.chipLabel },
            onSelect = viewModel::setDefaultLogRange,
            onDismiss = onDismiss,
        )
        SettingsPicker.ChannelSort -> RadioOptionSheet(
            title = "渠道默认排序",
            subtitle = "重新打开应用或切换站点后作为默认排序生效",
            options = ChannelSort.entries,
            selected = channelSort,
            labelOf = { it.label },
            onSelect = viewModel::setChannelSort,
            onDismiss = onDismiss,
        )
        null -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> RadioOptionSheet(
    title: String,
    subtitle: String,
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = title,
        subtitle = subtitle,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            options.forEach { option ->
                MenuRow(
                    title = labelOf(option),
                    trailing = { RadioDot(selected = option == selected) },
                    onClick = {
                        onSelect(option)
                        close()
                    },
                )
            }
        }
    }
}
