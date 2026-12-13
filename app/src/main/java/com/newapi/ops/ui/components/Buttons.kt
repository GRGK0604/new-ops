package com.newapi.ops.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.ChipLabelStyle
import com.newapi.ops.ui.theme.LinkStyle
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.PillButtonStyle

@Composable
fun AppPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    large: Boolean = true,
) {
    val colors = AppTheme.colors
    val height = if (large) 48.dp else 40.dp
    val active = enabled && !loading
    // 进入 / 离开禁用态（含 loading）时底色和文字色 t2 渐变，不再瞬间切换。
    val containerColor by animateColorAsState(
        targetValue = if (active) colors.primary else colors.primary.copy(alpha = 0.4f),
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "primary_btn_bg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (active) colors.onPrimary else colors.onPrimary.copy(alpha = 0.7f),
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "primary_btn_fg",
    )
    Button(
        onClick = onClick,
        enabled = active,
        modifier = modifier.height(height),
        shape = RoundedCornerShape(height / 2),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = containerColor,
            disabledContentColor = contentColor,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
    ) {
        // 与 PillButton 一致：「保存 → 保存中…」时 spinner 和文字交叉淡变。
        AnimatedContent(
            targetState = loading to text,
            transitionSpec = { Motion.contentSwap() },
            label = "primary_btn",
        ) { (isLoading, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = contentColor,
                    )
                    Spacer(Modifier.width(8.dp))
                } else if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(if (large) 20.dp else 18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = if (large) 15.sp else 14.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }
        }
    }
}

@Composable
fun AppSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    large: Boolean = false,
) {
    val colors = AppTheme.colors
    val height = if (large) 48.dp else 40.dp
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(height),
        shape = RoundedCornerShape(height / 2),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.bg2,
            contentColor = colors.ink,
            disabledContainerColor = colors.bg2.copy(alpha = 0.5f),
            disabledContentColor = colors.ink3,
        ),
        contentPadding = PaddingValues(horizontal = 18.dp),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = if (large) 15.sp else 14.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
    }
}

/**
 * `.btn`：40dp 胶囊；[primary] 为主色填充，否则 bg-2。[loading] 时图标换成 14dp 转圈。
 * 文案变化（如「测速」→「测速中」）按「旧出 t1 → 新进 t2」切换。
 */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    loading: Boolean = false,
    enabled: Boolean = true,
    contentDescription: String = text,
) {
    val colors = AppTheme.colors
    val container = if (primary) colors.primary else colors.bg2
    val content = if (primary) colors.onPrimary else colors.ink
    val clickable = enabled && !loading
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(container)
            .clickable(enabled = clickable, onClick = onClick)
            .clearAndSetSemantics {
                this.contentDescription = contentDescription
                role = Role.Button
                if (clickable) onClick { onClick(); true } else disabled()
            }
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = loading to text,
            transitionSpec = { Motion.contentSwap() },
            label = "pill_button",
        ) { (isLoading, label) ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = content,
                        trackColor = Color.Transparent,
                    )
                } else if (icon != null) {
                    Icon(imageVector = icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
                }
                Text(text = label, color = content, style = PillButtonStyle, maxLines = 1)
            }
        }
    }
}

/**
 * 小号胶囊按钮：30dp 高（与筛选胶囊同高）、primary-soft 底，放在详情标题旁这类次一级强调的位置。
 * [loading] 时图标换成转圈，文案按「旧出 t1 → 新进 t2」切换，宽度 t3 跟随。
 */
@Composable
fun CompactPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    loading: Boolean = false,
    enabled: Boolean = true,
    contentDescription: String = text,
) {
    val colors = AppTheme.colors
    val content = colors.onPrimarySoft
    val clickable = enabled && !loading
    Box(
        modifier = modifier
            .height(30.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(colors.primarySoft)
            .clickable(enabled = clickable, onClick = onClick)
            .clearAndSetSemantics {
                this.contentDescription = contentDescription
                role = Role.Button
                if (clickable) onClick { onClick(); true } else disabled()
            }
            .padding(start = 10.dp, end = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = loading to text,
            transitionSpec = { Motion.contentSwap() },
            label = "compact_pill_button",
        ) { (isLoading, label) ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isLoading) {
                    Box(modifier = Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.8.dp,
                            color = content,
                            trackColor = Color.Transparent,
                        )
                    }
                } else if (icon != null) {
                    Icon(imageVector = icon, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
                }
                Text(text = label, color = content, style = ChipLabelStyle, maxLines = 1)
            }
        }
    }
}

@Composable
fun TextLinkAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = AppTheme.colors.primary,
) {
    Text(
        text = text,
        color = color,
        style = LinkStyle,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
    )
}

@Composable
fun StickyBottomActionBar(
    text: String,
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val colors = AppTheme.colors
    Surface(
        color = colors.bg,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.bottomBarWindowInsets()) {
            HorizontalDivider(color = colors.line)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                AppPrimaryButton(
                    text = text,
                    icon = icon,
                    loading = loading,
                    enabled = enabled,
                    onClick = onClick,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
fun AppFab(
    text: String,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    contentDescription: String = text,
) {
    val colors = AppTheme.colors
    val endPad by animateDpAsState(
        targetValue = if (expanded) 18.dp else 14.dp,
        animationSpec = Motion.enterTween(Motion.Medium),
        label = "fab_end_pad",
    )

    AnimatedVisibility(
        visible = visible,
        enter = scaleIn(Motion.enterTween(Motion.Medium), initialScale = 0.8f) +
            fadeIn(Motion.standardTween(Motion.Medium)),
        exit = scaleOut(Motion.exitTween(Motion.Fast), targetScale = 0.8f) +
            fadeOut(Motion.fadeOutFast()),
        modifier = modifier,
    ) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(16.dp),
            color = colors.primary,
            contentColor = colors.onPrimary,
            shadowElevation = 6.dp,
            tonalElevation = 0.dp,
            modifier = Modifier
                .height(52.dp)
                .clearAndSetSemantics {
                    this.contentDescription = contentDescription
                    role = Role.Button
                    onClick { onClick(); true }
                },
        ) {
            Row(
                modifier = Modifier.padding(start = 14.dp, end = endPad),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
                AnimatedVisibility(
                    visible = expanded,
                    enter = expandHorizontally(Motion.enterTween(Motion.Medium), expandFrom = Alignment.Start) +
                        fadeIn(Motion.standardTween(Motion.Medium)),
                    exit = shrinkHorizontally(Motion.enterTween(Motion.Medium), shrinkTowards = Alignment.Start) +
                        fadeOut(Motion.fadeOutFast()),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = text,
                            maxLines = 1,
                            softWrap = false,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
                }
            }
        }
    }
}
