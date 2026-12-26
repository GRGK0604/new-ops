package com.newapi.ops.ui.components

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.newapi.ops.ui.common.ClipboardCopy
import com.newapi.ops.ui.common.UiAction
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.util.copyToClipboard
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val DialogTitleStyle = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp)
private val DialogBodyStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
private val DialogActionStyle = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp)

@Composable
fun EmptyState(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = AppTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = title,
            color = colors.ink,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
        )
        if (!description.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = description,
                color = colors.ink2,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Spacer(Modifier.height(18.dp))
            AppSecondaryButton(text = actionLabel, onClick = onAction)
        }
    }
}

@Composable
fun ErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "加载失败",
) {
    EmptyState(
        title = title,
        description = message,
        actionLabel = "重试",
        onAction = onRetry,
        modifier = modifier,
    )
}

/** 提交的快照确定后，直到服务器返回前禁止继续改动表单或退出。 */
@Composable
fun SavingDialog() {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Surface(shape = RoundedCornerShape(20.dp)) {
            Row(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                Text("正在保存…", style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefreshableContent(
    isLoading: Boolean,
    isRefreshing: Boolean,
    error: String?,
    isEmpty: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit = onRefresh,
    topContentPadding: Dp = 0.dp,
    skeleton: @Composable (exit: ListEnterAnimation?) -> Unit = { SkeletonList(exit = it) },
    emptyContent: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val pullState = rememberPullToRefreshState()
    val enter = rememberListEnterAnimation(isLoading, hasContent = !isEmpty)
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        state = pullState,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pullState,
                isRefreshing = isRefreshing,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topContentPadding),
            )
        },
        modifier = modifier.fillMaxSize(),
    ) {
        when {
            isLoading -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = topContentPadding),
            ) {
                item(key = "skeleton", contentType = "skeleton") { skeleton(null) }
            }
            error != null && isEmpty -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = topContentPadding),
            ) {
                item(key = "error", contentType = "error") { ErrorState(message = error, onRetry = onRetry) }
            }
            isEmpty && emptyContent != null -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = topContentPadding),
            ) {
                item(key = "empty", contentType = "empty") { emptyContent() }
            }
            else -> {
                CompositionLocalProvider(LocalListEnter provides enter) { content() }
                // 首屏数据到达：骨架留在上层，与同序号的真实行 / 区块逐个交叉过渡，播完移除。
                if (!enter.isSettled) {
                    Box(Modifier.padding(top = topContentPadding)) { skeleton(enter) }
                }
            }
        }
    }
}

