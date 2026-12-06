package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.StudioTeal
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Smooth, notch-free 0%–100% linear slider inset comfortably from screen edges.
 * - Direct 1:1 thumb tracking (no center spring-back, no tick marks, no OFF or infinity badges).
 * - Horizontal inset prevents edge-to-edge thumb dragging near screen corners.
 */
@Composable
fun InfiniteSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit = {},
    minValue: Float = 0f,
    maxValue: Float? = null,
    wrapPeriod: Float? = null,
    sensitivityPerFullSwipe: Float = 100f,
    showOffAtMin: Boolean = false,
    enabled: Boolean = true,
    accessibilityLabel: String = "Slider",
    label: String = "",
    sliderTag: String? = null,
    formattedValue: String = "",
    horizontalInset: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    val resolvedAccessibilityLabel = if (accessibilityLabel != "Slider" && accessibilityLabel != "Infinite slider") {
        accessibilityLabel
    } else {
        label.ifBlank { "Slider" }
    }
    val style = StudioStyleTheme.colors

    val effectiveMax = when {
        wrapPeriod != null && wrapPeriod > 0f -> minValue + wrapPeriod
        maxValue != null && maxValue > minValue -> maxValue
        else -> minValue + sensitivityPerFullSwipe.coerceAtLeast(100f)
    }
    val rangeSpan = (effectiveMax - minValue).coerceAtLeast(0.0001f)

    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val latestMin by rememberUpdatedState(minValue)
    val latestMax by rememberUpdatedState(effectiveMax)
    val latestWrap by rememberUpdatedState(wrapPeriod)

    val normalizedFill = when {
        wrapPeriod != null && wrapPeriod > 0f -> {
            val wrapped = ((value - minValue) % wrapPeriod + wrapPeriod) % wrapPeriod
            (wrapped / wrapPeriod).coerceIn(0f, 1f)
        }
        else -> ((value - minValue) / rangeSpan).coerceIn(0f, 1f)
    }

    val trackBg = if (style.isDark) {
        Color(0xFF141B34).copy(alpha = 0.88f)
    } else {
        Color(0xFFE3EBF8).copy(alpha = 0.94f)
    }
    val accentBlue = MinimalistRoyalBlue
    val accentCyan = StudioTeal
    val thumbFill = if (style.isDark) Color(0xFF283562) else Color.White

    Box(
        modifier = modifier
            .let { if (sliderTag != null) it.testTag(sliderTag) else it }
            .fillMaxWidth()
            .padding(horizontal = horizontalInset)
            .height(46.dp)
            .minimumInteractiveComponentSize()
            .semantics {
                contentDescription = resolvedAccessibilityLabel
                stateDescription = when {
                    formattedValue.isNotEmpty() -> formattedValue
                    else -> "${(normalizedFill * 100f).roundToInt()}%"
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                fun mapXToValue(posX: Float, widthPx: Int): Float {
                    val w = widthPx.toFloat().coerceAtLeast(1f)
                    val thumbHalfW = (7.dp.toPx()).coerceAtMost(w * 0.25f)
                    val usable = (w - thumbHalfW * 2f).coerceAtLeast(1f)
                    val frac = ((posX - thumbHalfW) / usable).coerceIn(0f, 1f)
                    val span = (latestMax - latestMin).coerceAtLeast(0.0001f)
                    val wrap = latestWrap
                    return if (wrap != null && wrap > 0f) {
                        val raw = latestMin + frac * wrap
                        if (frac >= 0.9995f) latestMin + wrap else raw
                    } else {
                        (latestMin + frac * span).coerceIn(latestMin, latestMax)
                    }
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    latestOnValueChange(mapXToValue(down.position.x, size.width))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                        if (change == null || !change.pressed) {
                            latestOnFinished()
                            break
                        }
                        if (abs(change.positionChange().x) > 0.01f || abs(change.positionChange().y) > 0.01f) {
                            change.consume()
                            latestOnValueChange(mapXToValue(change.position.x, size.width))
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cy = h * 0.5f
            val thumbW = 14.dp.toPx().coerceAtMost(w * 0.45f)
            val thumbHalfW = thumbW * 0.5f
            val thumbH = 30.dp.toPx().coerceAtMost(h - 4.dp.toPx())
            val thumbCorner = CornerRadius(thumbHalfW, thumbHalfW)
            val usableW = (w - thumbW).coerceAtLeast(1f)
            val thumbX = (thumbHalfW + normalizedFill * usableW).coerceIn(thumbHalfW, (w - thumbHalfW).coerceAtLeast(thumbHalfW))

            val trackH = 7.dp.toPx()
            val trackTop = cy - trackH * 0.5f
            val trackCorner = CornerRadius(trackH * 0.5f, trackH * 0.5f)
            val fillLeft = thumbHalfW

            // Recessed track capsule (smooth, no ticks or notches)
            drawRoundRect(
                color = trackBg,
                topLeft = Offset(fillLeft, trackTop),
                size = Size(usableW, trackH),
                cornerRadius = trackCorner
            )
            drawRoundRect(
                color = style.glassBorderSubtle,
                topLeft = Offset(fillLeft, trackTop),
                size = Size(usableW, trackH),
                cornerRadius = trackCorner,
                style = Stroke(width = 1.dp.toPx())
            )

            // Active smooth gradient fill from 0% up to thumb position
            val fillWidth = (thumbX - fillLeft).coerceAtLeast(0f)
            if (fillWidth > 0.5f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            accentBlue.copy(alpha = 0.85f),
                            accentCyan.copy(alpha = 0.92f)
                        ),
                        startX = fillLeft,
                        endX = thumbX.coerceAtLeast(fillLeft + 1f)
                    ),
                    topLeft = Offset(fillLeft, trackTop),
                    size = Size(fillWidth, trackH),
                    cornerRadius = trackCorner
                )
            }

            // Soft shadow + tall vertical rounded pill handle extending above & below track
            val thumbLeft = thumbX - thumbHalfW
            val thumbTop = cy - thumbH * 0.5f
            drawRoundRect(
                color = style.neuShadow.copy(alpha = 0.45f),
                topLeft = Offset(thumbLeft + 1.dp.toPx(), thumbTop + 1.8.dp.toPx()),
                size = Size(thumbW, thumbH),
                cornerRadius = thumbCorner
            )
            drawRoundRect(
                color = thumbFill,
                topLeft = Offset(thumbLeft, thumbTop),
                size = Size(thumbW, thumbH),
                cornerRadius = thumbCorner
            )
            drawRoundRect(
                color = style.glassBorderHighlight,
                topLeft = Offset(thumbLeft, thumbTop),
                size = Size(thumbW, thumbH),
                cornerRadius = thumbCorner,
                style = Stroke(width = 1.2.dp.toPx())
            )
            val barW = 2.6.dp.toPx()
            val barH = thumbH * 0.48f
            drawRoundRect(
                color = if (normalizedFill <= 0.002f) Color.Gray.copy(alpha = 0.65f) else accentBlue,
                topLeft = Offset(thumbX - barW * 0.5f, cy - barH * 0.5f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f)
            )
        }
    }
}

