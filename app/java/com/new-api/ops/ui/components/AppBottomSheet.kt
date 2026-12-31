package com.newapi.ops.ui.components

import android.graphics.Color as AndroidColor
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val SheetTitleStyle = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 24.sp)
private val SheetSubtitleStyle = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp)

private val SheetCornerRadius = 20.dp
private val SheetTopGap = 64.dp
private val SheetMaxWidth = 640.dp
private val SheetPositionalThreshold = 56.dp
private val SheetVelocityThreshold = 125.dp
private val SheetDismissVelocity = 1500.dp
private val PredictiveBackMaxShrink = 48.dp

/**
 * 弹层内容作用域：内容放在一个 Column 里，提供 [close] 和常用的 Column 修饰符。
 *
 * 规则：改变列表的操作（排序、筛选、应用）先直接执行，再 `close()`，列表在弹层下滑时更新；
 * 会打开新一层或跳转页面的操作放进 `close { … }`，等弹层收完再执行。
 */
@Stable
class AppSheetScope internal constructor(
    private val column: ColumnScope,
    private val controller: AppSheetController,
) {
    // 不直接实现 ColumnScope：它带 @LayoutScopeMarker，会让嵌套 Row / Column 里无法隐式调用 close()。
    fun Modifier.weight(weight: Float, fill: Boolean = true): Modifier = with(column) { weight(weight, fill) }

    /**
     * 先播放下滑，收到底再移出组合并执行 [after]。正在收起时再调用，[after] 接在这次收起之后；
     * 收起被手指拖住打断时弹层留下，挂着的 [after] 作废，之后可以再次关闭。
     */
    fun close(after: () -> Unit = {}) {
        controller.dismiss(after)
    }

    /**
     * 给可展开弹层（`expandable = true`）里的搜索框用：获得焦点时弹层展开到全屏。
     * 弹层顶边跟着键盘弹起的进度走（同一帧起步、同一帧到位），底边贴着键盘顶，是一段连贯的位移；没有软键盘也会展开。
     * 非可展开弹层上没有作用。
     */
    fun Modifier.expandSheetOnFocus(): Modifier = onFocusChanged { if (it.hasFocus) controller.expandForInput() }
}

/** 保留本次打开时的成功序号。旋转重建时不能清掉失败提示，也不能漏掉在途提交的成功信号。 */
@Composable
fun AppSheetScope.SubmitStateEffect(state: SheetSubmitState) {
    val openedAt = rememberSaveable { state.closeSeq }
    LaunchedEffect(state.closeSeq) {
        if (state.closeSeq != openedAt) close()
    }
}

/**
 * 原型 `.sheet`：顶部抓手 + 标题固定，下面是内容区；最高 `窗口高度 - 64dp`。
 * [tall] 对应 `.sheet.tall`：固定为最高高度，内容区可用 `Modifier.weight(1f)` 填满剩余空间。
 * 表单提交时传入 `dismissEnabled = false`，阻止返回、遮罩点击和下拉提前收起弹层。
 * [expandable]：全屏选择器。以半屏打开（高为窗口一半，底边贴住屏幕底，列表能滚到最后一项）；
 * 半屏时在列表上滑动只滚列表，展开为全屏只有两个入口：向上拖顶部栏（抓手 + 标题），或点挂了
 * [AppSheetScope.expandSheetOnFocus] 的搜索框。全屏铺满到屏幕顶（内容避开状态栏），键盘弹起时内容在键盘上方，
 * 键盘收起后保持全屏。全屏时向下拖顶部栏或在列表顶部继续下拉：轻拉回半屏，深拉 / 快甩关闭。
 * 弹层内的 [MenuRow] 自动外扩 8dp，文字与标题左缘对齐（`.sheet .menu { margin: 0 -8px }`）。
 *
 * 不用 M3 `ModalBottomSheet`：它把位移固定成带亚像素长尾的弹簧，长尾里按下会被弹层的拖拽抢走、在列表上一滑会把
 * 弹层当场关掉，半屏时列表上滑也必然先展开弹层，这些都写死在 M3 内部。这里用 `Dialog` 窗口 + [AppSheetController]：
 * 位移用 `Motion.moveTween`（300ms EaseEmphasized），任何时刻手指落在看得见的列表 / 按钮 / 输入框上都由它直接响应，
 * 弹层自己的拖动只在超过触控阈值后才接管；轻点遮罩关闭，按在遮罩上滑动不关闭；返回键（含预测式返回）关闭。
 */
