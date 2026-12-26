package com.newapi.ops.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.FormHintStyle
import com.newapi.ops.ui.theme.FormLabelStyle
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.PillInputMonoStyle
import com.newapi.ops.ui.theme.PillInputStyle

// 表单控件的原型版式（`.f-l` / `.input` / `.hint` / `.adv-t`）。

private val FormInputStyle = TextStyle(fontSize = 16.sp, lineHeight = 22.sp)
private val AdvancedToggleStyle = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp)

/** `.f-l`：12.5sp / 600 / ink-2。 */
@Composable
fun FieldLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = AppTheme.colors.ink2,
        style = FormLabelStyle,
        modifier = modifier.padding(start = 2.dp, end = 2.dp, bottom = 8.dp),
    )
}

/**
 * 输入框外框：描边 1dp line-strong；聚焦时 primary 并外加 1dp（等效 2dp），出错时 crit。颜色 200ms 过渡。
 * 只在描边颜色 / 宽度真的变化时才动画，绘制在 drawBehind 里完成。
 */
@Composable
fun Modifier.inputOutline(
    focused: Boolean,
    isError: Boolean,
    radius: Dp,
    filled: Boolean = false,
): Modifier {
    val colors = AppTheme.colors
    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> colors.crit
            focused -> colors.primary
            filled -> colors.lineStrong.copy(alpha = 0f)
            else -> colors.lineStrong
        },
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "input_border",
    )
    val borderWidth by animateDpAsState(
        targetValue = if (focused || isError) 2.dp else 1.dp,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "input_border_w",
    )
    val bg = if (filled) colors.bg2 else colors.bg
    return this
        .clip(RoundedCornerShape(radius))
        .drawBehind {
            drawRect(bg)
            val w = borderWidth.toPx()
            val r = radius.toPx()
            drawRoundRect(
                color = borderColor,
                topLeft = Offset(w / 2f, w / 2f),
                size = Size(size.width - w, size.height - w),
                cornerRadius = CornerRadius(r - w / 2f),
                style = Stroke(w),
            )
        }
}

/**
 * 原型 `.input`：48dp 高、12dp 圆角、16sp；多行时最小 84dp。可选标签、提示 / 错误文案。
 * [isError] 允许仅高亮红框而由外部单独显示错误说明。
 * [revealTarget]：校验出错时把这一项（标签 + 输入框 + 提示）滚进视口并聚焦输入框（见 [RevealTarget]）。
 * 聚焦后（含键盘弹起的过程）标签、输入框和下方提示 / 错误一起停在键盘与吸底按钮栏上方（见 [keepInViewWhileEditing]，
 * 整组比可见区域还高的多行输入框以光标为准）。
 * 这一组只挂一个 bring-into-view 请求器：校验定位和编辑时保持可见共用它。
 */
@Composable
fun FormTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    hint: String? = null,
    error: String? = null,
    isError: Boolean = error != null,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    textStyle: TextStyle = FormInputStyle,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    revealTarget: RevealTarget? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val resolvedTextStyle = remember(textStyle, colors.ink, colors.ink2, enabled) {
        textStyle.copy(color = if (enabled) colors.ink else colors.ink2)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .keepInViewWhileEditing(requester = revealTarget?.bringIntoViewRequester)
            .then(if (revealTarget != null) Modifier.revealAnchor(revealTarget) else Modifier),
    ) {
        if (label != null) FieldLabel(label)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = singleLine,
            textStyle = resolvedTextStyle,
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            visualTransformation = visualTransformation,
            interactionSource = interaction,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (revealTarget != null) Modifier.revealFocus(revealTarget) else Modifier)
                .then(if (singleLine) Modifier.height(48.dp) else Modifier.heightIn(min = 84.dp))
                .inputOutline(focused = focused && enabled, isError = isError, radius = 12.dp, filled = !enabled),
            decorationBox = { inner ->
                Row(
                    modifier = Modifier.padding(
                        start = 14.dp,
                        end = if (trailing != null) 4.dp else 14.dp,
                        top = if (singleLine) 0.dp else 12.dp,
                        bottom = if (singleLine) 0.dp else 12.dp,
                    ),
                    verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                ) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty() && placeholder != null) {
                            Text(text = placeholder, color = colors.ink3, style = textStyle, maxLines = if (singleLine) 1 else 3)
                        }
                        inner()
                    }
                    trailing?.invoke()
                }
            },
        )
        val note = error?.takeIf { it.isNotBlank() } ?: hint
        FormNote(text = note, isError = !error.isNullOrBlank())
    }
}