/**
 * Convenience labeled row wrapper for [InfiniteSlider].
 */
@Composable
fun InfiniteSliderRow(
    label: String,
    valueText: String = "",
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit = {},
    minValue: Float = 0f,
    maxValue: Float? = null,
    wrapPeriod: Float? = null,
    sensitivityPerFullSwipe: Float = 100f,
    showOffAtMin: Boolean = false,
    enabled: Boolean = true,
    sliderTag: String,
    formatValue: ((Float) -> String)? = null,
    horizontalInset: Dp = 36.dp,
    trailingHeaderContent: (@Composable () -> Unit)? = null
) {
    val resolvedMax = when {
        wrapPeriod != null && wrapPeriod > 0f -> minValue + wrapPeriod
        maxValue != null && maxValue > minValue -> maxValue
        else -> minValue + sensitivityPerFullSwipe.coerceAtLeast(100f)
    }
    val pct = (((value - minValue) / (resolvedMax - minValue).coerceAtLeast(0.0001f)) * 100f)
        .roundToInt().coerceIn(0, 100)
    val resolvedValueText = formatValue?.invoke(value) ?: valueText.ifBlank { "$pct%" }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = resolvedValueText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                trailingHeaderContent?.invoke()
            }
        }
        InfiniteSlider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            minValue = minValue,
            maxValue = maxValue,
            wrapPeriod = wrapPeriod,
            sensitivityPerFullSwipe = sensitivityPerFullSwipe,
            showOffAtMin = showOffAtMin,
            enabled = enabled,
            accessibilityLabel = label,
            formattedValue = resolvedValueText,
            horizontalInset = horizontalInset,
            modifier = Modifier.testTag(sliderTag)
        )
    }
}

