package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.EditorLayer
import com.example.model.TextAlignOption
import com.example.model.TextCaseMode
import com.example.model.TextLayer
import com.example.ui.StudioViewModel
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed

@Composable
fun FormatToolPanel(
    selectedLayer: EditorLayer?,
    onUpdateTextLayer: ((TextLayer) -> TextLayer) -> Unit,
    onApplyTextCase: (TextCaseMode) -> Unit
) {
    val textLayer = StudioViewModel.representativeTextLayer(selectedLayer)
    if (textLayer == null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Select a text layer to use Format options.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val textEnabled = !textLayer.locked
    val styleColors = StudioStyleTheme.colors
    val activeSegmentBg = styleColors.minimalistPrimary.copy(alpha = if (styleColors.isDark) 0.28f else 0.16f)
    val activeTextTint = styleColors.ink
    val inactiveTextTint = styleColors.ink
    val disabledAlpha = 0.35f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("format_tool_panel"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Row 1: B | I | U | S
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .neumorphicRecessed(cornerRadius = 14.dp)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FormatStyleToggleItem(
                label = "B",
                contentDesc = "Bold",
                selected = textLayer.isBold,
                enabled = textEnabled,
                fontWeight = FontWeight.Bold,
                fontStyle = FontStyle.Normal,
                textDecoration = TextDecoration.None,
                activeBg = activeSegmentBg,
                tint = (if (textLayer.isBold) activeTextTint else inactiveTextTint).let {
                    if (textEnabled) it else it.copy(alpha = disabledAlpha)
                },
                tag = "format_bold_button",
                modifier = Modifier.weight(1f),
                onClick = {
                    onUpdateTextLayer { it.copy(isBold = !it.isBold) }
                }
            )
            FormatStyleToggleItem(
                label = "I",
                contentDesc = "Italic",
                selected = textLayer.isItalic,
                enabled = textEnabled,
                fontWeight = FontWeight.Medium,
                fontStyle = FontStyle.Italic,
                textDecoration = TextDecoration.None,
                activeBg = activeSegmentBg,
                tint = (if (textLayer.isItalic) activeTextTint else inactiveTextTint).let {
                    if (textEnabled) it else it.copy(alpha = disabledAlpha)
                },
                tag = "format_italic_button",
                modifier = Modifier.weight(1f),
                onClick = {
                    onUpdateTextLayer { it.copy(isItalic = !it.isItalic) }
                }
            )
            FormatStyleToggleItem(
                label = "U",
                contentDesc = "Underline",
                selected = textLayer.isUnderline,
                enabled = textEnabled,
                fontWeight = FontWeight.Medium,
                fontStyle = FontStyle.Normal,
                textDecoration = TextDecoration.Underline,
                activeBg = activeSegmentBg,
                tint = (if (textLayer.isUnderline) activeTextTint else inactiveTextTint).let {
                    if (textEnabled) it else it.copy(alpha = disabledAlpha)
                },
                tag = "format_underline_button",
                modifier = Modifier.weight(1f),
                onClick = {
                    onUpdateTextLayer { it.copy(isUnderline = !it.isUnderline) }
                }
            )
            FormatStyleToggleItem(
                label = "S",
                contentDesc = "Strikethrough",
                selected = textLayer.isStrikethrough,
                enabled = textEnabled,
                fontWeight = FontWeight.Medium,
                fontStyle = FontStyle.Normal,
                textDecoration = TextDecoration.LineThrough,
                activeBg = activeSegmentBg,
                tint = (if (textLayer.isStrikethrough) activeTextTint else inactiveTextTint).let {
                    if (textEnabled) it else it.copy(alpha = disabledAlpha)
                },
                tag = "format_strikethrough_button",
                modifier = Modifier.weight(1f),
                onClick = {
                    onUpdateTextLayer { it.copy(isStrikethrough = !it.isStrikethrough) }
                }
            )
        }

        // Row 2: [AA | Aa | aa]  +  [Left | Center | Right]
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left capsule: Text Case
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .neumorphicRecessed(cornerRadius = 14.dp)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val caseItems = listOf(
                    Triple(TextCaseMode.UPPERCASE, "AA", "Uppercase"),
                    Triple(TextCaseMode.TITLE_CASE, "Aa", "Title Case"),
                    Triple(TextCaseMode.LOWERCASE, "aa", "Lowercase")
                )
                caseItems.forEach { (mode, textLabel, desc) ->
                    val isCaseSelected = textLayer.textCaseMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(
                                if (isCaseSelected) {
                                    Modifier.neumorphicRaised(
                                        cornerRadius = 10.dp,
                                        surfaceOverride = activeSegmentBg,
                                        selectedBorderColor = styleColors.minimalistPrimary.copy(alpha = 0.65f)
                                    )
                                } else {
                                    Modifier.clip(RoundedCornerShape(10.dp))
                                }
                            )
                            .clickable(enabled = textEnabled) { onApplyTextCase(mode) }
                            .semantics { contentDescription = desc }
                            .testTag("format_case_${mode.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = textLabel,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (textEnabled) {
                                if (isCaseSelected) activeTextTint else inactiveTextTint
                            } else {
                                inactiveTextTint.copy(alpha = disabledAlpha)
                            },
                            maxLines = 1
                        )
                    }
                }
            }

            // Right capsule: Text Alignment
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .neumorphicRecessed(cornerRadius = 14.dp)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val alignItems = listOf(
                    TextAlignOption.LEFT to "Align Left",
                    TextAlignOption.CENTER to "Align Center",
                    TextAlignOption.RIGHT to "Align Right"
                )
                alignItems.forEach { (alignOpt, desc) ->
                    val isAlignSelected = textLayer.explicitAlign == alignOpt
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(
                                if (isAlignSelected) {
                                    Modifier.neumorphicRaised(
                                        cornerRadius = 10.dp,
                                        surfaceOverride = activeSegmentBg,
                                        selectedBorderColor = styleColors.minimalistPrimary.copy(alpha = 0.65f)
                                    )
                                } else {
                                    Modifier.clip(RoundedCornerShape(10.dp))
                                }
                            )
                            .clickable(enabled = textEnabled) {
                                onUpdateTextLayer { current ->
                                    if (current.explicitAlign == alignOpt) {
                                        current.copy(align = TextAlignOption.LEFT, explicitAlign = null)
                                    } else {
                                        current.copy(align = alignOpt, explicitAlign = alignOpt)
                                    }
                                }
                            }
                            .semantics { contentDescription = desc }
                            .testTag("format_align_${alignOpt.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        val iconTint = if (textEnabled) {
                            if (isAlignSelected) activeTextTint else inactiveTextTint
                        } else {
                            inactiveTextTint.copy(alpha = disabledAlpha)
                        }
                        FormatAlignBarsIcon(align = alignOpt, tint = iconTint)
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatStyleToggleItem(
    label: String,
    contentDesc: String,
    selected: Boolean,
    enabled: Boolean,
    fontWeight: FontWeight,
    fontStyle: FontStyle,
    textDecoration: TextDecoration,
    activeBg: Color,
    tint: Color,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val styleColors = StudioStyleTheme.colors
    val itemModifier = if (selected) {
        modifier
            .fillMaxHeight()
            .neumorphicRaised(
                cornerRadius = 10.dp,
                surfaceOverride = activeBg,
                selectedBorderColor = styleColors.minimalistPrimary.copy(alpha = 0.65f)
            )
    } else {
        modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(10.dp))
    }
    Box(
        modifier = itemModifier
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = contentDesc }
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 18.sp,
            fontFamily = FontFamily.Serif,
            fontWeight = fontWeight,
            fontStyle = fontStyle,
            textDecoration = textDecoration,
            color = tint
        )
    }
}

@Composable
private fun FormatAlignBarsIcon(align: TextAlignOption, tint: Color) {
    Canvas(modifier = Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val strokePx = 1.8.dp.toPx()
        val widths = listOf(0.88f, 0.56f, 0.88f, 0.44f)
        val ys = listOf(0.20f, 0.40f, 0.60f, 0.80f)
        widths.forEachIndexed { idx, wf ->
            val lineW = w * wf
            val startX = when (align) {
                TextAlignOption.LEFT -> 0f
                TextAlignOption.CENTER -> (w - lineW) * 0.5f
                TextAlignOption.RIGHT -> w - lineW
            }
            val y = h * ys[idx]
            drawLine(
                color = tint,
                start = Offset(startX, y),
                end = Offset(startX + lineW, y),
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
        }
    }
}

