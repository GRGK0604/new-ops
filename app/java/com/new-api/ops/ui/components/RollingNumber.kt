package com.newapi.ops.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import com.newapi.ops.ui.theme.EaseEmphasized
import com.newapi.ops.ui.theme.EaseStandard
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.rememberIsReducedMotion
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * 统计数字：值变化时像里程表一样逐位滚到新值（t3，EaseEmphasized），增大向上滚、减小向下滚。
 *
 * - 默认首次出现直接显示，不从 0 滚起（全局一致）；之后每变一次滚一次。若调用方需要首次揭示时滚动
 *   （例如筛选胶囊的计数从无到有加载出来），可显式传入 [initialText]（开启系统减弱动效时忽略）。
 * - 只有数字滚动。货币符号、小数点、千分位、K/M、单位文字原样不动；它们本身变了就原地交叉淡化
 *   （t1 淡出 → 淡入）。新旧文本结构对不上（如「—」→「98.5%」）时整体交叉淡化。
 * - [unitKey] 表示数值的口径（单位、格式）。它变了（如趋势图从「请求」切到「消耗」），新旧值不可比，
 *   整个文本交叉淡化，不逐位滚动；同一口径下的变化（如点选另一天的柱子）才逐位滚动。
 * - 位数增减时，新增的位在 t3 内展开宽度；变窄的位先等旧内容淡完再收起，旧内容不会被裁掉。
 * - 逐位位移和透明度只在 graphicsLayer 里读；宽度只在 layout 阶段读，动画期间不重组。
 * - 读屏只给最终值；静止时就是一个普通 [Text]。
 * - 不要用在懒加载列表的行里：行被复用时会误触发滚动。
 */
@Composable
fun RollingNumber(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    unitKey: Any? = null,
    initialText: String = text,
) {
    val reducedMotion = rememberIsReducedMotion()
    var shown by remember { mutableStateOf(if (reducedMotion) text else initialText) }
    var shownUnit by remember { mutableStateOf(unitKey) }
    var slots by remember { mutableStateOf<List<RollSlot>?>(null) }
    val progress = remember { Animatable(1f) }

    LaunchedEffect(text, unitKey) {
        val sameUnit = unitKey == shownUnit
        shownUnit = unitKey
        if (reducedMotion) {
            slots = null
            shown = text
            return@LaunchedEffect
        }
        if (text != shown) {
            // 滚动途中又变了：从屏幕上此刻的位置（含停在两格之间的小数位置）接着滚到最新值，不先跳回上一个目标。
            val running = slots
            val start = if (running != null) visibleState(running, progress.value) else RollStart(shown, null)
            slots = if (sameUnit) planRoll(start, text) else listOf(RollSlot.Swap(start.text, text))
            shown = text
            progress.snapTo(0f)
        }
        // 也覆盖「上一次被打断、目标又变回来」：把剩下的一段播完，不会停在半路。
        if (slots == null) return@LaunchedEffect
        val remainingMs = ((1f - progress.value) * Motion.Slow).roundToInt()
        progress.animateTo(1f, tween(remainingMs, easing = LinearEasing))
        slots = null
    }

    val outer = modifier.clearAndSetSemantics { contentDescription = text }
    val current = slots
    if (current == null) {
        Text(text = shown, color = color, style = style, maxLines = 1, softWrap = false, modifier = outer)
        return
    }
    val t = { progress.value }
    Row(modifier = outer, verticalAlignment = Alignment.Top) {
        current.forEach { slot ->
            when (slot) {
                is RollSlot.Fixed -> Text(text = slot.text, color = color, style = style, maxLines = 1, softWrap = false)
                is RollSlot.Digit -> DigitColumn(slot, t, style, color)
                is RollSlot.Swap -> SwapCell(slot, t, style, color)
            }
        }
    }
}

private sealed interface RollSlot {
    class Fixed(val text: String) : RollSlot

    /**
     * 一位数字的滚轴。数字条第 k 行是 (low + k) mod 10，共 [gaps] + 1 行；
     * 动画从第 [fromLine] 行（可为小数，接续上一次滚到一半的位置）滚到第 [toLine] 行。
     */
    class Digit(val low: Int, val gaps: Int, val fromLine: Float, val toLine: Float) : RollSlot {
        val strip: String = (0..gaps).joinToString("\n") { Math.floorMod(low + it, 10).toString() }

