package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import com.example.ui.StudioViewModel
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fonts.FontClassification
import com.example.fonts.FontImportProgress
import com.example.fonts.FontMetadata
import com.example.fonts.FontRenderEngine
import com.example.fonts.FontSource
import com.example.model.EditorLayer
import com.example.model.EmojiSourceMode
import com.example.model.GroupLayer
import com.example.model.ImageLayer
import com.example.model.LayerFillStyle
import com.example.model.TextLayer
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAzure
import com.example.ui.theme.StudioCoral
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioPurple
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.glassSurface
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed
import com.example.ui.theme.studioFilterChipColors
import com.example.ui.theme.studioOutlinedButtonColors
import com.example.ui.theme.studioTextButtonColors
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private val EXTENDED_PALETTE_SWATCHES = listOf(
    0xFFFFFFFFL,
    0xFF000000L,
    0xFF64748BL,
    0xFFEF4444L,
    0xFFFF4D4FL,
    0xFFF97316L,
    0xFFFFB020L,
    0xFFFACC15L,
    0xFF84CC16L,
    0xFF22C55EL,
    0xFF10B981L,
    0xFF00D4B4L,
    0xFF06B6D4L,
    0xFF2D8CFFL,
    0xFF3B82F6L,
    0xFF6366F1L,
    0xFF8B5CF6L,
    0xFF9333EAL,
    0xFFD946EFL,
    0xFFEC4899L,
    0xFFF43F5EL,
    0xFFA16207L,
    0xFF78350FL
)

@Composable
fun PhotoImportToolPanel(
    selectedImageLayer: ImageLayer?,
    totalPhotoCount: Int,
    onImportFromGallery: () -> Unit,
    onOpenCrop: () -> Unit,
    onOpenAdjust: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Photo",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (totalPhotoCount == 0) "Tap Import to pick from gallery" else "$totalPhotoCount photo(s) on canvas",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Button(
                onClick = onImportFromGallery,
                colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue, contentColor = Color.White),
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                modifier = Modifier.testTag("photo_panel_import_button")
            ) {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Import", fontWeight = FontWeight.Bold)
            }
        }

        if (selectedImageLayer != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenCrop,
                    shape = RoundedCornerShape(999.dp),
                    colors = studioOutlinedButtonColors(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Crop")
                }
                OutlinedButton(
                    onClick = onOpenAdjust,
                    shape = RoundedCornerShape(999.dp),
                    colors = studioOutlinedButtonColors(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Adjust")
                }
            }
        }
    }
}

