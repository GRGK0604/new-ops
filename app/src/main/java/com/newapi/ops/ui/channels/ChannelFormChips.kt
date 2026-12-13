package com.newapi.ops.ui.channels

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.ChipLabelStyle
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.TagMonoStyle

/**
 * 原型 `.tags.ed .tag`：26dp、6dp 圆角、bg-2 / ink-2，右侧 22dp 删除钮。
 * 新加入时 `tagIn`（200ms 从 0.85 放大淡入），删除时 `tagOut`（120ms 缩小淡出）后再移除。
 */
@Composable
internal fun RemovableModelChip(
    model: String,
    animateIn: Boolean,
    onRemove: () -> Unit,
) {
    val colors = AppTheme.colors
    val appear = remember { Animatable(if (animateIn) 0f else 1f) }
    val leave = remember { Animatable(1f) }
    var removing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (animateIn) appear.animateTo(1f, Motion.enterTween(Motion.Medium))
    }
    LaunchedEffect(removing) {
        if (removing) {
            leave.animateTo(0f, Motion.exitTween(Motion.Fast))
            onRemove()
        }
    }
    Row(
        modifier = Modifier
            .graphicsLayer {
                val p = appear.value * leave.value
                alpha = p
                val s = 0.85f + 0.15f * p
                scaleX = s
                scaleY = s
            }
            .height(26.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(colors.bg2)
            .padding(start = 9.dp, end = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = model, color = colors.ink2, maxLines = 1, style = TagMonoStyle)
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .clickable(enabled = !removing) { removing = true }
                .semantics {
                    contentDescription = "移除 $model"
                    role = Role.Button
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = null,
                tint = colors.ink3,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/** 原型 `.opt.add`：36dp 虚线胶囊，ink-2 文字。 */
@Composable
internal fun NewGroupChip(onClick: () -> Unit) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .drawBehind {
                val w = 1.dp.toPx()
                drawRoundRect(
                    color = colors.lineStrong,
                    topLeft = Offset(w / 2f, w / 2f),
                    size = Size(size.width - w, size.height - w),
                    cornerRadius = CornerRadius(size.height / 2f),
                    style = Stroke(width = w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
                )
            }
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = "新建分组"
                role = Role.Button
                onClick { onClick(); true }
            }
            .padding(start = 10.dp, end = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Add, contentDescription = null, tint = colors.ink2, modifier = Modifier.size(18.dp))
        Text(text = "新分组", color = colors.ink2, style = ChipLabelStyle)
    }
}