        fun line(eased: Float): Float = fromLine + (toLine - fromLine) * eased

        /** 此刻显示的数字（0 ≤ 值 < 10，小数表示停在两格之间）。 */
        fun valueAt(eased: Float): Float = floorModF(low + line(eased), 10f)
    }

    class Swap(val from: String, val to: String) : RollSlot
}

/** 起始状态：屏幕上的文字，以及其中每个数字位此刻的小数位置（null 表示都停在整格上）。 */
private class RollStart(val text: String, val digitPositions: FloatArray?)

/** 正在播放的计划在进度 [t] 处屏幕上的样子：数字位取当前小数位置，交叉淡化的位取当前占主导的一边。 */
private fun visibleState(slots: List<RollSlot>, t: Float): RollStart {
    val eased = EaseEmphasized.transform(t)
    val text = StringBuilder()
    val positions = ArrayList<Float>()
    slots.forEach { slot ->
        when (slot) {
            is RollSlot.Fixed -> slot.text.forEach { text.append(it); positions += Float.NaN }
            is RollSlot.Digit -> {
                val v = slot.valueAt(eased)
                text.append(Math.floorMod(v.roundToInt(), 10))
                positions += v
            }
            is RollSlot.Swap -> (if (t * FadeOutShare >= 1f) slot.to else slot.from).forEach { text.append(it); positions += Float.NaN }
        }
    }
    return RollStart(text.toString(), positions.toFloatArray())
}

/** 数字段：连续数字，中间可夹千分位逗号或小数点。 */
private val NumberRun = Regex("""\d+(?:[.,]\d+)*""")

private class Token(val text: String, val start: Int, val isNumber: Boolean)

private fun tokenize(s: String): List<Token> {
    val out = ArrayList<Token>()
    var last = 0
    NumberRun.findAll(s).forEach { m ->
        if (m.range.first > last) out += Token(s.substring(last, m.range.first), last, false)
        out += Token(m.value, m.range.first, true)
        last = m.range.last + 1
    }
    if (last < s.length) out += Token(s.substring(last), last, false)
    return out
}

private fun planRoll(start: RollStart, to: String): List<RollSlot> {
    val from = start.text
    val a = tokenize(from)
    val b = tokenize(to)
    if (a.size != b.size || a.indices.any { a[it].isNumber != b[it].isNumber }) {
        return listOf(RollSlot.Swap(from, to))
    }
    val slots = ArrayList<RollSlot>()
    val fixed = StringBuilder()
    fun flushFixed() {
        if (fixed.isNotEmpty()) {
            slots += RollSlot.Fixed(fixed.toString())
            fixed.setLength(0)
        }
    }
    for (i in a.indices) {
        val x = a[i].text
        val y = b[i].text
        if (!a[i].isNumber) {
            if (x == y) {
                fixed.append(y)
            } else {
                flushFixed()
                slots += RollSlot.Swap(x, y)
            }
            continue
        }
        // 数字段按个位右对齐逐位比较；方向由整段数值大小决定，所有位同向滚。
        val up = numberValue(y) >= numberValue(x)
        val n = maxOf(x.length, y.length)
        for (k in 0 until n) {
            val ix = x.length - n + k
            val cx = x.getOrNull(ix)
            val cy = y.getOrNull(y.length - n + k)
            val position = start.digitPositions?.getOrNull(a[i].start + ix)?.takeIf { !it.isNaN() }
            val settled = position == null || position == position.toInt().toFloat()
            when {
                cx == cy && settled -> fixed.append(cy)
                cx != null && cy != null && cx.isDigit() && cy.isDigit() -> {
                    flushFixed()
                    slots += digitSlot(position ?: (cx - '0').toFloat(), cy - '0', up)
                }
                else -> {
                    flushFixed()
                    slots += RollSlot.Swap(cx?.toString().orEmpty(), cy?.toString().orEmpty())
                }
            }
        }
    }
    flushFixed()
    return slots
}

private fun numberValue(s: String): Double = s.replace(",", "").toDoubleOrNull() ?: 0.0

