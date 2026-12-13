package com.newapi.ops.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.theme.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val SheetTitleStyle = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 24.sp)
private val SheetSubtitleStyle = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp)

/**
 * 弹层内容作用域：内容放在一个 Column 里，提供 [close] 和常用的 Column 修饰符。
 *
 * 规则：改变列表的操作（排序、筛选、应用）先直接执行，再 `close()`，列表在弹层下滑时更新；
 * 会打开新一层或跳转页面的操作放进 `close { … }`，等弹层收完再执行。
 */
@Stable
@OptIn(ExperimentalMaterial3Api::class)
class AppSheetScope internal constructor(
    private val column: ColumnScope,
    private val scope: CoroutineScope,
    private val sheetState: SheetState,
    private val onDismissRequest: State<() -> Unit>,
) {
    // 不直接实现 ColumnScope：它带 @LayoutScopeMarker，会让嵌套 Row / Column 里无法隐式调用 close()。
    fun Modifier.weight(weight: Float, fill: Boolean = true): Modifier = with(column) { weight(weight, fill) }

    fun Modifier.align(alignment: Alignment.Horizontal): Modifier = with(column) { align(alignment) }

    private var closing = false

    /** 先播放下滑（`sheetState.hide()`），收完再移出组合并执行 [after]。 */
    fun close(after: () -> Unit = {}) {
        if (closing) return
        closing = true
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            if (sheetState.isVisible) {
                // 下滑被手势打断，弹层仍在：允许再次关闭。
                closing = false
            } else {
                onDismissRequest.value()
                after()
            }
        }
    }
}

/**
 * 把弹层接到宿主 ViewModel 的 [SheetSubmitState] 上：弹层出现时清掉上一次遗留的错误（[onClearError]）；
 * 之后 `closeSeq` 每递增一次（提交成功）就收起弹层，收完再执行 [afterClose]。
 */
@Composable
fun AppSheetScope.SubmitStateEffect(
    state: SheetSubmitState,
    onClearError: () -> Unit,
    afterClose: () -> Unit = {},
) {
    val openedAt = remember { state.closeSeq }
    LaunchedEffect(Unit) {
        if (!state.isSubmitting) onClearError()
    }
    val currentAfter by rememberUpdatedState(afterClose)
    LaunchedEffect(state.closeSeq) {
        if (state.closeSeq != openedAt) close { currentAfter() }
    }
}

/**
 * 原型 `.sheet`：顶部抓手 + 标题固定，下面是内容区；最高 `窗口高度 - 64dp`。
 * [tall] 对应 `.sheet.tall`：固定为最高高度，内容区可用 `Modifier.weight(1f)` 填满剩余空间。
 * 弹层内的 [MenuRow] 自动外扩 8dp，文字与标题左缘对齐（`.sheet .menu { margin: 0 -8px }`）。
 *
 * 进出场沿用 Material3 的 300ms tween（遮罩 300ms 渐变与原型一致；位移曲线是 M3 内置的 FastOutSlowIn，无法替换）。
 */
/**
 * 弹层内的列表滚到底后，剩下的向上滚动量和向上的 fling 速度不再交给弹层本身。
 * 弹层已经在最高位置，它收到这部分量只会把自己往上推、再弹回锚点；
 * 用力向上甩列表时这一来一回会持续抖动（列表到底后整个弹层上下来回晃）。
 * 向下的剩余量照常交给弹层，列表在顶部时继续下拉仍可以拖动关闭。
 */
private val SheetContentScrollBarrier = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (available.y < 0f) Offset(0f, available.y) else Offset.Zero

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        if (available.y < 0f) Velocity(0f, available.y) else Velocity.Zero
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    tall: Boolean = false,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    content: @Composable AppSheetScope.() -> Unit,
) {
    val colors = AppTheme.colors
    val scope = rememberCoroutineScope()
    val currentOnDismiss = rememberUpdatedState(onDismissRequest)
    val density = LocalDensity.current
    val windowHeightPx = LocalWindowInfo.current.containerSize.height
    val maxHeight = remember(windowHeightPx, density) {
        with(density) { windowHeightPx.toDp() } - 64.dp
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        // 注意：高度限制不能放在 ModalBottomSheet 的 modifier 上，它会被当成拖拽锚点的计算范围。
        modifier = modifier,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        containerColor = colors.bg,
        contentColor = colors.ink,
        scrimColor = colors.scrim,
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(32.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors.lineStrong),
                )
            }
        },
    ) {
        // 弹层整体最高 `窗口高度 - 64dp`：扣掉抓手区 24dp 和 M3 在底部加的导航栏内边距。
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val bodyMax = maxHeight - 24.dp - navBottom
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .nestedScroll(SheetContentScrollBarrier)
                .heightIn(max = bodyMax)
                .then(if (tall) Modifier.height(bodyMax) else Modifier),
        ) {
        if (!title.isNullOrBlank() || !subtitle.isNullOrBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 4.dp),
            ) {
                if (!title.isNullOrBlank()) {
                    Text(text = title, color = colors.ink, style = SheetTitleStyle)
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(text = subtitle, color = colors.ink2, style = SheetSubtitleStyle)
                }
            }
        }
        CompositionLocalProvider(LocalMenuBleed provides 8.dp) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = tall)
                    .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp),
            ) {
                val sheetScope = remember(this, sheetState) { AppSheetScope(this, scope, sheetState, currentOnDismiss) }
                sheetScope.content()
            }
        }
        }
    }
}
