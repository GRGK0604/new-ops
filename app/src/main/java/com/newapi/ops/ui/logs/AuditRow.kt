package com.newapi.ops.ui.logs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.RowIdStyle

private val AuditTitleStyle = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 16.sp,
    lineHeight = 24.sp,
    letterSpacing = 0.sp,
)

private val AuditStatusStyle = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 15.sp,
    lineHeight = 24.sp,
    letterSpacing = 0.sp,
)

private val AuditFailureStyle = AuditStatusStyle.copy(fontWeight = FontWeight.SemiBold)

/**
 * 审计日志一行，与 [LogRow] 同一套版式：左侧「做了什么」+「谁 · 分类」，右侧结果 + 时间。
 * 失败时右侧「失败」用 crit 加粗，副标题末尾带 HTTP 状态；成功用较淡的 ink2，避免满屏「成功」抢视线。
 */
@Composable
internal fun AuditRow(
    item: AuditListItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .defaultMinSize(minHeight = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = item.accessibilityText
                role = Role.Button
                onClick(label = "查看审计详情") { onClick(); true }
            }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = item.titleText,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = AuditTitleStyle,
            )
            Text(
                text = item.subtitleText,
                color = if (item.isFailure) colors.crit else colors.ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Column(
            modifier = Modifier.widthIn(min = 56.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = item.statusText,
                color = if (item.isFailure) colors.crit else colors.ink2,
                maxLines = 1,
                textAlign = TextAlign.End,
                style = if (item.isFailure) AuditFailureStyle else AuditStatusStyle,
            )
            Text(
                text = item.clockText,
                color = colors.ink3,
                maxLines = 1,
                textAlign = TextAlign.End,
                style = RowIdStyle,
            )
        }
    }
}
