package com.newapi.ops.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/**
 * 点空白处收起输入法：一次没有任何控件接走的轻点，让焦点离开输入框，键盘随之收起。
 *
 * 挂在一个窗口内容的根上（Activity 的内容根、[AppBottomSheet] 的内容根），全应用只这两处。
 * 顶栏搜索框也一样只失焦收键盘，搜索栏和关键词保留。
 */
@Composable
fun Modifier.dismissKeyboardOnBlankTap(): Modifier {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    return onBlankTap {
        focusManager.clearFocus(force = true)
        keyboard?.hide()
    }
}

/**
 * 「轻点空白」：按下到抬起都没有被任何子节点消费、移动不超过触控阈值、按住短于长按时长、单指，才算一次。
 *
 * 它在子节点之后（Main 阶段的最外层）看这次手势，自己从不消费事件，所以：
 * - 按钮、胶囊、列表行、输入框等可交互元素照常处理这次点击（它们按下或抬起时会消费事件），这里看到已消费就不动；
 * - 拖动（滚动、抽屉、下拉刷新）超过触控阈值、按住超过长按时长（长按多选）或多指触摸都不算点击。
 *
 * 遮罩的「点空白关闭」也用它而不是 `detectTapGestures`：后者不看位移，按在遮罩上滑走再抬手也会被当成点击。
 */
@Composable
fun Modifier.onBlankTap(onTap: () -> Unit): Modifier {
    val currentOnTap by rememberUpdatedState(onTap)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
            var claimed = down.isConsumed
            val slop = viewConfiguration.touchSlop
            val longPressMillis = viewConfiguration.longPressTimeoutMillis
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                if (event.changes.any { it.id != down.id && it.pressed }) claimed = true
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (change.isConsumed) claimed = true
                if ((change.position - down.position).getDistance() > slop) claimed = true
                if (!change.pressed) {
                    val quick = change.uptimeMillis - down.uptimeMillis < longPressMillis
                    if (!claimed && quick) currentOnTap()
                    break
                }
            }
        }
    }
}
