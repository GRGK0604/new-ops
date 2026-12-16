package com.newapi.ops.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.newapi.ops.util.runSuspendCatching
import kotlinx.coroutines.launch

/** 编辑组底边与可见区域底边（键盘或吸底按钮栏的上沿）之间留出的距离。 */
val KeepInViewBottomMargin: Dp = 12.dp

/**
 * 组内的输入框获得焦点时，把整个组（而不只是输入框本身）滚进可见区域，并在下方留 [bottomMargin]。
 *
 * 用在「输入框 + 紧接着要操作的东西」这样的组合上：重定向的「请求模型输入 + 目标模型选择」、
 * 「模型名输入 + 添加按钮 + 错误提示」、「带标签和提示的单行输入框」等。系统默认只保证光标所在的输入框露出来，
 * 下一步要点的控件常常还压在键盘或底部保存栏下面。
 *
 * 做法：组内有焦点期间，每当键盘高度变化（包括弹出动画的每一帧）都对整组发一次 bring-into-view 请求。
 * 请求等到下一帧再发，这时 Scaffold 已按新的键盘高度把内容区（含吸底保存栏）量好，所以算的是真正可见的区域，
 * 不会滚到保存栏后面。滚动容器对同一组的连续请求只朝一个方向追赶目标，不会来回跳。
 * 组本身比可见区域还高时不要用它（例如多行密钥输入框），否则会优先对齐组的顶部而不是光标。
 */
@Composable
fun Modifier.keepInViewWhileEditing(bottomMargin: Dp = KeepInViewBottomMargin): Modifier {
    val requester = remember { BringIntoViewRequester() }
    val size = remember { SizeHolder() }
    var hasFocus by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val marginPx = with(density) { bottomMargin.toPx() }

    LaunchedEffect(hasFocus, marginPx) {
        if (!hasFocus) return@LaunchedEffect
        snapshotFlow { ime.getBottom(density) }.collect {
            withFrameNanos { }
            val s = size.value
            if (s.height <= 0) return@collect
            // 不等上一次请求完成：滚动容器会把同一目标的请求合并到正在进行的那次动画里。
            launch {
                runSuspendCatching {
                    requester.bringIntoView(Rect(0f, 0f, s.width.toFloat(), s.height + marginPx))
                }
            }
        }
    }

    return this
        .bringIntoViewRequester(requester)
        .onSizeChanged { size.value = it }
        .onFocusChanged { hasFocus = it.hasFocus }
}

/** 尺寸只在发请求时读取，不需要触发重组。 */
private class SizeHolder {
    var value: IntSize = IntSize.Zero
}