@Composable
fun LoadMoreErrorFooter(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onRetry)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "${message.ifBlank { "加载更多失败" }} · 点此重试",
            color = colors.primary,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/**
 * 原型 `.dialog`：最宽 312dp、24dp 圆角、22/22/14 内边距；打开时 scale(.94→1) + 淡入（200ms），
 * 点遮罩 / 返回 / 按钮先用 t1 淡出再回调。只有轻点遮罩算「点空白取消」（[onBlankTap]），在遮罩上滑动不算。
 */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String = "确定",
    cancelText: String = "取消",
    danger: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    var closing by remember { mutableStateOf(false) }
    fun closeThen(action: () -> Unit) {
        if (closing) return
        closing = true
        visible.targetState = false
        scope.launch {
            val waitMs = Motion.effectiveDelay(context, Motion.Fast.toLong())
            if (waitMs > 0L) delay(waitMs)
            action()
        }
    }

    Dialog(
        onDismissRequest = { closeThen(onDismiss) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setDimAmount(0f)
            window?.setWindowAnimations(0)
        }
        val scrimAlpha by animateFloatAsState(
            targetValue = if (visible.targetState) 1f else 0f,
            animationSpec = if (visible.targetState) Motion.standardTween(Motion.Medium) else Motion.fadeOutFast(),
            label = "dialog_scrim",
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind { drawRect(colors.scrim, alpha = scrimAlpha) }
                // Only a tap on the scrim cancels: a swipe across it, or one that ends on the card, does not.
                .onBlankTap { closeThen(onDismiss) }
                .padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(
                visibleState = visible,
                enter = scaleIn(Motion.enterTween(Motion.Medium), initialScale = 0.94f) +
                    fadeIn(Motion.standardTween(Motion.Medium)),
                exit = scaleOut(Motion.exitTween(Motion.Fast), targetScale = 0.94f) + fadeOut(Motion.fadeOutFast()),
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 312.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(colors.bg)
                        .pointerInput(Unit) { detectTapGestures { } }
                        .padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 14.dp),
                ) {
                    Text(text = title, color = colors.ink, style = DialogTitleStyle)
                    Spacer(Modifier.height(8.dp))
                    Text(text = message, color = colors.ink2, style = DialogBodyStyle)
                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    ) {
                        DialogAction(cancelText, colors.primary) { closeThen(onDismiss) }
                        DialogAction(confirmText, if (danger) colors.crit else colors.primary) { closeThen(onConfirm) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DialogAction(text: String, color: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, color = color, style = DialogActionStyle)
    }
}

/**
 * Prototype `.snack` toast: enter `translateY(12dp) + opacity` (200ms EaseEmphasized / EaseStandard),
 * exit t1 EaseExit + t1 fade,
 * elevated bottom clearance (`84dp` when FAB or selection bar is visible, else `16dp`, animated 200ms).
 */
@Composable
fun AppSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    consumeNavigationBars: Boolean = true,
) {
    val colors = AppTheme.colors
    val density = LocalDensity.current
    val current = hostState.currentSnackbarData
    var displayed by remember { mutableStateOf<SnackbarData?>(null) }
    if (current != null) {
        displayed = current
    }

    val targetBottom = when {
        elevated -> 84.dp
        !consumeNavigationBars -> 12.dp
        else -> 16.dp
    }
    val bottomPadding by animateDpAsState(
        targetValue = targetBottom,
        animationSpec = Motion.enterTween(Motion.Medium),
        label = "snack_bottom",
    )
    val slideOffsetPx = with(density) { 12.dp.roundToPx() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(if (consumeNavigationBars) Modifier.navigationBarsPadding() else Modifier)
            .padding(start = 12.dp, end = 12.dp, bottom = bottomPadding),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = current != null,
            enter = slideInVertically(Motion.enterTween(Motion.Medium)) { slideOffsetPx } +
                fadeIn(Motion.standardTween(Motion.Medium)),
            exit = slideOutVertically(Motion.exitTween(Motion.Fast)) { slideOffsetPx } +
                fadeOut(Motion.fadeOutFast()),
        ) {
            val data = displayed ?: return@AnimatedVisibility
            val actionLabel = data.visuals.actionLabel
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.inverse,
                contentColor = colors.onInverse,
                shadowElevation = 8.dp,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 46.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = data.visuals.message,
                        color = colors.onInverse,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 8.dp),
                    )
                    if (actionLabel != null) {
                        Box(
                            modifier = Modifier
                                .height(38.dp)
                                .clip(RoundedCornerShape(19.dp))
                                .clickable(role = Role.Button) { data.performAction() }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = actionLabel,
                                color = colors.inversePrimary,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MessageEffect(
    message: UiMessage?,
    snackbarHostState: SnackbarHostState,
    onConsume: (Long) -> Unit,
    onAction: (UiAction) -> Unit = {},
) {
    LaunchedEffect(message?.id) {
        val msg = message ?: return@LaunchedEffect
        try {
            val result = snackbarHostState.showMessage(
                message = msg.text,
                actionLabel = msg.actionLabel,
            )
            val action = msg.action
            if (result == SnackbarResult.ActionPerformed && action != null) {
                onAction(action)
            }
        } finally {
            onConsume(msg.id)
        }
    }
}

@Composable
fun ClipboardEffect(
    copy: ClipboardCopy?,
    snackbarHostState: SnackbarHostState,
    onConsume: (Long) -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(copy?.id) {
        val ev = copy ?: return@LaunchedEffect
        try {
            copyToClipboard(context, ev.label, ev.text, sensitive = ev.sensitive)
            snackbarHostState.showCopiedMessage(ev.message)
        } finally {
            onConsume(ev.id)
        }
    }
}

/** Android 13 起系统会弹出剪贴板提示，App 不再重复显示「已复制」；更低版本照常显示。 */
suspend fun SnackbarHostState.showCopiedMessage(message: String) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) showMessage(message)
}

/**
 * Displays a snackbar with prototype durations: 2600ms without action, 5000ms with action.
 */
suspend fun SnackbarHostState.showMessage(
    message: String,
    actionLabel: String? = null,
    durationMs: Long = if (actionLabel != null) 5000L else 2600L,
): SnackbarResult = coroutineScope {
    currentSnackbarData?.dismiss()
    val timer = launch {
        delay(durationMs)
        currentSnackbarData?.dismiss()
    }
    try {
        showSnackbar(
            message = message,
            actionLabel = actionLabel,
            duration = SnackbarDuration.Indefinite,
        )
    } finally {
        timer.cancel()
    }
}
