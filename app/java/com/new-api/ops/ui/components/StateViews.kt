package com.newapi.ops.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import kotlinx.coroutines.flow.first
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
                if (enter.skeletonVisible()) {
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
    val scope = rememberCoroutineScope()
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    var closing by remember { mutableStateOf(false) }
    fun closeThen(action: () -> Unit) {
        if (closing) return
        closing = true
        visible.targetState = false
        scope.launch {
            snapshotFlow { visible.isIdle && !visible.currentState }.first { it }
            action()
        }
    }

    Dialog(
        onDismissRequest = { closeThen(onDismiss) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        TransparentDialogWindow()
        val transition = rememberTransition(visible, label = "confirm_dialog")
        val scrimAlpha by transition.animateFloat(
            transitionSpec = { if (targetState) Motion.standardTween(Motion.Medium) else Motion.fadeOutFast() },
            label = "dialog_scrim",
        ) { if (it) 1f else 0f }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind { drawRect(colors.scrim, alpha = scrimAlpha) }
                // Only a tap on the scrim cancels: a swipe across it, or one that ends on the card, does not.
                .onBlankTap { closeThen(onDismiss) }
                .padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            transition.AnimatedVisibility(
                visible = { it },
                enter = scaleIn(Motion.enterTween(Motion.Medium), initialScale = 0.94f) +
                    fadeIn(Motion.standardTween(Motion.Medium)),
                exit = scaleOut(Motion.exitTween(Motion.Fast), targetScale = 0.94f) + fadeOut(Motion.fadeOutFast()),
            ) {
                ConfirmDialogContent(title, message, confirmText, cancelText, danger, ::closeThen, onConfirm, onDismiss)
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
private fun TransparentDialogWindow() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect {
        window?.setDimAmount(0f)
        window?.setWindowAnimations(0)
    }
}

@Composable
private fun ConfirmDialogContent(
    title: String,
    message: String,
    confirmText: String,
    cancelText: String,
    danger: Boolean,
    closeThen: (() -> Unit) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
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
