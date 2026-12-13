package com.newapi.ops.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.MonoTextStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SiteNoticeSheet(
    blocks: List<NoticeBlock>,
    isLoading: Boolean,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "站点公告",
    ) {
        when {
            isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp,
                        color = colors.primary,
                    )
                }
            }
            blocks.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "暂无公告",
                        color = colors.ink2,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            else -> {
                SelectionContainer {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        blocks.forEach { block ->
                            when (block) {
                                is NoticeBlock.Heading -> {
                                    Text(
                                        text = block.text,
                                        color = colors.ink,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontSize = if (block.level <= 2) 16.sp else 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                    )
                                }
                                is NoticeBlock.Paragraph -> {
                                    val annotated = remember(block.segments, colors) {
                                        buildNoticeAnnotated(block.segments, colors.ink)
                                    }
                                    Text(
                                        text = annotated,
                                        color = colors.ink2,
                                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                                    )
                                }
                                is NoticeBlock.Bullet -> {
                                    val annotated = remember(block.segments, colors) {
                                        buildNoticeAnnotated(block.segments, colors.ink)
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        Text(
                                            text = "•",
                                            color = colors.ink3,
                                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                                        )
                                        Text(
                                            text = annotated,
                                            color = colors.ink2,
                                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                is NoticeBlock.Code -> {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(colors.bg2)
                                            .padding(12.dp),
                                    ) {
                                        Text(
                                            text = block.code,
                                            color = colors.ink,
                                            style = MonoTextStyle.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun buildNoticeAnnotated(segments: List<NoticeSegment>, boldColor: Color): AnnotatedString =
    buildAnnotatedString {
        segments.forEach { seg ->
            when {
                seg.bold -> withStyle(SpanStyle(color = boldColor, fontWeight = FontWeight.SemiBold)) {
                    append(seg.text)
                }
                seg.mono -> withStyle(SpanStyle(color = boldColor, fontFamily = FontFamily.Monospace)) {
                    append(seg.text)
                }
                else -> append(seg.text)
            }
        }
    }