@Composable
fun FontBrowserToolPanel(
    selectedTextLayer: TextLayer?,
    draftStyle: TextLayer? = null,
    fonts: List<FontMetadata>,
    fontsRecentToOld: List<FontMetadata>,
    selectedFontId: String,
    emojiSourceMode: EmojiSourceMode = EmojiSourceMode.SYSTEM,
    appEmojiFontId: String? = null,
    renderEngine: FontRenderEngine,
    onSelectFont: (String) -> Unit,
    onSelectEmojiSourceMode: (EmojiSourceMode) -> Unit = {},
    onSelectAppEmojiFont: (String) -> Unit = {},
    onUpdateTextSize: ((Float) -> Unit)? = null,
    onUpdateTextSizeFinished: () -> Unit = {},
    onImportFontsClick: () -> Unit,
    onImportArchiveClick: () -> Unit,
    onOpenFullFontLibrary: () -> Unit,
    importProgress: FontImportProgress = FontImportProgress(),
    onDeleteFont: ((String) -> Unit)? = null,
    onClearImportStatus: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val activeFontId = selectedTextLayer?.fontId ?: selectedFontId
    val previewColor = MaterialTheme.colorScheme.onSurface
    var showEmojiTab by remember { mutableStateOf(false) }
    val styleColors = StudioStyleTheme.colors

    val regularFonts = remember(fonts) {
        fonts.filterNot { it.hasEmojiAndColorGraphics() }
    }
    val regularFontsRecentToOld = remember(fontsRecentToOld) {
        fontsRecentToOld.filterNot { it.hasEmojiAndColorGraphics() }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header: Left Fonts(N) | Center Emoji tab | Right Import button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .then(
                        if (!showEmojiTab) {
                            Modifier
                                .background(styleColors.minimalistPrimary.copy(alpha = if (styleColors.isDark) 0.18f else 0.10f))
                                .border(1.dp, styleColors.minimalistPrimary.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                        } else {
                            Modifier
                        }
                    )
                    .clickable { showEmojiTab = false }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("font_header_fonts_tab"),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = "Fonts (${regularFonts.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = styleColors.ink,
                    maxLines = 1
                )
            }

            Row(
                modifier = Modifier
                    .neumorphicRaised(
                        cornerRadius = 999.dp,
                        surfaceOverride = if (showEmojiTab) {
                            styleColors.minimalistPrimary.copy(alpha = if (styleColors.isDark) 0.24f else 0.14f)
                        } else {
                            styleColors.neuSurface
                        },
                        selectedBorderColor = if (showEmojiTab) {
                            styleColors.minimalistPrimary.copy(alpha = 0.72f)
                        } else {
                            styleColors.glassBorderSubtle
                        },
                        borderWidth = 1.dp
                    )
                    .clickable { showEmojiTab = !showEmojiTab }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .testTag("font_header_emoji_tab"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.EmojiEmotions,
                    contentDescription = "Emoji Font Settings",
                    tint = styleColors.ink,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Emoji",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = styleColors.ink,
                    maxLines = 1
                )
            }

            Button(
                onClick = onImportFontsClick,
                colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue, contentColor = Color.White),
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier.testTag("editor_font_import_button")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Import Font", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Import", maxLines = 1, fontWeight = FontWeight.SemiBold)
            }
        }

        if (importProgress.isImporting || importProgress.summaryMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassSurface(shape = RoundedCornerShape(12.dp), elevated = true)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (importProgress.isImporting) {
                        Text(
                            text = "${importProgress.currentFile} (${importProgress.processed}/${importProgress.total})",
                            style = MaterialTheme.typography.labelMedium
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
                                style = MaterialTheme.typography.labelMedium,
                                color = styleColors.ink,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onClearImportStatus,
                                colors = studioTextButtonColors(),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("OK")
                            }
                        }
                    }
                }
            }
        }

        if (showEmojiTab) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EmojiSourceMode.entries.forEach { mode ->
                    val selected = emojiSourceMode == mode
                    val tint = styleColors.ink
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .neumorphicRaised(
                                cornerRadius = 12.dp,
                                surfaceOverride = if (selected) {
                                    styleColors.minimalistPrimary.copy(alpha = if (styleColors.isDark) 0.22f else 0.14f)
                                } else {
                                    styleColors.neuSurface
                                },
                                selectedBorderColor = if (selected) {
                                    styleColors.minimalistPrimary.copy(alpha = 0.72f)
                                } else {
                                    styleColors.glassBorderSubtle
                                },
                                borderWidth = 1.dp
                            )
                            .clickable { onSelectEmojiSourceMode(mode) }
                            .minimumInteractiveComponentSize()
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("emoji_mode_${mode.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            color = tint,
                            maxLines = 1
                        )
                    }
                }
            }

            if (emojiSourceMode == EmojiSourceMode.SYSTEM) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "System emoji renderer active.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                val emojiFonts = remember(fontsRecentToOld) {
                    fontsRecentToOld.filter { it.hasEmojiAndColorGraphics() || it.isEmojiCapableFont() }
                }
                if (emojiFonts.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No Emoji fonts found. Tap Import above to add an Emoji font (.ttf / .otf / .zip).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 8.dp)
                    ) {
                        items(
                            items = emojiFonts,
                            key = { it.id },
                            contentType = { "emoji_font_row" }
                        ) { font ->
                            val isSelected = font.id == appEmojiFontId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .neumorphicRaised(
                                        cornerRadius = 14.dp,
                                        surfaceOverride = if (isSelected) {
                                            styleColors.minimalistPrimary.copy(alpha = 0.16f)
                                        } else {
                                            styleColors.neuSurface
                                        },
                                        selectedBorderColor = if (isSelected) styleColors.minimalistPrimary else null,
                                        borderWidth = if (isSelected) 1.5.dp else 1.dp
                                    )
                                    .clickable { onSelectAppEmojiFont(font.id) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .testTag("emoji_app_font_${font.fileName}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = font.displayName,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    FontSpecimenText(
                                        fontId = font.id,
                                        text = "😀 🥰 🚀 🌈 🎨 ✨",
                                        renderEngine = renderEngine,
                                        color = previewColor,
                                        fontSize = 18.sp,
                                        maxLines = 1
                                    )
                                }
                                if (font.source == FontSource.IMPORTED && !font.isDefaultMandatory && onDeleteFont != null) {
                                    IconButton(
                                        onClick = { onDeleteFont(font.id) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete Emoji Font",
                                            tint = styleColors.ink,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                if (isSelected) {
                                    Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = "Selected Emoji Font",
                                        tint = styleColors.ink,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Preview-only vertical font list: System Default + regular imported fonts (color-emoji fonts live exclusively in Emoji -> Application)
            val isSystemSelected = activeFontId == com.example.fonts.FontRepository.SYSTEM_DEFAULT_FONT_ID ||
                regularFontsRecentToOld.none { it.id == activeFontId }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("editor_font_list"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 8.dp)
            ) {
                item(key = "system_default_font", contentType = "font_row") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .neumorphicRaised(
                                cornerRadius = 14.dp,
                                surfaceOverride = if (isSystemSelected) styleColors.minimalistPrimary.copy(alpha = 0.16f) else styleColors.neuSurface,
                                selectedBorderColor = if (isSystemSelected) styleColors.minimalistPrimary else null,
                                borderWidth = if (isSystemSelected) 1.5.dp else 1.dp
                            )
                            .clickable { onSelectFont(com.example.fonts.FontRepository.SYSTEM_DEFAULT_FONT_ID) }
                            .testTag("editor_font_item_system")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "System Default (Android)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = styleColors.ink
                                )
                                Text(
                                    text = "Aa Bb Cc 123",
                                    fontSize = 15.sp,
                                    color = previewColor,
                                    maxLines = 1
                                )
                            }
                            if (isSystemSelected) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = styleColors.ink,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                if (regularFontsRecentToOld.isEmpty()) {
                    item(key = "empty_fonts_hint", contentType = "hint") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .neumorphicRecessed(cornerRadius = 12.dp)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = "No imported regular fonts yet. Tap Import above to add font files or archives (.ttf, .otf, .ttc, .woff, .zip, etc.).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                items(
                    items = regularFontsRecentToOld,
                    key = { it.id },
                    contentType = { "font_row" }
                ) { font ->
                    val isSelected = font.id == activeFontId
                    val samplePreview = remember(font.id) {
                        when (font.classification) {
                            FontClassification.COLOR_EMOJI -> "😀 🥰 🚀 🌈 🎨 ✨"
                            FontClassification.MIXED_TEXT_COLOR_EMOJI -> "Aa Bb 123 😀 🚀 🎨"
                            FontClassification.SYMBOL_UNICODE -> "★ ✦ ◆ ♛ ♫ ☀ Aa 123"
                            else -> "Aa Bb Cc 123"
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .neumorphicRaised(
                                cornerRadius = 14.dp,
                                surfaceOverride = if (isSelected) styleColors.minimalistPrimary.copy(alpha = 0.16f) else styleColors.neuSurface,
                                selectedBorderColor = if (isSelected) styleColors.minimalistPrimary else null,
                                borderWidth = if (isSelected) 1.5.dp else 1.dp
                            )
                            .clickable { onSelectFont(font.id) }
                            .testTag("editor_font_item_${font.fileName}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FontSpecimenText(
                                fontId = font.id,
                                text = samplePreview,
                                renderEngine = renderEngine,
                                color = previewColor,
                                fontSize = 20.sp,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            if (font.source == FontSource.IMPORTED && !font.isDefaultMandatory && onDeleteFont != null) {
                                IconButton(
                                    onClick = { onDeleteFont(font.id) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete Font",
                                        tint = styleColors.ink,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            if (isSelected) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = styleColors.ink,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ColorToolPanel(
    selectedLayer: EditorLayer?,
    onSetColorTransient: (Long?) -> Unit,
    onCommitColor: (Long?) -> Unit,
    onLaunchFloatingEyedropper: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (selectedLayer == null) {
            Text(
                text = "Select a Photo or Text",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp)
            )
            return
        }

        val repText = if (selectedLayer is GroupLayer && StudioViewModel.isTextGroupLayer(selectedLayer)) {
            StudioViewModel.representativeTextLayer(selectedLayer)
        } else null
        val repImage = if (selectedLayer is GroupLayer && StudioViewModel.isPhotoGroupLayer(selectedLayer)) {
            StudioViewModel.representativeImageLayer(selectedLayer)
        } else null
        val actsAsImageTint = selectedLayer is ImageLayer || repImage != null
        val currentLayerColor: Long? = when {
            selectedLayer is TextLayer -> selectedLayer.colorArgb
            selectedLayer is ImageLayer -> selectedLayer.tintColorArgb
            repImage != null -> repImage.tintColorArgb
            repText != null -> repText.colorArgb
            else -> null
        }
        val isDefaultState = when {
            selectedLayer is ImageLayer -> selectedLayer.tintColorArgb == null
            selectedLayer is TextLayer -> selectedLayer.colorArgb == 0xFFFFFFFFL
            repImage != null -> repImage.tintColorArgb == null
            repText != null -> repText.colorArgb == 0xFFFFFFFFL
            else -> true
        }

        val effectiveSeedColorInt = (currentLayerColor ?: 0xFFFF4D4FL).toInt()
        var showColorWheel by remember { mutableStateOf(false) }

        val initialHsv = remember { FloatArray(3) }
        AndroidColor.colorToHSV(effectiveSeedColorInt, initialHsv)

        var hue by remember(selectedLayer.id) { mutableFloatStateOf(initialHsv[0]) }
        var sat by remember(selectedLayer.id) { mutableFloatStateOf(initialHsv[1].coerceAtLeast(0.01f)) }
        var valueBrightness by remember(selectedLayer.id) { mutableFloatStateOf(initialHsv[2].coerceAtLeast(0.15f)) }
        var alphaFraction by remember(selectedLayer.id) {
            mutableFloatStateOf(
                if (actsAsImageTint && currentLayerColor == null) 0.65f
                else (AndroidColor.alpha(effectiveSeedColorInt) / 255f).coerceIn(0f, 1f)
            )
        }

        LaunchedEffect(currentLayerColor) {
            if (currentLayerColor != null) {
                val cInt = currentLayerColor.toInt()
                val hsv = FloatArray(3)
                AndroidColor.colorToHSV(cInt, hsv)
                hue = hsv[0]
                sat = hsv[1]
                valueBrightness = hsv[2]
                alphaFraction = (AndroidColor.alpha(cInt) / 255f).coerceIn(0f, 1f)
            }
        }

        fun composeArgb(h: Float, s: Float, v: Float, aFrac: Float): Long {
            val alphaInt = (aFrac.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
            val rgbInt = AndroidColor.HSVToColor(alphaInt, floatArrayOf(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))
            return rgbInt.toLong() and 0xFFFFFFFFL
        }

        // Row 1: Default + Color Wheel Icon + Floating Pencil Eyedropper + Curated Color Palette
        val styleColors = StudioStyleTheme.colors
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 1. Default Reset Swatch (always stays first!)
            item {
                Box(
                    modifier = Modifier
                        .neumorphicRaised(
                            cornerRadius = 999.dp,
                            surfaceOverride = if (isDefaultState) styleColors.minimalistPrimary.copy(alpha = 0.16f) else styleColors.neuSurface,
                            selectedBorderColor = if (isDefaultState) styleColors.minimalistPrimary else null,
                            borderWidth = if (isDefaultState) 1.5.dp else 1.dp
                        )
                        .clickable { onCommitColor(null) }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                        .testTag("color_default_button")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "Default Color",
                            tint = styleColors.ink,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            "Default",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = styleColors.ink
                        )
                    }
                }
            }

            // 2. Color Wheel Palette Button (opens interactive circular color wheel)
            item {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.sweepGradient(
                                listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
                            )
                        )
                        .border(
                            width = if (showColorWheel) 2.5.dp else 1.5.dp,
                            color = if (showColorWheel) styleColors.minimalistPrimary else Color.White,
                            shape = CircleShape
                        )
                        .clickable { showColorWheel = !showColorWheel }
                        .testTag("color_wheel_toggle_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Palette,
                        contentDescription = "Color Wheel",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // 3. Floating Screen-Wide Pencil Eyedropper Button
            item {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .neumorphicRaised(
                            cornerRadius = 999.dp,
                            selectedBorderColor = styleColors.minimalistPrimary,
                            borderWidth = 1.5.dp
                        )
                        .clickable(onClick = onLaunchFloatingEyedropper)
                        .testTag("color_floating_eyedropper_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Colorize,
                        contentDescription = "Pick Color from Screen",
                        tint = styleColors.ink,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // 4. Direct Color Swatches
            items(EXTENDED_PALETTE_SWATCHES) { baseArgb ->
                val baseRgb = baseArgb.toInt()
                val currentAlphaInt = (alphaFraction.coerceAtLeast(if (isDefaultState && actsAsImageTint) 0.65f else alphaFraction) * 255f)
                    .roundToInt().coerceIn(0, 255)
                val appliedArgb = ((currentAlphaInt.toLong() and 0xFFL) shl 24) or (baseArgb and 0x00FFFFFFL)
                val isSelected = currentLayerColor != null && ((currentLayerColor and 0x00FFFFFFL) == (baseArgb and 0x00FFFFFFL))
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color(baseRgb))
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) StudioAzure else MaterialTheme.colorScheme.outline,
                            shape = CircleShape
                        )
                        .clickable {
                            val hsv = FloatArray(3)
                            AndroidColor.colorToHSV(baseRgb, hsv)
                            hue = hsv[0]
                            sat = hsv[1]
                            valueBrightness = hsv[2]
                            if (actsAsImageTint && isDefaultState) {
                                alphaFraction = 0.65f
                            } else if (alphaFraction <= 0.02f) {
                                alphaFraction = 1f
                            }
                            onCommitColor(
                                ((alphaFraction.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255).toLong() shl 24) or
                                    (baseArgb and 0x00FFFFFFL)
                            )
                        }
                        .testTag("color_swatch_${baseArgb.toString(16)}")
                )
            }
        }

        // Expandable Circular Color Wheel + Brightness Slider
        AnimatedVisibility(visible = showColorWheel) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HSVColorWheelPicker(
                    hue = hue,
                    saturation = sat,
                    value = valueBrightness,
                    onColorChanged = { h, s ->
                        hue = h
                        sat = s
                        if (alphaFraction <= 0.02f) alphaFraction = 1f
                        onSetColorTransient(composeArgb(h, s, valueBrightness, alphaFraction))
                    },
                    onColorFinished = {
                        onCommitColor(composeArgb(hue, sat, valueBrightness, alphaFraction))
                    },
                    modifier = Modifier
                        .size(126.dp)
                        .testTag("hsv_color_wheel")
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val previewColorInt = AndroidColor.HSVToColor(
                        (alphaFraction * 255f).roundToInt().coerceIn(0, 255),
                        floatArrayOf(hue, sat, valueBrightness)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(previewColorInt))
                                .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        )
                        Text(
                            text = String.format("#%08X", previewColorInt),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    InfiniteSlider(
                        value = valueBrightness,
                        onValueChange = { v ->
                            valueBrightness = v
                            if (alphaFraction <= 0.02f) alphaFraction = 1f
                            onSetColorTransient(composeArgb(hue, sat, v, alphaFraction))
                        },
                        onValueChangeFinished = {
                            onCommitColor(composeArgb(hue, sat, valueBrightness, alphaFraction))
                        },
                        label = "Brightness",
                        minValue = 0f,
                        maxValue = 1f,
                        sensitivityPerFullSwipe = 1f
                    )
                }
            }
        }

        // Transparency Controller right beneath palette/wheel (Solid <-> Transparent)
        Column(modifier = Modifier.fillMaxWidth()) {
            InfiniteSlider(
                value = 1f - alphaFraction,
                onValueChange = { transparencyVal ->
                    val nextAlpha = (1f - transparencyVal).coerceIn(0f, 1f)
                    alphaFraction = nextAlpha
                    onSetColorTransient(composeArgb(hue, sat, valueBrightness, nextAlpha))
                },
                onValueChangeFinished = {
                    onCommitColor(composeArgb(hue, sat, valueBrightness, alphaFraction))
                },
                label = "Transparency",
                minValue = 0f,
                maxValue = 1f,
                sensitivityPerFullSwipe = 1f,
                modifier = Modifier.testTag("color_transparency_slider")
            )
        }
    }
}

@Composable
internal fun HSVColorWheelPicker(
    hue: Float,
    saturation: Float,
    value: Float,
    onColorChanged: (hue: Float, saturation: Float) -> Unit,
    onColorFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hueBrush = remember {
        Brush.sweepGradient(
            listOf(
                Color.Red,
                Color.Yellow,
                Color.Green,
                Color.Cyan,
                Color.Blue,
                Color.Magenta,
                Color.Red
            )
        )
    }

    fun updateFromOffset(pos: Offset, width: Float, height: Float) {
        val cx = width / 2f
        val cy = height / 2f
        val radius = (minOf(width, height) / 2f).coerceAtLeast(1f)
        val dx = pos.x - cx
        val dy = pos.y - cy
        val dist = hypot(dx, dy).coerceAtMost(radius)
        val angleDeg = ((atan2(dy, dx) * 180.0 / PI) + 360.0) % 360.0
        val nextHue = angleDeg.toFloat().coerceIn(0f, 360f)
        val nextSat = (dist / radius).coerceIn(0f, 1f)
        onColorChanged(nextHue, nextSat)
    }

    Box(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    updateFromOffset(pos, size.width.toFloat(), size.height.toFloat())
                    onColorFinished()
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = { onColorFinished() },
                    onDragCancel = { onColorFinished() }
                ) { change, _ ->
                    change.consume()
                    updateFromOffset(change.position, size.width.toFloat(), size.height.toFloat())
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)

            drawCircle(brush = hueBrush, radius = radius, center = center)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White, Color.White.copy(alpha = 0f)),
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center
            )
            if (value < 0.99f) {
                drawCircle(
                    color = Color.Black.copy(alpha = (1f - value).coerceIn(0f, 0.92f)),
                    radius = radius,
                    center = center
                )
            }
            drawCircle(color = Color.White.copy(alpha = 0.6f), radius = radius, center = center, style = Stroke(2.dp.toPx()))

            val radAngle = Math.toRadians(hue.toDouble())
            val thumbDist = saturation * radius
            val thumbCenter = Offset(
                x = center.x + (thumbDist * cos(radAngle)).toFloat(),
                y = center.y + (thumbDist * sin(radAngle)).toFloat()
            )
            drawCircle(color = Color.Black, radius = 8.dp.toPx(), center = thumbCenter, style = Stroke(2.5.dp.toPx()))
            drawCircle(color = Color.White, radius = 6.dp.toPx(), center = thumbCenter, style = Stroke(2.dp.toPx()))
        }
    }
}

