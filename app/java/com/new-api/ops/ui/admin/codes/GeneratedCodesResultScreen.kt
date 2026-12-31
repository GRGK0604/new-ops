package com.newapi.ops.ui.admin.codes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.data.model.GeneratedCodesResult
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.AppSecondaryButton
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.bottomBarWindowInsets
import com.newapi.ops.ui.components.rememberLastNonNull
import com.newapi.ops.ui.components.showCopiedMessage
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.FormHintStyle
import com.newapi.ops.ui.theme.MonoTextStyle
import com.newapi.ops.ui.theme.tabular
import com.newapi.ops.util.copyToClipboard
import com.newapi.ops.util.formatQuota
import kotlinx.coroutines.launch

@Composable
fun GeneratedCodesResultScreen(
    result: GeneratedCodesResult?,
    siteStatus: SiteStatus?,
    snackbarHostState: SnackbarHostState,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val scrollState = rememberScrollState()
    val scrolled by remember(scrollState) { derivedStateOf { scrollState.value > 4 } }
    val active = rememberLastNonNull(result)

    LaunchedEffect(active) {
        if (active == null) onDone()
    }

    BackHandler { onDone() }

    SubPageScaffold(
        title = "生成结果",
        modifier = modifier,
        onBack = onDone,
        scrolled = scrolled,
        snackbarHostState = snackbarHostState,
        showSnackbarHost = showSnackbarHost,
        bottomBar = if (active != null) {
            {
                GeneratedCodeActions(active, snackbarHostState, onDone)
            }
        } else {
            null
        },
    ) { innerPadding ->
        if (active != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(scrollState)
                    .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                GeneratedCodeSummary(active, siteStatus)
                GeneratedCodeList(active)
            }
        }
    }
}

@Composable
private fun GeneratedCodeActions(
    active: GeneratedCodesResult,
    snackbarHostState: SnackbarHostState,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = AppTheme.colors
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
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppSecondaryButton(
                    text = "完成",
                    onClick = onDone,
                    large = true,
                    modifier = Modifier.weight(1f),
                )
                AppPrimaryButton(
                    text = "复制全部",
                    icon = Icons.Outlined.ContentCopy,
                    onClick = {
                        val joined = active.codes.joinToString("\n")
                        copyToClipboard(context, "兑换码列表", joined, sensitive = true)
                        scope.launch {
                            snackbarHostState.showCopiedMessage("已复制 ${active.codes.size} 个兑换码")
                        }
                    },
                    large = true,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun GeneratedCodeSummary(active: GeneratedCodesResult, siteStatus: SiteStatus?) {
    val colors = AppTheme.colors
    val complete = active.warning == null
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(if (complete) colors.primarySoft else colors.critSoft),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (complete) Icons.Default.Check else Icons.Default.Warning,
            contentDescription = null,
            tint = if (complete) colors.primary else colors.crit,
            modifier = Modifier.size(30.dp),
        )
    }
    Spacer(Modifier.height(12.dp))
    Text(
        text = if (complete) "已生成 ${active.codes.size} 个兑换码"
        else "申请 ${active.requestedCount} 个，收到 ${active.codes.size} 个兑换码",
        color = colors.ink,
        style = MaterialTheme.typography.titleLarge.copy(
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(4.dp))
    Text(
        text = "每个 ${formatQuota(active.quota, siteStatus)} · 「${active.name}」",
        color = colors.ink2,
        style = MaterialTheme.typography.bodyMedium.tabular(),
        textAlign = TextAlign.Center,
    )
    active.warning?.let { warning ->
        Text(
            text = "$warning。请先保存下方兑换码，核对列表后再补充生成。",
            color = colors.crit,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
    Spacer(Modifier.height(20.dp))
}

@Composable
private fun GeneratedCodeList(active: GeneratedCodesResult) {
    val colors = AppTheme.colors
    SelectionContainer {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(colors.bg2)
                .padding(14.dp),
        ) {
            Text(
                text = active.codes.joinToString("\n"),
                color = colors.ink,
                style = MonoTextStyle.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 21.sp,
                ),
            )
        }
    }
    Text(
        text = "每行一个，兑换一次后自动失效。",
        color = colors.ink3,
        style = FormHintStyle,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 2.dp, top = 6.dp),
    )
}