@Composable
fun AppBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    tall: Boolean = false,
    expandable: Boolean = false,
    dismissEnabled: Boolean = true,
    content: @Composable AppSheetScope.() -> Unit,
) {
    val colors = AppTheme.colors
    val controller = rememberSheetController(expandable, dismissEnabled, onDismissRequest)

    Dialog(
        onDismissRequest = { controller.dismiss() },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        SheetWindowAppearance(isDark = colors.isDark)

        SheetInputEffects(controller)
        val backProgress = rememberSheetBackProgress(controller)
        Box(Modifier.fillMaxSize()) {
            SheetScrim(controller = controller, color = colors.scrim, backProgress = backProgress)
            SheetLayout(
                controller = controller,
                tall = tall,
                backProgress = backProgress,
                background = {
                    // 背景单独一层：铺满弹层（含内容让出的状态栏那一段），那一段也可以像顶部栏一样拖动。
                    Box(
                        modifier = Modifier
                            .background(colors.bg)
                            .draggable(
                                state = controller.headerDraggableState,
                                orientation = Orientation.Vertical,
                                onDragStopped = { velocity -> controller.onDragStopped(velocity) },
                            ),
                    )
                },
                content = {
                    SheetContent(
                        controller = controller,
                        modifier = modifier.semantics { if (!title.isNullOrBlank()) paneTitle = title },
                        title = title,
                        subtitle = subtitle,
                        fillsMaxHeight = tall || expandable,
                        content = content,
                    )
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SheetInputEffects(controller: AppSheetController) {
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val imeInsets = WindowInsets.ime
    val imeTargetInsets = WindowInsets.imeAnimationTarget
    SideEffect {
        controller.releaseInput = {
            focusManager.clearFocus(force = true)
            keyboard?.hide()
        }
        controller.imeBottom = { imeInsets.getBottom(density) }
        controller.imeTarget = { imeTargetInsets.getBottom(density) }
    }
    LaunchedEffect(controller) { controller.showAfterFirstLayout() }
}

@Composable
private fun rememberSheetBackProgress(controller: AppSheetController): () -> Float {
    val scope = rememberCoroutineScope()
    // 预测式返回：手势中弹层随进度略微缩小，松手完成即收起，取消则恢复。键盘开着时返回先由输入法收键盘。
    val backProgress = remember { Animatable(0f) }
    PredictiveBackHandler { events ->
        try {
            events.collect { event ->
                if (controller.dismissEnabled && !controller.isClosing) {
                    backProgress.snapTo(event.progress.coerceIn(0f, 1f))
                }
            }
            controller.dismiss()
        } finally {
            if (backProgress.value > 0f) scope.launch {
                // 正常关闭时保持缩放，避免下滑途中又放大。手势取消或收起被打断时才回正。
                snapshotFlow { controller.isClosing }.first { !it }
                backProgress.animateTo(0f, Motion.moveTween(Motion.Medium))
            }
        }
    }
    return { backProgress.value }
}

/** 弹层窗口本身：不要系统的变暗和窗口动画（遮罩和位移自己画），系统栏透明、图标颜色跟随当前主题。 */
@Suppress("DEPRECATION")
@Composable
private fun SheetWindowAppearance(isDark: Boolean) {
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window
    SideEffect {
        if (window == null) return@SideEffect
        window.setDimAmount(0f)
        window.setWindowAnimations(0)
        window.statusBarColor = AndroidColor.TRANSPARENT
        window.navigationBarColor = AndroidColor.TRANSPARENT
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }
    }
}

/** 遮罩：浓度跟着弹层位置走；轻点关闭，按在遮罩上滑动不算（[onBlankTap] 看位移和是否被消费）。 */
@Composable
private fun SheetScrim(controller: AppSheetController, color: Color, backProgress: () -> Float) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(color = color, alpha = controller.scrimFraction() * (1f - 0.25f * backProgress()))
            }
            .onBlankTap { if (!controller.isClosing) controller.dismiss() }
            .semantics {
                if (!controller.dismissEnabled) return@semantics
                contentDescription = "关闭"
                onClick {
                    controller.dismiss()
                    true
                }
            },
    )
}

/**
 * 背景与内容分开测量、按 [AppSheetController] 的 offset 真实摆放（不是图层平移），命中区域每一帧都与看到的一致。
 * 位移、键盘高度只在布局阶段读，不引起重组。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SheetLayout(
    controller: AppSheetController,
    tall: Boolean,
    backProgress: () -> Float,
    background: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val ime = WindowInsets.ime
    val imeTarget = WindowInsets.imeAnimationTarget
    val safeDrawing = WindowInsets.safeDrawing
    Layout(
        contents = listOf(background, content),
        modifier = Modifier.fillMaxSize().sheetBackScale(backProgress),
    ) { (backgroundMeasurables, contentMeasurables), constraints ->
        val windowWidth = constraints.maxWidth
        val windowHeight = constraints.maxHeight
        val imeBottom = ime.getBottom(this)
        val imeTargetBottom = imeTarget.getBottom(this)
        val viewport = (windowHeight - imeBottom).coerceAtLeast(0)
        val statusTop = safeDrawing.getTop(this)
        val sheetWidth = min(windowWidth, SheetMaxWidth.roundToPx())
        val x = (windowWidth - sheetWidth) / 2
        val radius = SheetCornerRadius.toPx()

        val backgroundTop: Int
        val backgroundHeight: Int
        val contentTop: Int
        val contentPlaceable = if (controller.expandable) {
            val anchors = expandableAnchors(viewport, windowHeight)
            controller.onLayout(anchors, imeBottom, imeTargetBottom)
            val bounds = expandableSheetBounds(controller.offset(anchors), anchors, viewport, statusTop)
            backgroundTop = bounds.top
            backgroundHeight = bounds.height
            contentTop = bounds.top + bounds.statusPad
            contentMeasurables.first().measure(Constraints.fixed(sheetWidth, bounds.height - bounds.statusPad))
        } else {
            val limits = fixedSheetLimits(windowHeight, viewport, SheetTopGap.roundToPx(), statusTop)
            val placeable = contentMeasurables.first().measure(
                Constraints(
                    minWidth = sheetWidth,
                    maxWidth = sheetWidth,
                    minHeight = if (tall) limits.contentMax else 0,
                    maxHeight = limits.contentMax,
                ),
            )
            val extension = fixedSheetTopExtension(placeable.height, limits)
            val anchors = SheetAnchors(half = null, hidden = (placeable.height + extension).toFloat())
            controller.onLayout(anchors, imeBottom, imeTargetBottom)
            contentTop = viewport - placeable.height + controller.offset(anchors).roundToInt()
            backgroundTop = contentTop - extension
            backgroundHeight = placeable.height + extension
            placeable
        }
        val backgroundPlaceable = backgroundMeasurables.first().measure(Constraints.fixed(sheetWidth, backgroundHeight))
        val corner = sheetCornerRadius(backgroundTop, radius)
        val shape = RoundedCornerShape(topStart = corner, topEnd = corner, bottomEnd = 0f, bottomStart = 0f)
        val contentAtTopEdge = contentTop == backgroundTop

        layout(windowWidth, windowHeight) {
            backgroundPlaceable.placeWithLayer(x, backgroundTop) {
                this.shape = shape
                clip = true
            }
            contentPlaceable.placeWithLayer(x, contentTop) {
                // 内容顶边就是弹层顶边时按圆角裁切（绘制与命中都在圆角内）；内容让出状态栏时顶边是直的。
                this.shape = if (contentAtTopEdge) shape else RectangleShape
                clip = true
            }
        }
    }
}

private fun Modifier.sheetBackScale(backProgress: () -> Float): Modifier = graphicsLayer {
    val progress = backProgress()
    if (progress > 0f && size.width > 0f) {
        val scale = 1f - min(PredictiveBackMaxShrink.toPx(), size.width) * progress / size.width
        scaleX = scale
        scaleY = scale
        transformOrigin = TransformOrigin(0.5f, 1f)
    }
}

@Composable
private fun SheetContent(
    controller: AppSheetController,
    modifier: Modifier,
    title: String?,
    subtitle: String?,
    fillsMaxHeight: Boolean,
    content: @Composable AppSheetScope.() -> Unit,
) {
    val colors = AppTheme.colors
    CompositionLocalProvider(LocalContentColor provides colors.ink) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .dismissKeyboardOnBlankTap()
                // 状态栏由布局让出、键盘由弹层整体上移避开：内容只留出导航栏（键盘弹起后导航栏留白归零）。
                .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .consumeWindowInsets(WindowInsets.ime)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
        ) {
            SheetHeader(controller = controller, title = title, subtitle = subtitle)
            val bodyModifier = Modifier.weight(1f, fill = fillsMaxHeight)
            CompositionLocalProvider(LocalMenuBleed provides 8.dp) {
                Column(
                    modifier = bodyModifier
                        .fillMaxWidth()
                        .nestedScroll(controller.contentNestedScroll)
                        .draggable(
                            state = controller.contentDraggableState,
                            orientation = Orientation.Vertical,
                            onDragStopped = { velocity -> controller.onDragStopped(velocity) },
                        )
                        .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp),
                ) {
                    val sheetScope = remember(this, controller) { AppSheetScope(this, controller) }
                    sheetScope.content()
                }
            }
        }
    }
}

/** 顶部栏：抓手 + 标题 / 副标题。整块可拖：上拉展开（可展开弹层），下拉回半屏或关闭。 */
@Composable
private fun SheetHeader(controller: AppSheetController, title: String?, subtitle: String?) {
    val colors = AppTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .draggable(
                state = controller.headerDraggableState,
                orientation = Orientation.Vertical,
                onDragStopped = { velocity -> controller.onDragStopped(velocity) },
            )
            .semantics {
                if (!controller.dismissEnabled) return@semantics
                dismiss {
                    controller.dismiss()
                    true
                }
            },
    ) {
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
    }
}

@Composable
private fun rememberSheetController(
    expandable: Boolean,
    dismissEnabled: Boolean,
    onDismissRequest: () -> Unit,
): AppSheetController {
    val scope = rememberCoroutineScope()
    val currentOnDismiss = rememberUpdatedState(onDismissRequest)
    val controller = remember { AppSheetController(scope, expandable, currentOnDismiss) }
    val density = LocalDensity.current
    SideEffect {
        controller.updateDismissEnabled(dismissEnabled)
        controller.thresholds = with(density) {
            SheetSettleThresholds(
                positional = SheetPositionalThreshold.toPx(),
                velocity = SheetVelocityThreshold.toPx(),
                dismissVelocity = SheetDismissVelocity.toPx(),
            )
        }
    }
    return controller
}
