package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fonts.FontClassification
import com.example.fonts.FontDiagnosticsSnapshot
import com.example.fonts.FontImportProgress
import com.example.fonts.FontMetadata
import com.example.fonts.FontRenderEngine
import com.example.fonts.FontSource
import com.example.fonts.ImportHistoryEntry
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAzure
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioPurple
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.glassSurface
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed
import com.example.ui.theme.studioFilterChipColors
import com.example.ui.theme.studioTextButtonColors
import kotlin.math.roundToInt

private enum class FontFilterCategory(val label: String) {
    ALL("All"),
    STANDARD("Standard"),
    COLOR_EMOJI("Color Emoji"),
    SYMBOLS("Symbols"),
    IMPORTED("Imported")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FontLibrarySheet(
    fonts: List<FontMetadata>,
    selectedFontId: String,
    renderEngine: FontRenderEngine,
    importProgress: FontImportProgress,
    importHistory: List<ImportHistoryEntry>,
    diagnostics: FontDiagnosticsSnapshot,
    onSelectFont: (String) -> Unit,
    onImportFontsClick: () -> Unit,
    onImportArchiveClick: () -> Unit,
    onDeleteFont: (String) -> Unit,
    onClearImportStatus: () -> Unit,
    onRefreshDiagnostics: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeFilter by remember { mutableStateOf(FontFilterCategory.ALL) }
    var inspectedFont by remember { mutableStateOf<FontMetadata?>(null) }

    val filteredFonts = remember(fonts, activeFilter) {
        fonts.filter { font ->
            when (activeFilter) {
                FontFilterCategory.ALL -> true
                FontFilterCategory.STANDARD -> font.classification == FontClassification.STANDARD_TEXT
                FontFilterCategory.COLOR_EMOJI ->
                    font.classification == FontClassification.COLOR_EMOJI ||
                        font.classification == FontClassification.MIXED_TEXT_COLOR_EMOJI
                FontFilterCategory.SYMBOLS -> font.classification == FontClassification.SYMBOL_UNICODE
                FontFilterCategory.IMPORTED -> font.source == FontSource.IMPORTED
            }
        }
    }

    val styleColors = StudioStyleTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = styleColors.glassFillStrong,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top bar: Back | Fonts (N) | Single top-right Import button (handles ZIP/RAR/7Z/TTF/OTF/TTC/WOFF)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Close")
                }
                Text(
                    text = "Fonts (${filteredFonts.size})",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Button(
                    onClick = onImportFontsClick,
                    colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue, contentColor = Color.White),
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("font_library_top_import_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Import Fonts", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Import", fontWeight = FontWeight.Bold)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FontFilterCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = activeFilter == cat,
                        onClick = { activeFilter = cat },
                        colors = studioFilterChipColors(),
                        label = { Text(cat.label) }
                    )
                }
            }

            if (importProgress.isImporting || importProgress.summaryMessage != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassSurface(shape = RoundedCornerShape(14.dp), elevated = true)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (importProgress.isImporting) {
                            Text(
                                text = "${importProgress.currentFile} (${importProgress.processed}/${importProgress.total})",
                                style = MaterialTheme.typography.labelLarge
                            )
                            LinearProgressIndicator(
                                progress = {
                                    if (importProgress.total > 0)
                                        importProgress.processed.toFloat() / importProgress.total
                                    else 0f
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = importProgress.summaryMessage.orEmpty(),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = styleColors.ink,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = onClearImportStatus,
                                    colors = studioTextButtonColors()
                                ) {
                                    Text("OK")
                                }
                            }
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                if (activeFilter == FontFilterCategory.ALL) {
                    val isSystemSelected = selectedFontId == com.example.fonts.FontRepository.SYSTEM_DEFAULT_FONT_ID ||
                        fonts.none { it.id == selectedFontId }
                    item(key = "system_default_card", contentType = "font_card") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .neumorphicRaised(
                                    cornerRadius = 16.dp,
                                    surfaceOverride = if (isSystemSelected) styleColors.minimalistPrimary.copy(alpha = 0.16f) else styleColors.neuSurface,
                                    selectedBorderColor = if (isSystemSelected) styleColors.minimalistPrimary else null,
                                    borderWidth = if (isSystemSelected) 1.5.dp else 1.dp
                                )
                                .clickable {
                                    onSelectFont(com.example.fonts.FontRepository.SYSTEM_DEFAULT_FONT_ID)
                                    onDismiss()
                                }
                                .testTag("font_card_system_default")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "System Default (Android)",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Aa Bb Cc 123",
                                        fontSize = 20.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                if (isSystemSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = styleColors.ink,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (filteredFonts.isEmpty()) {
                    item(key = "empty_font_library_hint") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .neumorphicRecessed(cornerRadius = 14.dp)
                                .padding(14.dp)
                        ) {
                            Text(
                                text = "No imported fonts yet. Tap Import above to load .ttf, .otf, .ttc, .woff, or font archives (.zip, .rar, .7z, .tar).",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                items(
                    items = filteredFonts,
                    key = { it.id },
                    contentType = { "font_card" }
                ) { font ->
                    FontPreviewCard(
                        font = font,
                        isSelected = font.id == selectedFontId,
                        renderEngine = renderEngine,
                        onSelect = {
                            onSelectFont(font.id)
                            onDismiss()
                        },
                        onInspect = { inspectedFont = font },
                        onDelete = if (font.source == FontSource.IMPORTED && !font.isDefaultMandatory) {
                            { onDeleteFont(font.id) }
                        } else null
                    )
                }
            }
        }
    }

    inspectedFont?.let { font ->
        FontDetailZoomDialog(
            font = font,
            renderEngine = renderEngine,
            onSelectAndClose = {
                onSelectFont(font.id)
                inspectedFont = null
                onDismiss()
            },
            onDismiss = { inspectedFont = null }
        )
    }
}

@Composable
private fun FontPreviewCard(
    font: FontMetadata,
    isSelected: Boolean,
    renderEngine: FontRenderEngine,
    onSelect: () -> Unit,
    onInspect: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val badgeColor = when {
        font.source == FontSource.IMPORTED -> StudioPurple
        font.classification == FontClassification.COLOR_EMOJI -> StudioEmerald
        font.classification == FontClassification.SYMBOL_UNICODE -> StudioAmber
        else -> StudioAzure
    }
    val badgeLabel = when {
        font.source == FontSource.IMPORTED -> "Imported"
        else -> font.classification.badgeName
    }
    val previewSample = remember(font.id) {
        when (font.classification) {
            FontClassification.COLOR_EMOJI -> "😀 🥰 🚀 🌈 🎨 ✨"
            FontClassification.MIXED_TEXT_COLOR_EMOJI -> "Aa Bb 123 😀 🚀 🎨"
            FontClassification.SYMBOL_UNICODE -> "★ ✦ ◆ ♛ ♫ ☀ Aa 123"
            else -> "Aa Bb Cc 123"
        }
    }
    val previewColor = MaterialTheme.colorScheme.onSurface
    val styleColors = StudioStyleTheme.colors

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicRaised(
                cornerRadius = 16.dp,
                surfaceOverride = if (isSelected) styleColors.minimalistPrimary.copy(alpha = 0.16f) else styleColors.neuSurface,
                selectedBorderColor = if (isSelected) styleColors.minimalistPrimary else null,
                borderWidth = if (isSelected) 1.5.dp else 1.dp
            )
            .clickable(onClick = onSelect)
            .testTag("font_card_${font.fileName}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Selected",
                            tint = styleColors.ink,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = font.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = badgeColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = styleColors.ink,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    IconButton(onClick = onInspect, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.Info, contentDescription = "Inspect", tint = styleColors.ink, modifier = Modifier.size(18.dp))
                    }
                    if (onDelete != null) {
                        IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete",
                                tint = styleColors.ink,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            FontSpecimenText(
                fontId = font.id,
                text = previewSample,
                renderEngine = renderEngine,
                color = previewColor,
                fontSize = 22.sp,
                maxLines = 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            )
        }
    }
}

@Composable
fun FontSpecimenText(
    fontId: String,
    text: String,
    renderEngine: FontRenderEngine,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis
) {
    val typeface by produceState(
        initialValue = renderEngine.getCachedTypefaceOrNull(fontId),
        key1 = fontId,
        key2 = renderEngine
    ) {
        if (value == null) {
            value = renderEngine.loadTypefaceAsync(fontId)
        }
    }
    val fontFamily = remember(typeface) {
        typeface?.let { FontFamily(it) } ?: FontFamily.Default
    }

    Text(
        text = text,
        fontFamily = fontFamily,
        fontSize = fontSize,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
        modifier = modifier
    )
}

@Composable
private fun FontDetailZoomDialog(
    font: FontMetadata,
    renderEngine: FontRenderEngine,
    onSelectAndClose: () -> Unit,
    onDismiss: () -> Unit
) {
    var zoomPercent by remember { mutableFloatStateOf(200f) }
    var panOffset by remember(font.id) { mutableStateOf(Offset.Zero) }
    val sampleText = if (font.classification == FontClassification.COLOR_EMOJI || font.hasEmojiCoverage) {
        "😀 🚀 🌈 🎨"
    } else {
        "Aa Bb 123"
    }
    val textColorInt = MaterialTheme.colorScheme.onSurface.toArgb()
    val loadedTypeface by produceState(
        initialValue = renderEngine.getCachedTypefaceOrNull(font.id),
        key1 = font.id,
        key2 = renderEngine
    ) {
        if (value == null) {
            value = renderEngine.loadTypefaceAsync(font.id)
        }
    }
    val density = LocalDensity.current

    val styleColors = StudioStyleTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = styleColors.glassFillStrong,
        shape = RoundedCornerShape(24.dp),
        title = { Text(font.displayName, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("${font.format.label} • ${font.colorTableType.label}")
                Text("Glyphs: ${font.glyphCount} • Unicode: ${font.unicodeCoverageCount}")
                if (font.bitmapStrikePpem.isNotEmpty()) {
                    Text("Strikes: ${font.bitmapStrikePpem.joinToString(", ")} px")
                }
                if (font.compatibilityWarnings.isNotEmpty()) {
                    Card(colors = CardDefaults.cardColors(containerColor = StudioAmber.copy(alpha = 0.14f))) {
                        Row(modifier = Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = StudioAmber)
                            Text(font.compatibilityWarnings.joinToString("\n"), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Zoom: ${zoomPercent.roundToInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Vector Outlines",
                        style = MaterialTheme.typography.labelSmall,
                        color = styleColors.ink
                    )
                }
                InfiniteSlider(
                    value = zoomPercent,
                    onValueChange = { zoomPercent = it },
                    label = "Zoom",
                    minValue = 100f,
                    maxValue = 2000f,
                    sensitivityPerFullSwipe = 1000f,
                    modifier = Modifier.testTag("font_detail_zoom_slider")
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(100, 200, 400, 800, 1600).forEach { pct ->
                        FilterChip(
                            selected = zoomPercent.roundToInt() == pct,
                            onClick = {
                                zoomPercent = pct.toFloat()
                                panOffset = Offset.Zero
                            },
                            colors = studioFilterChipColors(),
                            label = { Text("${pct}%") }
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .neumorphicRecessed(cornerRadius = 12.dp)
                        .clipToBounds()
                        .pointerInput(font.id) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                panOffset += dragAmount
                            }
                        }
                        .testTag("font_detail_vector_preview"),
                    contentAlignment = Alignment.Center
                ) {
                    val tf = loadedTypeface
                    if (tf != null) {
                        val isPureColorEmoji = font.classification == FontClassification.COLOR_EMOJI
                        val zoomFactor = zoomPercent / 100f
                        val basePx = with(density) { 26.dp.toPx() }
                        val effectivePx = basePx * zoomFactor
                        Canvas(modifier = Modifier.fillMaxWidth().height(140.dp)) {
                            drawIntoCanvas { canvas ->
                                canvas.nativeCanvas.save()
                                canvas.nativeCanvas.translate(
                                    size.width / 2f + panOffset.x,
                                    size.height / 2f + panOffset.y
                                )
                                renderEngine.drawSampleTextVector(
                                    canvas = canvas.nativeCanvas,
                                    typeface = tf,
                                    isPureColorEmojiFont = isPureColorEmoji,
                                    text = sampleText,
                                    fontSizePx = effectivePx,
                                    maxWidthPx = (size.width * zoomFactor).coerceAtLeast(effectivePx * 8f),
                                    colorArgb = textColorInt
                                )
                                canvas.nativeCanvas.restore()
                            }
                        }
                    } else {
                        Text(
                            text = "Loading font outlines...",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSelectAndClose,
                colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue, contentColor = Color.White),
                shape = RoundedCornerShape(999.dp)
            ) {
                Text("Use Font", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, colors = studioTextButtonColors()) { Text("Close") }
        }
    )
}
