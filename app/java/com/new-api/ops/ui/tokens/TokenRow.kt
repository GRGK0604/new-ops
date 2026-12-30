package com.newapi.ops.ui.tokens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.components.StatusSelectSlot
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.RowValueStyle

@Composable
internal fun TokenRow(
    item: TokenListItem,
    isHighlighted: Boolean,
    isSelecting: Boolean,
    isSelected: Boolean,
    selectProgress: () -> Float,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val rowBg = if (isSelecting || isHighlighted) {
        animateColorAsState(
            targetValue = when {
                isSelected -> colors.primarySoft
                isHighlighted -> colors.primarySoft.copy(alpha = 0.55f)
                else -> colors.primarySoft.copy(alpha = 0f)
            },
            animationSpec = Motion.standardTween(Motion.Medium),
            label = "tk_row_bg",
        ).value
    } else {
        Color.Transparent
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .defaultMinSize(minHeight = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(rowBg)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .clearAndSetSemantics {
                contentDescription = item.accessibilityText
                role = if (isSelecting) Role.Checkbox else Role.Button
                if (isSelecting) {
                    selected = isSelected
                }
                onClick(label = if (isSelecting) "选择令牌" else "查看令牌详情") { onClick(); true }
                if (!isSelecting) {
                    onLongClick(label = "进入多选") { onLongClick(); true }
                }
            }
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusSelectSlot(
            level = item.level,
            selected = isSelected,
            selectProgress = selectProgress,
            modifier = Modifier.align(Alignment.Top),
        )

        TokenTitle(item, isHighlighted)

        TokenQuota(item)
    }
}

@Composable
private fun RowScope.TokenTitle(item: TokenListItem, isHighlighted: Boolean) {
    val colors = AppTheme.colors
    Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = item.displayName,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (isHighlighted) {
                Text(
                    text = "新建",
                    color = colors.onPrimarySoft,
                    style = BadgeSmallSemiBoldStyle,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.primarySoft)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }

        Text(
            text = item.subtitleText,
            color = colors.ink3,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun TokenQuota(item: TokenListItem) {
    val colors = AppTheme.colors
    Column(
        modifier = Modifier.widthIn(min = 56.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Text(
            text = item.quotaText,
            color = if (item.isZeroQuota) colors.crit else colors.ink,
            maxLines = 1,
            textAlign = TextAlign.End,
            style = RowValueStyle,
        )
        val fraction = item.usedFraction
        if (fraction != null) {
            val barColor = when (item.level) {
                StatusLevel.Crit -> colors.crit
                StatusLevel.Warn -> colors.warn
                else -> colors.ink3
            }
            val trackColor = colors.bg3
            Box(
                modifier = Modifier
                    .padding(vertical = 6.dp)
                    .size(width = 56.dp, height = 3.dp)
                    .drawBehind {
                        val r = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        drawRoundRect(color = trackColor, cornerRadius = r)
                        val fillW = (size.width * fraction.coerceIn(0f, 1f))
                        if (fillW > 0f) {
                            drawRoundRect(
                                color = barColor,
                                size = Size(fillW, size.height),
                                cornerRadius = r,
                            )
                        }
                    },
            )
        }
    }
}
