package com.newapi.ops.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.DetailKeyStyle
import com.newapi.ops.ui.theme.DetailStatusStyle
import com.newapi.ops.ui.theme.DetailTitleStyle
import com.newapi.ops.ui.theme.MonoTextStyle
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.SectionCaptionStyle
import com.newapi.ops.ui.theme.TagMonoStyle

// 详情页的无卡片版式（原型 `.d-head` / `.btns` / `.dl` / `.dh` / `.tags` / `.note`）。

private val DetailValueStyle = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 14.5.sp,
    lineHeight = 20.sp,
    fontFeatureSettings = "tnum",
)
private val DetailValueMonoStyle = MonoTextStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
private val NoteStyle = TextStyle(fontSize = 13.sp, lineHeight = 19.sp)
private val NoteStrongStyle = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 19.sp)

/**
 * `.d-head`：22sp 标题 + 状态点 + 13sp 状态说明；左右缩进 4dp，下方默认留 24dp。
 * [trailing] 放在标题右侧、与标题首行垂直居中（标题过长时先换行，不挤占它），读屏单独聚焦。
 * [titleHidden]：trailing 向左展开、盖住标题行时让标题让位（t1 淡出；收回后 t1 之后 t2 淡入），状态行不动。
 */
@Composable
fun DetailHeader(
    title: String,
    status: String,
    level: StatusLevel,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 24.dp,
    titleHidden: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val titleAlpha = animateFloatAsState(
        targetValue = if (titleHidden) 0f else 1f,
        animationSpec = if (titleHidden) Motion.fadeOutFast() else Motion.fadeInAfterExit(Motion.Medium),
        label = "detail_title_alpha",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = bottomPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .clearAndSetSemantics { contentDescription = "$title，$status" },
        ) {
            Text(
                text = title,
                color = colors.ink,
                style = DetailTitleStyle,
                modifier = Modifier.graphicsLayer { alpha = titleAlpha.value },
            )
            Row(
                modifier = Modifier.padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusDot(level = level)
                Text(text = status, color = colors.ink2, style = DetailStatusStyle)
            }
        }
        if (trailing != null) {
            // 标题行高 30sp：用同高的盒子承载，让 trailing 与标题首行居中对齐，字号放大时也跟着走。
            Box(
                modifier = Modifier.heightIn(min = with(LocalDensity.current) { DetailTitleStyle.lineHeight.toDp() }),
                contentAlignment = Alignment.Center,
            ) {
                trailing()
            }
        }
    }
}

/** `.btns`：等宽的一行按钮，间距 8dp，下方留 28dp。 */
@Composable
fun DetailButtonRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/**
 * 原型 `.dl > div`：无底色、无分割线，最小 40dp；左 key 用 ink3，右 value 用 ink / 500。
 */
@Composable
fun DetailKeyValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = AppTheme.colors.ink,
    mono: Boolean = false,
    verticalPadding: Dp = 10.dp,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 40.dp)
            .then(
                if (trailingAction == null) {
                    Modifier.clearAndSetSemantics { contentDescription = "$label：$value" }
                } else {
                    Modifier.semantics(mergeDescendants = true) {}
                },
            )
            .padding(vertical = verticalPadding),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = colors.ink3, style = DetailKeyStyle, maxLines = 1)
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = value,
                color = valueColor,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = if (mono) DetailValueMonoStyle else DetailValueStyle,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (trailingAction != null) {
                Spacer(Modifier.width(6.dp))
                trailingAction()
            }
        }
    }
}

/** 原型 `.dl`：一组键值行，左右各缩进 4dp，与 `.d-head` 对齐。 */
@Composable
fun DetailKeyValueList(
    rows: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        rows.forEach { (label, value) ->
            DetailKeyValueRow(label = label, value = value)
        }
    }
}

/** `.dh`：区块小标题，12.5sp / 500 / ink3。 */
@Composable
fun DetailCaption(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = AppTheme.colors.ink3,
        style = SectionCaptionStyle,
        modifier = modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 10.dp),
    )
}

/** `.tags` + `.tag`：26dp 高、6dp 圆角、bg-2 底、ink-2 字的等宽模型名。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelTagFlow(
    models: List<String>,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth().padding(bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        models.forEach { ModelTag(it) }
    }
}

@Composable
fun ModelTag(
    text: String,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    Box(
        modifier = modifier
            .height(26.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(colors.bg2)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, color = colors.ink2, style = TagMonoStyle, maxLines = 1)
    }
}

/**
 * `.note`：12dp 圆角提示条。[critical] 为 crit-soft 红底（自动禁用、已过期等），否则 bg-2 信息条（备注）。
 * 外部间距由调用方通过 [modifier] 控制。
 */
@Composable
fun NoteBox(
    text: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    title: String? = null,
    critical: Boolean = true,
) {
    val colors = AppTheme.colors
    val fg = if (critical) colors.crit else colors.ink2
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (critical) colors.critSoft else colors.bg2)
            .clearAndSetSemantics { contentDescription = listOfNotNull(title, text).joinToString("，") }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.padding(top = 1.dp).size(18.dp))
        Column {
            if (title != null) Text(text = title, color = fg, style = NoteStrongStyle)
            Text(text = text, color = fg, style = NoteStyle)
        }
    }
}

/** 详情页底部的菜单（`.menu`）：裸排于页面背景上，左右外扩 12dp。 */
@Composable
fun DetailMenu(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalMenuBleed provides 12.dp) {
        Column(modifier = modifier.fillMaxWidth()) { content() }
    }
}