private fun floorModF(x: Float, m: Float): Float = ((x % m) + m) % m

/**
 * 从小数位置 [from]（0 ≤ from < 10）沿 [up] 方向滚到整数 [to]，最多走不到一整圈。
 * 例外：停在半格、目标就在反方向不到一格处时，直接退回去，避免多转一圈。
 */
private fun digitSlot(from: Float, to: Int, up: Boolean): RollSlot.Digit {
    val forward = if (up) floorModF(to - from, 10f) else floorModF(from - to, 10f)
    val backward = 10f - forward
    val goUp = if (backward < 1f && forward > backward) !up else up
    val distance = if (goUp == up) forward else backward
    val end = if (goUp) from + distance else from - distance
    val low = floor(minOf(from, end)).toInt()
    val high = ceil(maxOf(from, end)).toInt()
    return RollSlot.Digit(low = low, gaps = high - low, fromLine = from - low, toLine = end - low)
}

private class LinePitch {
    var px = 0f
}

/** 一位数字的滚轴：多行数字条裁到一行高，在 graphicsLayer 里按行距平移。 */
@Composable
private fun DigitColumn(slot: RollSlot.Digit, progress: () -> Float, style: TextStyle, color: Color) {
    val pitch = remember { LinePitch() }
    val centered = remember(style) { style.copy(textAlign = TextAlign.Center) }
    Text(
        text = slot.strip,
        color = color,
        style = centered,
        softWrap = false,
        onTextLayout = { layout ->
            pitch.px = if (layout.lineCount > 1) layout.getLineBaseline(1) - layout.getLineBaseline(0) else 0f
        },
        modifier = Modifier
            .clipToBounds()
            .layout { measurable, constraints ->
                val strip = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                val oneLine = (strip.height - slot.gaps * pitch.px).roundToInt().coerceAtLeast(0)
                layout(strip.width, oneLine) {
                    strip.placeWithLayer(0, 0) {
                        translationY = -slot.line(EaseEmphasized.transform(progress())) * pitch.px
                    }
                }
            },
    )
}

/**
 * 非数字、增减的位或整段换口径：旧的用 t1 淡出，新的随后淡入。不裁剪，旧内容始终完整地淡出。
 * 变宽时宽度在 t3 内展开（新内容淡入时位置基本已让出）；变窄时先保持旧宽度，等旧内容淡完再用剩下的时间收起。
 */
@Composable
private fun SwapCell(slot: RollSlot.Swap, progress: () -> Float, style: TextStyle, color: Color) {
    Layout(
        content = {
            Text(text = slot.from, color = color, style = style, maxLines = 1, softWrap = false)
            Text(text = slot.to, color = color, style = style, maxLines = 1, softWrap = false)
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity, minHeight = 0)
        val old = measurables[0].measure(loose)
        val new = measurables[1].measure(loose)
        val width = when {
            old.width == new.width -> new.width
            new.width > old.width -> {
                val eased = EaseEmphasized.transform(progress())
                (old.width + (new.width - old.width) * eased).roundToInt()
            }
            else -> {
                val afterFade = ((progress() - 1f / FadeOutShare) / (1f - 1f / FadeOutShare)).coerceIn(0f, 1f)
                (old.width + (new.width - old.width) * EaseEmphasized.transform(afterFade)).roundToInt()
            }
        }
        layout(width, maxOf(old.height, new.height)) {
            old.placeWithLayer(0, 0) { alpha = 1f - EaseStandard.transform((progress() * FadeOutShare).coerceIn(0f, 1f)) }
            new.placeWithLayer(0, 0) {
                alpha = EaseStandard.transform(((progress() - 1f / FadeOutShare) / (1f - 1f / FadeOutShare)).coerceIn(0f, 1f))
            }
        }
    }
}

/** 生成与 [text] 等位数的全零起滚文本（保留非数字字符），配合等宽数字避免首次滚入时宽度跳动。 */
internal fun zeroSeedFor(text: String): String =
    text.map { if (it.isDigit()) '0' else it }.joinToString("")

/** t3 / t1：旧内容在前 t1 内淡完。 */
private val FadeOutShare = Motion.Slow.toFloat() / Motion.Fast
