package com.newapi.ops.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.ChipLabelStyle
import com.newapi.ops.ui.theme.Motion

/** One active extra filter condition, shown as a removable chip in [ActiveConditionRow]. */
@Immutable
data class FilterCondition(
    val key: String,
    val field: String,
    val value: String,
    val onRemove: () -> Unit,
) {
    /** A changed value is a new chip: the old one fades out and the new one fades in at the same place. */
    internal val itemKey: String get() = "$key:$value"
}

/** Longest value a condition chip shows before it ellipsizes in the middle (keeps both ends of model names). */
private val ConditionValueMaxWidth = 200.dp

/**
 * Extra conditions applied on top of a page's base filter strip (from the filter sheet or from a jump such as
 * "logs of this token"). They live in their own row under the base strip, so the base strip never moves or scrolls
 * because of them, however many there are or however long their values are:
 * - the row opens with t3 when the first condition appears and closes with t3 after the last one goes;
 * - each chip reads "field value ×" (or just "value ×" when [FilterCondition.field] is blank); tapping it removes that condition;
 * - chips enter / leave / shift like list rows (t1 out, t2 in after it, t3 shift); more than fit scroll sideways.
 * In the floating capsule only the base strip is shown; this row is clipped away with the rest of the band.
 */
@Composable
fun ActiveConditionRow(
    conditions: List<FilterCondition>,
    modifier: Modifier = Modifier,
) {
    // Keep the last non-empty list for the closing transition.
    val items = rememberLastNonNull(conditions.takeIf { it.isNotEmpty() }) ?: conditions
    val listState = rememberLazyListState()
    // A condition inserted before the first visible chip must not push that chip's anchor: keep the row at its start.
    val keys = items.map { it.itemKey }
    // 滚动请求放在 SideEffect 里：只在组合提交后执行，仍赶在本帧测量之前。
    val lastKeys = remember { arrayOf(keys) }
    SideEffect {
        if (keys != lastKeys[0]) {
            lastKeys[0] = keys
            if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
                listState.requestScrollToItem(0)
            }
        }
    }

    AnimatedVisibility(
        visible = conditions.isNotEmpty(),
        modifier = modifier,
        enter = expandVertically(Motion.moveTween(Motion.Slow), expandFrom = Alignment.Top) +
            fadeIn(Motion.fadeInAfterExit(Motion.Medium)),
        exit = shrinkVertically(Motion.moveTween(Motion.Slow), shrinkTowards = Alignment.Top) +
            fadeOut(Motion.fadeOutFast()),
        label = "condition_row",
    ) {
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(
                start = FilterBarTokens.HorizontalPad,
                end = FilterBarTokens.HorizontalPad,
                bottom = FilterBarTokens.BottomPad,
            ),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(items = items, key = { it.itemKey }, contentType = { "condition_chip" }) { condition ->
                ConditionChip(
                    condition = condition,
                    modifier = Modifier.animateItem(
                        fadeInSpec = Motion.itemFadeIn,
                        placementSpec = Motion.itemPlacement,
                        fadeOutSpec = Motion.itemFadeOut,
                    ),
                )
            }
        }
    }
}

@Composable
private fun ConditionChip(
    condition: FilterCondition,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val hasField = condition.field.isNotBlank()
    val desc = if (hasField) "${condition.field} ${condition.value}" else condition.value
    Row(
        modifier = modifier
            .height(FilterBarTokens.ChipHeight)
            .clip(RoundedCornerShape(FilterBarTokens.ChipHeight / 2))
            .background(colors.primarySoft)
            .clickable(onClick = condition.onRemove)
            .clearAndSetSemantics {
                contentDescription = desc
                role = Role.Button
                onClick(label = "移除这个条件") { condition.onRemove(); true }
            }
            .padding(start = FilterBarTokens.ChipLeadingPad, end = FilterBarTokens.ChipTrailingIconPad),
        horizontalArrangement = Arrangement.spacedBy(FilterBarTokens.ChipIconGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hasField) {
            Text(
                text = condition.field,
                color = colors.onPrimarySoft.copy(alpha = 0.7f),
                maxLines = 1,
                softWrap = false,
                style = ChipLabelStyle,
            )
        }
        Text(
            text = condition.value,
            color = colors.onPrimarySoft,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.MiddleEllipsis,
            style = ChipLabelStyle,
            modifier = Modifier.widthIn(max = ConditionValueMaxWidth),
        )
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = null,
            tint = colors.onPrimarySoft,
            modifier = Modifier.size(FilterBarTokens.ChipTrailingIconSize),
        )
    }
}
