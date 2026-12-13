package com.newapi.ops.ui.tokens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.AppSecondaryButton
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.bottomBarWindowInsets
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.MonoTextStyle
import com.newapi.ops.ui.theme.tabular
import com.newapi.ops.util.formatExpiryUntil
import com.newapi.ops.util.formatQuota

@Composable
internal fun TokenCreatedSuccessView(
    created: CreatedTokenResult,
    siteStatus: SiteStatus?,
    snackbarHostState: SnackbarHostState,
    showSnackbarHost: Boolean,
    onCopyKey: (String) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    BackHandler { onDone() }

    SubPageScaffold(
        title = "创建成功",
        modifier = modifier,
        onBack = onDone,
        snackbarHostState = snackbarHostState,
        showSnackbarHost = showSnackbarHost,
        bottomBar = {
            Surface(
                color = colors.bg,
                tonalElevation = 0.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.bottomBarWindowInsets()) {
                    HorizontalDivider(color = colors.line)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AppSecondaryButton(
                            text = "完成",
                            onClick = onDone,
                            large = true,
                            modifier = Modifier.weight(1f),
                        )
                        if (!created.fullKey.isNullOrBlank()) {
                            AppPrimaryButton(
                                text = "复制 Key",
                                onClick = { onCopyKey(created.fullKey) },
                                large = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(colors.primarySoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(28.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = "已创建令牌 ${created.name}",
                color = colors.ink,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            val quotaDesc = if (created.unlimitedQuota) {
                "无限额度"
            } else {
                "${formatQuota(created.remainQuota, siteStatus)} 额度"
            }
            Text(
                text = "$quotaDesc · ${formatExpiryUntil(created.expiredTime)}",
                color = colors.ink2,
                style = MaterialTheme.typography.bodyMedium.tabular(),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            if (!created.fullKey.isNullOrBlank()) {
                SelectionContainer {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.bg2)
                            .clickable { onCopyKey(created.fullKey) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = created.fullKey,
                                color = colors.ink,
                                style = MonoTextStyle.copy(fontSize = 13.sp, lineHeight = 20.sp),
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = "复制",
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "之后也可以在令牌列表或详情页再次查看和复制 Key。",
                    color = colors.ink3,
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                )
            } else {
                Text(
                    text = if (created.id != null) {
                        "已高亮该新建令牌，请返回令牌列表查看并复制 Key。"
                    } else {
                        "令牌列表已刷新，请返回令牌列表查看并复制 Key。"
                    },
                    color = colors.ink2,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
