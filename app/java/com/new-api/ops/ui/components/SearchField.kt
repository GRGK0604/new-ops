package com.newapi.ops.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.EaseEmphasized
import com.newapi.ops.ui.theme.Motion
import dev.chrisbanes.haze.HazeState
import kotlin.math.roundToInt
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.newapi.ops.ui.theme.rememberIsReducedMotion
import kotlin.coroutines.coroutineContext

/**
 * In-page pill search field (`.psearch`: height 44dp, radius 22dp, font 15.5sp).
 *
 * [trailing] (optional) sits right after the typed text, before the clear button, e.g. a [TextLinkAction] that acts on
 * what the query matched. Tapping it leaves focus and the keyboard with the field. Like [FormTextField], the field stays
 * clear of the keyboard and a sticky bottom bar while it has focus ([keepInViewWhileEditing]).
 */
@Composable
fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearch: () -> Unit = {},
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .keepInViewWhileEditing()
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(colors.bg2)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = colors.ink3,
            modifier = Modifier.size(18.dp),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (query.isEmpty()) {
                Text(
                    text = placeholder,
                    color = colors.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.5.sp,
                    color = colors.ink,
                ),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        trailing?.invoke()
        AnimatedVisibility(
            visible = query.isNotEmpty(),
            enter = fadeIn(Motion.standardTween(Motion.Medium)),
            exit = fadeOut(Motion.fadeOutFast()),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable { onQueryChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "清空搜索",
                    tint = colors.ink3,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Prototype `.sbox` horizontal window-reveal search bar overlaid inside the 56dp top bar.
 * - Outer window `.sw` expands leftward from 40dp to full width (300ms open / 260ms close, EaseEmphasized).
 * - Inner field `.sf` has fixed full width and counter-shifts by `-(fullWidth - currentWidth)` so
 *   placeholder and typed text stay completely stationary in screen coordinates while revealed.
 * - Search icon `.si` glides along the window's left edge and scales 1.0 -> 0.82.
 * - Close button `.sx` fades in with 120ms delay (200ms EaseStandard) and out in 120ms EaseStandard.
 * - On close the field keeps its last text until it is next opened, so text never flashes blank mid-collapse.
 * - In compact state, `.sw` carries the frosted glass Haze backdrop both closed and expanded.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MorphingSearchBox(
    isSearching: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    onSearch: () -> Unit,
    hazeState: HazeState,
    glassProgress: () -> Float,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val reducedMotion = rememberIsReducedMotion()
    val density = LocalDensity.current
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val morph = remember { SearchMorphProgress(if (isSearching) 1f else 0f) }

    // What the field shows: the live query while open. Owners clear the query together with the open state, so once
    // closed the field keeps the text it last had while open, and the collapsing window never flashes blank. A closed
    // window is not placed at all (see the inner layout below), so the leftover is never seen; reopening shows the
    // live query again.
    val lastOpenQuery = remember { QueryHolder(query) }
    if (isSearching) lastOpenQuery.value = query
    val fieldText = if (isSearching) query else lastOpenQuery.value

    // Focus is only ever let go of when this field holds it: the search box must not clear focus that belongs to
    // something else (an input in a sheet, a form field).
    var fieldFocused by remember { mutableStateOf(false) }
    // IME dismissed by system back / gesture while typing here: drop focus so the cursor stops blinking (idle
    // redraws). Search stays open with its query. Reacts to the IME's visible -> hidden change only.
    val imeVisible = WindowInsets.isImeVisible
    var imeWasVisible by remember { mutableStateOf(imeVisible) }
    LaunchedEffect(imeVisible) {
        if (imeWasVisible && !imeVisible && fieldFocused) {
            focusManager.clearFocus(force = true)
        }
        imeWasVisible = imeVisible
    }
    // Closing (close button, back, or the owner) disables the field; if it still holds focus, let go of it and
    // of the keyboard.
    LaunchedEffect(isSearching, fieldFocused) {
        if (!isSearching && fieldFocused) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }
    val submitSearch: () -> Unit = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        onSearch()
    }

    // Focus + keyboard follow the user's tap on the search icon (an event), never the open state itself: the list
    // re-enters composition with search still open when coming back from a detail page, after a rotation or a process
    // restore, and none of those mean "I want to type". The request is not saved, so it never outlives this tap.
    var focusOnOpen by remember { mutableStateOf(false) }
    LaunchedEffect(isSearching, focusOnOpen) {
        // The field is disabled until the open state arrives, so the request waits for it.
        if (focusOnOpen && isSearching) {
            focusOnOpen = false
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    // Window width, solid fill and icon all follow this one progress (open t3 / close 260ms, EaseEmphasized).
    LaunchedEffect(isSearching) {
        val target = if (isSearching) 1f else 0f
        if (reducedMotion) {
            morph.snapTo(target)
        } else {
            morph.animateTo(target, if (isSearching) Motion.Slow else Motion.SearchClose)
        }
    }
    fun openProgress(): Float = morph.value
    // Solid fill (non-compact) rides on the shape: fully opaque once a quarter of the width has grown, so what
    // grows out of the icon is a visible filled shape; on close it stays until the last quarter.
    fun bgProgress(): Float = (morph.value / SearchFillFullAt).coerceIn(0f, 1f)

    val closeAlpha by animateFloatAsState(
        targetValue = if (isSearching) 1f else 0f,
        animationSpec = if (isSearching) Motion.fadeInAfterExit(Motion.Medium) else Motion.fadeOutFast(),
        label = "search_close_alpha",
    )

    val iconInteraction = remember { MutableInteractionSource() }
    val searchIcon = rememberVectorPainter(Icons.Default.Search)
    val iconPressed by iconInteraction.collectIsPressedAsState()

    val iconSizePx = with(density) { 40.dp.toPx() }
    val openIconInsetPx = with(density) { 2.dp.toPx() }

    BoxWithConstraints(modifier = modifier) {
        val fullW = constraints.maxWidth
        val fullH = constraints.maxHeight
        val minW = iconSizePx.roundToInt().coerceAtMost(fullW)
        val offPx = (fullW - minW).coerceAtLeast(0).toFloat()

        // Layer 1: Revealing window `.sw` + stationary inner field `.sf`
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                Box(
                    modifier = Modifier.frostedGlass(
                        hazeState = hazeState,
                        progress = glassProgress,
                        cornerRadius = { size -> size.height / 2f },
                        backgroundOverlay = {
                            val g = glassProgress()
                            val solidAlpha = bgProgress() * (1f - g)
                            if (solidAlpha > 0.01f) {
                                drawRect(color = colors.bg2.copy(alpha = solidAlpha))
                            }
                        },
                    ),
                ) {
                    // Inner field `.sf` measured at fixed `fullW` and shifted left by `-(fullW - curW)`
                    // so every character and placeholder stays completely stationary on screen.
                    Layout(
                        content = {
                            Box(modifier = Modifier.fillMaxSize()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(start = 38.dp, end = 38.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (fieldText.isEmpty()) {
                                        Text(
                                            text = placeholder,
                                            color = colors.ink3,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                                        )
                                    }
                                    BasicTextField(
                                        value = fieldText,
                                        // Disabled while closed, so edits only ever come from the open field.
                                        onValueChange = onQueryChange,
                                        enabled = isSearching,
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                                            fontSize = 15.5.sp,
                                            color = colors.ink,
                                        ),
                                        cursorBrush = SolidColor(colors.primary),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(
                                            onSearch = { submitSearch() },
                                            onDone = { submitSearch() },
                                            onGo = { submitSearch() },
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(focusRequester)
                                            .onFocusChanged { fieldFocused = it.isFocused },
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .padding(end = 2.dp)
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .graphicsLayer { alpha = closeAlpha }
                                        .clickable(
                                            enabled = isSearching,
                                            role = Role.Button,
                                            onClick = onClose,
                                        )
                                        .then(
                                            if (isSearching) {
                                                Modifier.clearAndSetSemantics {
                                                    contentDescription = "关闭搜索"
                                                    role = Role.Button
                                                    onClick { onClose(); true }
                                                }
                                            } else {
                                                Modifier.clearAndSetSemantics {}
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = null,
                                        tint = colors.ink3,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        },
                    ) { sfMeasurables, sfConstraints ->
                        val curW = sfConstraints.maxWidth
                        val curH = sfConstraints.maxHeight
                        val sfPlaceable = sfMeasurables.first().measure(Constraints.fixed(fullW, curH))
                        layout(curW, curH) {
                            if (openProgress() > 0.005f) {
                                sfPlaceable.placeRelative(curW - fullW, 0)
                            }
                        }
                    }
                }
            },
        ) { measurables, constraints ->
            val curW = (minW + (fullW - minW) * openProgress()).roundToInt().coerceIn(minW, fullW)
            val swPlaceable = measurables.first().measure(Constraints.fixed(curW, fullH))
            layout(fullW, fullH) {
                swPlaceable.placeRelative(fullW - curW, 0)
            }
        }

        // Layer 2: Moving & scaling search icon button `.si`
        val searchBtnAction: () -> Unit = {
            if (isSearching) {
                focusRequester.requestFocus()
                keyboardController?.show()
            } else {
                focusOnOpen = true
                onOpen()
            }
        }
        val searchBtnDesc = if (isSearching) "聚焦搜索框" else "搜索"
        Box(
            modifier = Modifier
                .size(40.dp)
                .graphicsLayer {
                    translationX = lerp(offPx, openIconInsetPx, openProgress())
                }
                .clip(CircleShape)
                .drawWithContent {
                    if (iconPressed && !isSearching) {
                        drawCircle(color = colors.bg3)
                    }
                    drawContent()
                }
                .clickable(
                    role = Role.Button,
                    interactionSource = iconInteraction,
                    indication = null,
                    onClick = searchBtnAction,
                )
                .clearAndSetSemantics {
                    contentDescription = searchBtnDesc
                    role = Role.Button
                    onClick { searchBtnAction(); true }
                },
            contentAlignment = Alignment.Center,
        ) {
            // Tint follows the fill and the glass progress, so it is resolved in the draw phase.
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .graphicsLayer {
                        val s = lerp(1f, 0.82f, openProgress())
                        scaleX = s
                        scaleY = s
                    }
                    .drawBehind {
                        val nonCompactTint = lerp(colors.ink2, colors.ink3, bgProgress())
                        val iconTint = lerp(nonCompactTint, colors.ink, glassProgress())
                        with(searchIcon) { draw(size, colorFilter = ColorFilter.tint(iconTint)) }
                    },
            )
        }
    }
}

/** The last query seen while the search was open; written and read during composition only, so not snapshot state. */
private class QueryHolder(var value: String)

/** Fraction of the open width at which the search window's solid fill is fully opaque. */
private const val SearchFillFullAt = 0.25f

/** Longest frame step the search morph's clock accepts (a bit over one 60Hz frame plus jitter). */
private const val MaxMorphFrameStepNanos = 25_000_000L

/**
 * Progress of the search window morph (0 closed, 1 open), eased with [EaseEmphasized].
 *
 * Its clock advances by at most [MaxMorphFrameStepNanos] per frame. Opening focuses the field and raises the
 * keyboard in the same frame, which costs a long frame or two; a wall-clock tween jumps over that gap, so most of the
 * width (the whole fast part of the curve) used to land in one step before anything was seen, and only the slow tail
 * stayed visible. With the capped step the full curve is shown; a dropped frame only delays it.
 * Honours the animator duration scale. Reversing mid-way restarts from the current value, like a tween.
 */
@Stable
private class SearchMorphProgress(initial: Float) {
    var value by mutableFloatStateOf(initial)
        private set

    fun snapTo(target: Float) {
        value = target
    }

    suspend fun animateTo(target: Float, durationMillis: Int) {
        val start = value
        if (start == target) return
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        val totalNanos = (durationMillis * 1_000_000L * scale).toLong()
        if (totalNanos <= 0L) {
            value = target
            return
        }
        var elapsed = 0L
        var last = Long.MIN_VALUE
        while (elapsed < totalNanos) {
            withFrameNanos { now ->
                if (last != Long.MIN_VALUE) elapsed += (now - last).coerceIn(0L, MaxMorphFrameStepNanos)
                last = now
                val f = (elapsed.toFloat() / totalNanos).coerceAtMost(1f)
                value = lerp(start, target, EaseEmphasized.transform(f))
            }
        }
        value = target
    }
}