/**
 * 输入框下方的提示 / 错误文案。从无到有：高度 t3 展开，文字在 t1 后用 t2 淡入；消失反过来（t1 淡出、t3 收起）。
 * 提示 ↔ 错误、错误 A ↔ 错误 B 之间用 [Motion.contentSwap] 交叉淡变，高度差同样按 t3 过渡。不做抖动。
 */
@Composable
fun FormNote(
    text: String?,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    // 收起动画期间继续显示最后一条文字。
    val retained = rememberLastNonNull(text?.let { it to isError })
    AnimatedVisibility(
        visible = text != null,
        modifier = modifier,
        enter = expandVertically(Motion.moveTween(Motion.Slow), expandFrom = Alignment.Top) + fadeIn(Motion.fadeInAfterExit()),
        exit = fadeOut(Motion.fadeOutFast()) + shrinkVertically(Motion.moveTween(Motion.Slow), shrinkTowards = Alignment.Top),
    ) {
        val shown = retained ?: return@AnimatedVisibility
        AnimatedContent(
            targetState = shown,
            transitionSpec = { Motion.contentSwap() },
            label = "form_note",
        ) { (note, error) ->
            Text(
                text = note,
                color = if (error) colors.crit else colors.ink3,
                style = FormHintStyle,
                modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 6.dp),
            )
        }
    }
}

/** 原型 `.map-r .input` / `.addrow .input`：40dp 描边胶囊输入框，14sp。 */
@Composable
fun PillTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    enabled: Boolean = true,
    isError: Boolean = false,
    focusRequester: FocusRequester? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val colors = AppTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val style = if (mono) PillInputMonoStyle else PillInputStyle
    val resolvedStyle = remember(style, colors.ink, colors.ink2, enabled) {
        style.copy(color = if (enabled) colors.ink else colors.ink2)
    }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = true,
        textStyle = resolvedStyle,
        cursorBrush = SolidColor(colors.primary),
        interactionSource = interaction,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .height(40.dp)
            .inputOutline(focused = focused && enabled, isError = isError, radius = 20.dp, filled = !enabled),
        decorationBox = { inner ->
            Box(modifier = Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(text = placeholder, color = colors.ink3, style = PillInputStyle, maxLines = 1)
                inner()
            }
        },
    )
}

/** 像输入框一样的选择字段（`.sel-f`）：48dp 描边框 + 右侧下箭头。 */
@Composable
fun SelectField(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    val colors = AppTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        if (label != null) FieldLabel(label)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .inputOutline(focused = false, isError = false, radius = 12.dp)
                .clickable(onClick = onClick)
                .clearAndSetSemantics {
                    contentDescription = if (label != null) "$label：$text" else text
                    role = Role.DropdownList
                    onClick { onClick(); true }
                }
                .padding(start = 14.dp, end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = text, color = colors.ink, style = FormInputStyle, modifier = Modifier.weight(1f), maxLines = 1)
            Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = colors.ink3, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * 高级选项（`.adv-t` + `.adv`）：顶部 1dp 分隔线、48dp 触发条，箭头 300ms 旋转 180°，
 * 内容区高度 300ms 展开（无淡入，与原型 grid-template-rows 0fr↔1fr 一致）。
 * 内容里的 [RevealTarget] 会等展开走完再滚动聚焦（[RevealAfterEnter]），校验失败时页面只需把 [expanded] 设为 true。
 * [summary]（可选）显示在箭头左侧，收起时也能看出这一组里设置了什么（如「已设置 2 项」）；[summaryEmphasis] 时用主色。
 */
@Composable
fun AdvancedSection(
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "高级选项",
    summary: String? = null,
    summaryEmphasis: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = AppTheme.colors
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = Motion.moveTween(Motion.Slow),
        label = "adv_chevron",
    )
    Column(modifier = modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .drawBehind { drawLine(colors.line, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
                // 展开 / 收起本身就是反馈（箭头旋转 + 内容展开），不再叠一层按压波纹。
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onToggle,
                )
                .clearAndSetSemantics {
                    contentDescription = if (summary != null) "$title，$summary" else title
                    stateDescription = if (expanded) "已展开" else "已收起"
                    role = Role.Button
                    onClick { onToggle(); true }
                },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = colors.ink2,
                style = AdvancedToggleStyle,
                modifier = Modifier.weight(1f),
            )
            if (summary != null) {
                Text(
                    text = summary,
                    color = if (summaryEmphasis) colors.primary else colors.ink3,
                    style = FormHintStyle,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp),
                )
            }
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = colors.ink2,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer { rotationZ = rotation },
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(Motion.moveTween(Motion.Slow), expandFrom = Alignment.Top),
            exit = shrinkVertically(Motion.moveTween(Motion.Slow), shrinkTowards = Alignment.Top),
        ) {
            RevealAfterEnter {
                Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), content = content)
            }
        }
    }
}
