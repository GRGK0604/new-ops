package com.newapi.ops.ui.components

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.newapi.ops.util.runSuspendCatching
import kotlinx.coroutines.launch

/**
 * 编辑组底边与可见区域底边（键盘或吸底按钮栏的上沿）之间留出的距离。
 * 必须小于表单里相邻两组之间的最小间距（分组内是 8dp），否则下一组的标签会从底边露出半截。
 */
val KeepInViewBottomMargin: Dp = 4.dp

/**
 * 组内的输入框获得焦点时，把整个组（而不只是输入框本身）滚进可见区域，停在组的下沿再往下 [KeepInViewBottomMargin]。
 *
 * [FormTextField]（标签 + 输入框 + 下方提示 / 错误）和 [SearchField] 默认就带着它；自己拼的输入组合
 * （重定向的「请求模型输入 + 目标模型选择」、「模型名输入 + 添加按钮 + 错误提示」等）在组的外层加这个修饰符。
 * 系统默认只保证光标所在的输入框露出来，下面的说明小字和下一步要点的控件常常还压在键盘或底部保存栏下面。
 * 组套组时（外层组里有 [FormTextField]）各自请求，滚动容器取放得下的那个大的。
 *
 * 什么时候请求：组内拿到焦点时（包括键盘已经开着、焦点从别的输入框移过来），以及组内有焦点期间键盘高度的每一次变化
 * （弹出动画的每一帧）和这一组自身高度的变化（多行输入换行、提示 / 错误出现）。只打字不换行不会请求，也就不会跟用户
 * 自己的滚动较劲。请求等到下一帧再发，这时 Scaffold 已按新的键盘高度把内容区（含吸底保存栏）量好，算的是真正可见的区域。
 *
 * 组比最近的滚动容器的可见高度还高（多行大输入框写满了）时不发请求：此时整组本来就露不全，交给输入框自己的
 * 「光标进视口」，不把视口拉去对齐组的上沿或下沿，输入过程中也不会来回跳。可见高度按键盘动画的终点算，
 * 所以弹出过程中途不会先追整组、再放手。
 *
 * [requester]：这一组已有的 bring-into-view 请求器（例如校验出错时用来滚动定位的那个），传入后共用同一个，
 * 不在同一节点上再挂第二个；它由这里挂到节点上，调用方不要再挂一次。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Modifier.keepInViewWhileEditing(
    requester: BringIntoViewRequester? = null,
): Modifier {
    val ownRequester = remember { BringIntoViewRequester() }
    val shared = requester ?: ownRequester
    val group = remember { GroupGeometry() }
    var hasFocus by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val imeTarget = WindowInsets.imeAnimationTarget
    val marginPx = with(density) { KeepInViewBottomMargin.toPx() }

    LaunchedEffect(hasFocus, marginPx, shared) {
        if (!hasFocus) return@LaunchedEffect
        snapshotFlow { ime.getBottom(density) to group.height }.collect {
            withFrameNanos { }
            val coordinates = group.coordinates?.takeIf { it.isAttached } ?: return@collect
            val width = coordinates.size.width
            val height = coordinates.size.height
            if (height <= 0) return@collect
            val wanted = height + marginPx
            val viewport = coordinates.scrollViewportHeight()
            if (viewport != null) {
                // 键盘还在往上走的那一段，可见区域还会再矮这么多。
                val stillRising = (imeTarget.getBottom(density) - ime.getBottom(density)).coerceAtLeast(0)
                if (wanted > viewport - stillRising) return@collect
            }
            // 不等上一次请求完成：滚动容器会把同一目标的请求合并到正在进行的那次动画里。
            // 被后来的请求或用户滚动打断时，这个子协程以取消结束，不影响后续请求。
            launch {
                runSuspendCatching {
                    shared.bringIntoView(Rect(0f, 0f, width.toFloat(), wanted))
                }
            }
        }
    }

    return this
        .bringIntoViewRequester(shared)
        .onPlaced { group.coordinates = it }
        .onSizeChanged { group.height = it.height }
        .onFocusChanged { hasFocus = it.hasFocus }
}

/**
 * 离这一组最近的滚动容器的可见高度：沿布局链往上，第一个比它里面那层矮的节点就是裁剪内容的视口
 * （`verticalScroll` 的视口只有屏幕上那么高，里面的内容是整列的高度）。内容还没超出视口、或者不在可滚动的列里时
 * 找不到，返回 null，此时整组本来就放得下。
 */
private fun LayoutCoordinates.scrollViewportHeight(): Int? {
    var inner: LayoutCoordinates = this
    var outer = inner.parentCoordinates
    while (outer != null) {
        if (outer.size.height < inner.size.height) return outer.size.height
        inner = outer
        outer = outer.parentCoordinates
    }
    return null
}

/** 组的位置只在发请求时读取，不需要触发重组；高度变化要重新请求，所以是快照状态。 */
private class GroupGeometry {
    var coordinates: LayoutCoordinates? = null
    var height by mutableIntStateOf(0)
}
