package com.newapi.ops.ui.login

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.model.Site
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.SiteAvatar
import com.newapi.ops.ui.components.SiteRowLabels
import com.newapi.ops.ui.components.siteSubtitle
import com.newapi.ops.ui.theme.AppTheme

@Composable
internal fun SiteUrlStep(
    state: LoginUiState,
    savedLoggedInSites: List<Site>,
    onUrlChange: (String) -> Unit,
    onConnect: () -> Unit,
    onSelectSite: (String) -> Unit,
) {
    val colors = AppTheme.colors
    Column {
        Text(
            text = "New-API 管理端",
            color = colors.ink,
            style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "输入你的 New-API 服务地址，我们会先验证站点状态与登录方式。",
            color = colors.ink2,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(24.dp))

        FormTextField(
            value = state.urlInput,
            onValueChange = onUrlChange,
            label = "站点地址",
            placeholder = "https://api.example.com",
            hint = "支持 HTTPS 或局域网 HTTP，未写协议默认按 https:// 处理",
            enabled = !state.isLoading,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onConnect() }),
        )

        if (!state.error.isNullOrBlank()) {
            Spacer(Modifier.height(14.dp))
            NoticeBanner(text = state.error)
        }

        Spacer(Modifier.height(24.dp))
        AppPrimaryButton(
            text = "连接站点",
            onClick = onConnect,
            loading = state.isLoading,
            enabled = state.urlInput.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )

        SavedSiteChoices(savedLoggedInSites, onSelectSite)
    }
}

@Composable
private fun SavedSiteChoices(savedLoggedInSites: List<Site>, onSelectSite: (String) -> Unit) {
    val colors = AppTheme.colors
    if (savedLoggedInSites.isNotEmpty()) {
        Spacer(Modifier.height(28.dp))
        Text(
            text = "或切换到已登录站点",
            color = colors.ink3,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(start = 2.dp, bottom = 8.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            savedLoggedInSites.forEach { site ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.bg2)
                        .clickable { onSelectSite(site.id) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SiteAvatar(initial = site.initial, highlighted = false, size = 34.dp)
                    SiteRowLabels(
                        title = site.name,
                        subtitle = siteSubtitle(site),
                        titleStyle = MaterialTheme.typography.titleSmall,
                        subtitleStyle = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
