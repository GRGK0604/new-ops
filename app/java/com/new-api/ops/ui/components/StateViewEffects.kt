package com.newapi.ops.ui.components

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.common.ClipboardCopy
import com.newapi.ops.ui.common.UiAction
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.util.copyToClipboard
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AppSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    consumeNavigationBars: Boolean = true,
) {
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
            SnackbarMessage(data)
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

@Composable
private fun SnackbarMessage(data: SnackbarData) {
    val colors = AppTheme.colors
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
