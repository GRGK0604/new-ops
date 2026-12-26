package com.newapi.ops.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.newapi.ops.BuildConfig
import com.newapi.ops.R
import com.newapi.ops.data.model.Site
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.DetailKeyValueRow
import com.newapi.ops.ui.components.LocalMenuBleed
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.SectionLabel
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.rememberIsScrolled
import com.newapi.ops.ui.components.showCopiedMessage
import com.newapi.ops.ui.components.showMessage
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.MonoTextStyle
import com.newapi.ops.util.copyToClipboard
import kotlinx.coroutines.launch

object AppAboutInfo {
    const val APP_SUBTITLE = "New-API 安卓管理客户端"
    const val DEVELOPER = "@一个大核桃"
    const val GITHUB_URL = "https://github.com/GRGK0604/new-ops"
    const val LICENSE_NAME = "AGPL-3.0"
    const val LICENSE_URL = "$GITHUB_URL/blob/main/LICENSE"
}

@Composable
fun AboutScreen(
    currentSite: Site?,
    siteStatus: SiteStatus?,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val context = LocalContext.current
    val appName = stringResource(R.string.app_name)
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val scrolled = listState.rememberIsScrolled()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val versionText = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

    fun copyText(label: String, text: String) {
        copyToClipboard(context, label, text)
        scope.launch { snackbarHostState.showCopiedMessage("已复制$label") }
    }

    fun openExternalUrl(label: String, url: String) {
        val opened = runCatching { uriHandler.openUri(url) }.isSuccess
        if (!opened) {
            copyToClipboard(context, label, url)
            scope.launch { snackbarHostState.showMessage("无法打开浏览器，已复制$label") }
        }
    }

    SubPageScaffold(
        title = "关于",
        modifier = modifier,
        onBack = onBack,
        scrolled = scrolled,
        snackbarHostState = snackbarHostState,
        showSnackbarHost = showSnackbarHost,
    ) { innerPadding ->
        CompositionLocalProvider(LocalMenuBleed provides 12.dp) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 20.dp,
                    bottom = 24.dp + navBarBottom,
                ),
            ) {
                item(key = "hero", contentType = "hero") {
                    AboutHeader(appName, versionText) { copyText("版本号", "$appName $versionText") }
                }
                appInfoItems(appName, versionText, ::copyText, ::openExternalUrl)

                if (currentSite != null) {
                    val siteVersion = siteStatus?.version?.ifBlank { currentSite.version } ?: currentSite.version
                    item(key = "sec_site", contentType = "header") {
                        SectionLabel("当前站点", horizontalPadding = 0.dp)
                    }
                    item(key = "site_info", contentType = "kv") {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            DetailKeyValueRow("站点名称", currentSite.name)
                            DetailKeyValueRow("站点地址", currentSite.hostLabel, mono = true)
                            DetailKeyValueRow("服务端版本", siteVersion.ifBlank { "未知" }, mono = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutHeader(appName: String, versionText: String, onCopyVersion: () -> Unit) {
    val colors = AppTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(60.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(colors.primary),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "N",
                color = colors.onPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = appName,
            color = colors.ink,
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = AppAboutInfo.APP_SUBTITLE,
            color = colors.ink2,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(colors.bg2)
                .clickable(role = Role.Button, onClick = onCopyVersion)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(
                text = versionText,
                color = colors.ink2,
                style = MonoTextStyle.copy(fontSize = 12.sp),
            )
        }
    }
}

private fun LazyListScope.appInfoItems(
    appName: String,
    versionText: String,
    copyText: (String, String) -> Unit,
    openExternalUrl: (String, String) -> Unit,
) {
    item(key = "sec_app", contentType = "header") {
        SectionLabel("软件信息", topPadding = 24.dp, horizontalPadding = 0.dp)
    }

    item(key = "version", contentType = "menu") {
        MenuRow(
            title = "软件版本号",
            icon = Icons.Outlined.Info,
            trailingText = versionText,
            onClick = { copyText("版本号", "$appName $versionText") },
        )
    }

    item(key = "developer", contentType = "menu") {
        MenuRow(
            title = "原作者",
            icon = Icons.Outlined.Person,
            trailingText = AppAboutInfo.DEVELOPER,
            onClick = { copyText("原作者名称", AppAboutInfo.DEVELOPER) },
        )
    }

    item(key = "github", contentType = "menu") {
        MenuRow(
            title = "GitHub 地址",
            subtitle = AppAboutInfo.GITHUB_URL,
            icon = Icons.Outlined.Code,
            trailing = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { copyText("GitHub 地址", AppAboutInfo.GITHUB_URL) },
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "复制 GitHub 地址",
                            tint = AppTheme.colors.ink3,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = "在浏览器中打开",
                        tint = AppTheme.colors.ink3,
                        modifier = Modifier.size(18.dp),
                    )
                }
            },
            onClick = { openExternalUrl("GitHub 地址", AppAboutInfo.GITHUB_URL) },
        )
    }

    item(key = "license", contentType = "menu") {
        MenuRow(
            title = "开源协议",
            icon = Icons.Outlined.Description,
            trailingText = AppAboutInfo.LICENSE_NAME,
            showChevron = true,
            onClick = { openExternalUrl("开源协议链接", AppAboutInfo.LICENSE_URL) },
        )
    }
}
