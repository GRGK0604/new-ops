package com.newapi.ops.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.preferences.ThemeColor
import com.newapi.ops.data.preferences.ThemeMode
import com.newapi.ops.ui.components.SectionLabel
import com.newapi.ops.ui.components.SegmentedControl
import com.newapi.ops.ui.components.ToggleRow
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.FormHintStyle
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.appColorsFor
import com.newapi.ops.ui.theme.label
import com.newapi.ops.ui.theme.supportsDynamicColor

internal fun LazyListScope.appearanceSettings(
    viewModel: AppSettingsViewModel,
    themeMode: ThemeMode,
    themeColor: ThemeColor,
    dynamicColor: Boolean,
    amoledDark: Boolean,
) {
    val dynamicSupported = supportsDynamicColor()
    val dynamicActive = dynamicSupported && dynamicColor

    item(key = "sec_appearance", contentType = "header") {
        SectionLabel("外观", topPadding = 8.dp, horizontalPadding = 0.dp)
    }

    item(key = "theme_mode", contentType = "segmented") {
        val modes = ThemeMode.entries
        val modeLabels = remember { modes.map { it.label } }
        SegmentedControl(
            options = modeLabels,
            selectedIndex = modes.indexOf(themeMode).coerceAtLeast(0),
            onSelect = { index -> viewModel.setThemeMode(modes[index]) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = 8.dp),
        )
    }

    item(key = "dynamic_color", contentType = "toggle") {
        ToggleRow(
            title = "莫奈取色",
            subtitle = if (dynamicSupported) {
                "跟随系统壁纸自动生成界面配色"
            } else {
                "需要 Android 12 及以上系统"
            },
            checked = dynamicActive,
            enabled = dynamicSupported,
            onCheckedChange = viewModel::setDynamicColor,
        )
    }

    item(key = "theme_color", contentType = "palette") {
        ThemeColorPaletteSection(
            selectedColor = themeColor,
            darkTheme = AppTheme.colors.isDark,
            dynamicActive = dynamicActive,
            onSelect = viewModel::setThemeColor,
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
        )
    }

    item(key = "amoled_dark", contentType = "toggle") {
        ToggleRow(
            title = "纯黑深色模式",
            subtitle = "深色模式下使用纯黑背景，适合 OLED 屏幕",
            checked = amoledDark,
            onCheckedChange = viewModel::setAmoledDark,
        )
    }
}

@Composable
private fun ThemeColorPaletteSection(
    selectedColor: ThemeColor,
    darkTheme: Boolean,
    dynamicActive: Boolean,
    onSelect: (ThemeColor) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val gridAlpha by animateFloatAsState(
        targetValue = if (dynamicActive) 0.42f else 1f,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "palette_alpha",
    )
    val rows = remember { ThemeColor.entries.chunked(4) }

    Column(modifier = modifier.fillMaxWidth()) {
        PaletteHeader(selectedColor, dynamicActive)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = gridAlpha },
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            rows.forEach { rowPresets ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowPresets.forEach { preset ->
                        ThemeColorSwatchCell(
                            preset = preset,
                            darkTheme = darkTheme,
                            selected = !dynamicActive && preset == selectedColor,
                            enabled = !dynamicActive,
                            onClick = { onSelect(preset) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(4 - rowPresets.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        if (dynamicActive) {
            Text(
                text = "关闭莫奈取色后可手动选择预设主题色",
                color = colors.ink3,
                style = FormHintStyle,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun PaletteHeader(selectedColor: ThemeColor, dynamicActive: Boolean) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "主题色",
            color = colors.ink,
            style = MaterialTheme.typography.bodyLarge,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (dynamicActive) {
                val primary = colors.primary
                val primarySoft = colors.primarySoft
                val secondary = lerp(primarySoft, primary, 0.42f)
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .drawBehind {
                            drawTriToneSwatch(primary, primarySoft, secondary, size.minDimension / 2f)
                        },
                )
            }
            Text(
                text = if (dynamicActive) "已跟随壁纸" else selectedColor.label,
                color = colors.ink3,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ThemeColorSwatchCell(
    preset: ThemeColor,
    darkTheme: Boolean,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val preview = remember(preset, darkTheme) { appColorsFor(preset, darkTheme) }
    val secondary = remember(preview) { lerp(preview.primarySoft, preview.primary, 0.42f) }
    val ringProgress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = Motion.enterTween(Motion.Medium),
        label = "swatch_ring",
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = "主题色 ${preset.label}"
                role = Role.RadioButton
                this.selected = selected
                if (enabled) onClick { onClick(); true } else disabled()
            }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .drawBehind {
                    drawSwatch(preview.primary, preview.primarySoft, secondary, colors.line, ringProgress)
                },
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = selected,
                enter = scaleIn(Motion.enterTween(Motion.Medium), initialScale = 0.6f) +
                    fadeIn(Motion.standardTween(Motion.Fast)),
                exit = scaleOut(Motion.exitTween(Motion.Fast), targetScale = 0.6f) +
                    fadeOut(Motion.fadeOutFast()),
            ) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(colors.bg)
                        .padding(1.5.dp)
                        .clip(CircleShape)
                        .background(preview.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = preview.onPrimary,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
        Text(
            text = preset.label,
            color = if (selected) colors.ink else colors.ink2,
            maxLines = 1,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            ),
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSwatch(
    primary: Color,
    primarySoft: Color,
    secondary: Color,
    line: Color,
    ringProgress: Float,
) {
    val innerRadius = 19.dp.toPx()
    drawTriToneSwatch(primary, primarySoft, secondary, innerRadius)
    val highlighted = ringProgress > 0.01f
    val stroke = if (highlighted) 2.dp.toPx() else 0.75.dp.toPx()
    drawCircle(
        color = if (highlighted) primary.copy(alpha = ringProgress) else line,
        radius = innerRadius + if (highlighted) 3.dp.toPx() + stroke / 2f else -stroke / 2f,
        style = Stroke(width = stroke),
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTriToneSwatch(
    primary: Color,
    primarySoft: Color,
    secondary: Color,
    radius: Float,
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val topLeft = Offset(center.x - radius, center.y - radius)
    val arcSize = Size(radius * 2f, radius * 2f)
    drawArc(color = primary, startAngle = 180f, sweepAngle = 180f, useCenter = true, topLeft = topLeft, size = arcSize)
    drawArc(color = primarySoft, startAngle = 90f, sweepAngle = 90f, useCenter = true, topLeft = topLeft, size = arcSize)
    drawArc(color = secondary, startAngle = 0f, sweepAngle = 90f, useCenter = true, topLeft = topLeft, size = arcSize)
}