@Composable
fun ColorPalettePickerDialog(
    initialArgb: Long,
    onColorSelected: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val initInt = initialArgb.toInt()
    val initHsv = remember(initialArgb) {
        FloatArray(3).also { AndroidColor.colorToHSV(initInt, it) }
    }
    var hue by remember(initialArgb) { mutableFloatStateOf(initHsv[0]) }
    var sat by remember(initialArgb) { mutableFloatStateOf(initHsv[1].coerceAtLeast(0.01f)) }
    var valBright by remember(initialArgb) { mutableFloatStateOf(initHsv[2].coerceAtLeast(0.15f)) }
    var alphaFrac by remember(initialArgb) {
        mutableFloatStateOf((AndroidColor.alpha(initInt) / 255f).coerceIn(0.05f, 1f))
    }

    val previewInt = AndroidColor.HSVToColor(
        (alphaFrac.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255),
        floatArrayOf(hue.coerceIn(0f, 360f), sat.coerceIn(0f, 1f), valBright.coerceIn(0f, 1f))
    )
    val previewArgbLong = previewInt.toLong() and 0xFFFFFFFFL

    val styleColors = StudioStyleTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = styleColors.glassFillStrong,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.testTag("color_palette_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(previewInt))
                        .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                )
                Column {
                    Text("Custom Color", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = String.format("#%08X", previewInt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HSVColorWheelPicker(
                    hue = hue,
                    saturation = sat,
                    value = valBright,
                    onColorChanged = { h, s ->
                        hue = h
                        sat = s
                    },
                    onColorFinished = {},
                    modifier = Modifier
                        .size(164.dp)
                        .testTag("color_palette_wheel")
                )

                Column(modifier = Modifier.fillMaxWidth()) {
                    InfiniteSlider(
                        value = valBright,
                        onValueChange = { valBright = it },
                        label = "Brightness",
                        minValue = 0f,
                        maxValue = 1f,
                        sensitivityPerFullSwipe = 1f
                    )
                    InfiniteSlider(
                        value = alphaFrac,
                        onValueChange = { alphaFrac = it },
                        label = "Opacity",
                        minValue = 0.05f,
                        maxValue = 1f,
                        sensitivityPerFullSwipe = 1f
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onColorSelected(previewArgbLong) },
                colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue, contentColor = Color.White),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.testTag("color_palette_apply_button")
            ) {
                Text("Apply", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, colors = studioTextButtonColors()) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun TextureToolPanel(
    selectedLayer: EditorLayer?,
    imageBitmaps: Map<String, Bitmap>,
    isEditingFillMedia: Boolean,
    onPickTexture: () -> Unit,
    onToggleTextureEnabled: () -> Unit,
    onClearTexture: () -> Unit,
    onSetEditingFillMedia: (Boolean) -> Unit,
    onUpdateFillStyleTransient: ((LayerFillStyle) -> LayerFillStyle) -> Unit,
    onResetTextureTransform: () -> Unit,
    onEndTransaction: () -> Unit
) {
    val style = StudioStyleTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .testTag("texture_tool_panel"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (selectedLayer == null || StudioViewModel.collectLeafLayers(selectedLayer).isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Select a Text or Photo layer to add a texture.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return
        }

        val fillStyle = StudioViewModel.representativeFillStyle(selectedLayer)
        val hasTexture = !fillStyle.fillMediaUri.isNullOrBlank()
        val textureBmp = fillStyle.fillMediaUri?.let { imageBitmaps[it] }

        // Top WA0009-style Texture Selector Bar: [Status/Thumbnail Box] + [Royal Blue Gallery Picker]
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .neumorphicRecessed(cornerRadius = 12.dp, surfaceOverride = style.neuRecessed)
                    .clickable(onClick = onPickTexture)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("texture_status_box"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!hasTexture) {
                    Text(
                        text = "No texture selected",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, style.glassBorderSubtle, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (textureBmp != null) {
                            Image(
                                bitmap = textureBmp.asImageBitmap(),
                                contentDescription = "Texture thumbnail",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = "Texture",
                                tint = style.ink,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Texture",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (fillStyle.fillMediaEnabled) "Masked inside layer" else "Disabled",
                            style = MaterialTheme.typography.labelSmall,
                            color = style.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    EffectTogglePill(
                        enabled = fillStyle.fillMediaEnabled,
                        tag = "texture_enable_toggle",
                        onToggle = onToggleTextureEnabled
                    )

                    IconButton(
                        onClick = onClearTexture,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("texture_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove Texture",
                            tint = style.ink,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Button(
                onClick = onPickTexture,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MinimalistRoyalBlue,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("texture_pick_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = "Import Texture from Gallery",
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (hasTexture) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = isEditingFillMedia,
                    onClick = { onSetEditingFillMedia(!isEditingFillMedia) },
                    colors = studioFilterChipColors(),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = if (isEditingFillMedia) "Done Canvas Adjust" else "Adjust on Canvas",
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("texture_adjust_canvas_toggle")
                )

                OutlinedButton(
                    onClick = onResetTextureTransform,
                    shape = RoundedCornerShape(999.dp),
                    colors = studioOutlinedButtonColors(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("texture_reset_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = "Reset Texture",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Reset", fontWeight = FontWeight.SemiBold)
                }
            }

            Text(
                text = if (isEditingFillMedia) {
                    "Drag, pinch-zoom, or rotate directly on the canvas to adjust the masked texture."
                } else {
                    "Use sliders below or tap Adjust on Canvas to zoom and position your texture."
                },
                style = MaterialTheme.typography.labelSmall,
                color = style.ink
            )

            // 1. Zoom (0.2x..8x)
            InfiniteSliderRow(
                label = "Zoom",
                value = fillStyle.fillMediaScale.coerceIn(0.2f, 8f),
                onValueChange = { z ->
                    onUpdateFillStyleTransient { it.copy(fillMediaScale = z.coerceIn(0.2f, 8f)) }
                },
                onValueChangeFinished = onEndTransaction,
                minValue = 0.2f,
                maxValue = 8f,
                sliderTag = "texture_zoom_slider",
                sensitivityPerFullSwipe = 4f,
                formatValue = { String.format(Locale.US, "%.2fx", it) }
            )

            // 2. Move X (-150%..150%)
            InfiniteSliderRow(
                label = "Move X",
                value = fillStyle.fillMediaOffsetX.coerceIn(-1.5f, 1.5f),
                onValueChange = { ox ->
                    onUpdateFillStyleTransient { it.copy(fillMediaOffsetX = ox.coerceIn(-1.5f, 1.5f)) }
                },
                onValueChangeFinished = onEndTransaction,
                minValue = -1.5f,
                maxValue = 1.5f,
                sliderTag = "texture_offset_x_slider",
                sensitivityPerFullSwipe = 1.5f,
                formatValue = { "${(it * 100f).roundToInt()}%" }
            )

            // 3. Move Y (-150%..150%)
            InfiniteSliderRow(
                label = "Move Y",
                value = fillStyle.fillMediaOffsetY.coerceIn(-1.5f, 1.5f),
                onValueChange = { oy ->
                    onUpdateFillStyleTransient { it.copy(fillMediaOffsetY = oy.coerceIn(-1.5f, 1.5f)) }
                },
                onValueChangeFinished = onEndTransaction,
                minValue = -1.5f,
                maxValue = 1.5f,
                sliderTag = "texture_offset_y_slider",
                sensitivityPerFullSwipe = 1.5f,
                formatValue = { "${(it * 100f).roundToInt()}%" }
            )

            // 4. Rotate (-180..180 deg)
            InfiniteSliderRow(
                label = "Rotate",
                value = fillStyle.fillMediaRotationDeg.coerceIn(-180f, 180f),
                onValueChange = { rot ->
                    onUpdateFillStyleTransient { it.copy(fillMediaRotationDeg = rot.coerceIn(-180f, 180f)) }
                },
                onValueChangeFinished = onEndTransaction,
                minValue = -180f,
                maxValue = 180f,
                sliderTag = "texture_rotation_slider",
                sensitivityPerFullSwipe = 180f,
                formatValue = { "${it.roundToInt()}°" }
            )

            // 5. Opacity (0%..100%)
            InfiniteSliderRow(
                label = "Opacity",
                value = fillStyle.fillMediaOpacity.coerceIn(0f, 1f),
                onValueChange = { op ->
                    onUpdateFillStyleTransient { it.copy(fillMediaOpacity = op.coerceIn(0f, 1f)) }
                },
                onValueChangeFinished = onEndTransaction,
                minValue = 0f,
                maxValue = 1f,
                sliderTag = "texture_opacity_slider",
                sensitivityPerFullSwipe = 1f,
                formatValue = { "${(it * 100f).roundToInt()}%" }
            )
        }
    }
}
