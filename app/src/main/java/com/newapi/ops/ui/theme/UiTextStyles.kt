package com.newapi.ops.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// 跨组件复用的预分配文字样式，避免组合阶段反复 TextStyle.copy()。
// 单文件专属的样式直接定义在各自组件文件顶部为 private val。

// 列表行 / 计数 / 摘要
val RowValueStyle = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 15.sp,
    lineHeight = 22.sp,
    letterSpacing = 0.sp,
    fontFeatureSettings = "tnum",
)

val RowIdStyle = TextStyle(
    fontWeight = FontWeight.Normal,
    fontSize = 12.sp,
    lineHeight = 18.sp,
    letterSpacing = 0.sp,
    fontFeatureSettings = "tnum",
)

val SummaryLineStyle = TextStyle(
    fontWeight = FontWeight.Normal,
    fontSize = 12.5.sp,
    lineHeight = 18.sp,
    letterSpacing = 0.sp,
    fontFeatureSettings = "tnum",
)

val LabelMediumTabularStyle = AppTypography.labelMedium.copy(fontFeatureSettings = "tnum")

// 筛选胶囊与标签
val ChipLabelStyle = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 13.5.sp,
    lineHeight = 20.sp,
    letterSpacing = 0.sp,
)

val ChipCountTabularStyle = TextStyle(
    fontWeight = FontWeight.Normal,
    fontSize = 13.5.sp,
    lineHeight = 20.sp,
    letterSpacing = 0.sp,
    fontFeatureSettings = "tnum",
)

/** `.tag` 12.5px mono */
val TagMonoStyle = MonoTextStyle.copy(fontSize = 12.5.sp, lineHeight = 18.sp)

// 详情页与区块标题
/** `.d-head h2` 22/30 600 */
val DetailTitleStyle = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 30.sp)

/** `.d-head .st` 13px */
val DetailStatusStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum")

/** `.dl .k` 14.5px */
val DetailKeyStyle = TextStyle(fontSize = 14.5.sp, lineHeight = 20.sp)

/** `.dh` / `.grp-t` 12.5px 500 */
val SectionCaptionStyle = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 12.5.sp,
    lineHeight = 18.sp,
    fontFeatureSettings = "tnum",
)

// 按钮与链接
/** `.btn` 14px 500 */
val PillButtonStyle = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp)

val LinkStyle = TextStyle(fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)

// 表单
/** `.f-l` 12.5px 600 */
val FormLabelStyle = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, lineHeight = 18.sp)

/** `.hint` 12px */
val FormHintStyle = TextStyle(fontSize = 12.sp, lineHeight = 17.sp)

/** `.map-r .input` / `.addrow .input` 14px mono */
val PillInputMonoStyle = MonoTextStyle.copy(fontSize = 14.sp, lineHeight = 20.sp)
val PillInputStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
