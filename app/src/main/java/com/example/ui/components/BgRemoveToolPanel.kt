package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.AutoFixOff
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bgremove.BgInferenceTimeEstimator
import com.example.bgremove.BgRemovalProgressState
import com.example.bgremove.OnnxCompatibilityReport
import com.example.bgremove.OnnxModelMetadata
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioCoral
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed
import com.example.ui.theme.studioOutlinedButtonColors
import kotlin.math.roundToInt

@Composable
fun BgRemoveToolPanel(
    models: List<OnnxModelMetadata>,
    selectedModelId: String?,
    runningModelId: String?,
    appliedModelId: String?,
    isRemoving: Boolean,
    isImporting: Boolean,
    hasSelectedImage: Boolean,
    statusText: String?,
    qualityScore: Float?,
    bgRemovalProgress: BgRemovalProgressState? = null,
    compatibilityReports: Map<String, OnnxCompatibilityReport> = emptyMap(),
    onImportClick: () -> Unit,
    onProcessOrApplyClick: () -> Unit,
    onCancelClick: () -> Unit = onProcessOrApplyClick,
    onSelectModel: (String) -> Unit,
    onCycleNormalization: (String) -> Unit = {},
    onDeleteModel: (String) -> Unit,
    onInspectCompatibility: (String) -> Unit = {},
    onOpenEraserClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = StudioStyleTheme.colors
    val activeModel = models.firstOrNull { it.id == (runningModelId ?: selectedModelId ?: appliedModelId) }
    val listState = rememberLazyListState()

    LaunchedEffect(isRemoving, runningModelId, models) {
        if (isRemoving && runningModelId != null) {
            val runningIndex = models.indexOfFirst { it.id == runningModelId }
            if (runningIndex >= 0) {
                listState.animateScrollToItem(runningIndex)
            }
        }
    }

    val hasSwitchedAfterApplied = !isRemoving && selectedModelId != null && appliedModelId != null && selectedModelId != appliedModelId
    val actionLabel = when {
        isRemoving -> "Cancel"
        hasSwitchedAfterApplied -> "Apply"
        else -> "Process"
    }
    val actionEnabled = if (isRemoving) {
        true
    } else {
        hasSelectedImage && !isImporting && models.isNotEmpty()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("bg_remove_options_panel"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Top Action Bar: Import (ZIP/ONNX) + Process/Cancel + Eraser
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onImportClick,
                enabled = !isImporting && !isRemoving,
                shape = RoundedCornerShape(999.dp),
                colors = studioOutlinedButtonColors(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("bg_remove_import_button")
            ) {
                if (isImporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = style.ink
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.FolderZip,
                        contentDescription = "Import ZIP or ONNX",
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isImporting) "Importing..." else "Import",
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Button(
                onClick = { if (isRemoving) onCancelClick() else onProcessOrApplyClick() },
                enabled = actionEnabled,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = when {
                        isRemoving -> StudioCoral
                        hasSwitchedAfterApplied -> StudioAmber
                        else -> MinimalistRoyalBlue
                    },
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("bg_remove_process_button")
            ) {
                Icon(
                    imageVector = if (isRemoving) Icons.Rounded.Close else Icons.Rounded.PlayArrow,
                    contentDescription = actionLabel,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = actionLabel,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onOpenEraserClick,
                enabled = hasSelectedImage && !isRemoving && !isImporting,
                modifier = Modifier
                    .size(48.dp)
                    .neumorphicRaised(cornerRadius = 14.dp)
                    .testTag("bg_remove_eraser_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoFixOff,
                    contentDescription = "Eraser",
                    tint = if (hasSelectedImage && !isRemoving && !isImporting) {
                        style.ink
                    } else {
                        style.ink.copy(alpha = 0.40f)
                    }
                )
            }
        }

        // Current Active Imported Model Readout (completely hidden while processing so model name is hidden)
        if (!isRemoving) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .neumorphicRecessed(cornerRadius = 12.dp)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (activeModel != null) {
                            "Current: ${activeModel.displayName}"
                        } else {
                            "Current: No ONNX model imported"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = style.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bg_remove_active_model_label")
                    )

                    if (qualityScore != null) {
                        val pct = (qualityScore * 100f).roundToInt().coerceIn(0, 100)
                        Text(
                            text = "Matte $pct%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = style.ink,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }

                val subLine = when {
                    !statusText.isNullOrBlank() -> statusText
                    !hasSelectedImage -> "Select an image layer on canvas to remove its background."
                    models.isEmpty() -> "Tap Import to load an .onnx model, .onnx + .data files, or .zip archive."
                    else -> "Select an imported model below, then tap Process."
                }
                Text(
                    text = subLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Imported ONNX Models List
        if (models.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("bg_remove_empty_state")
                    .neumorphicRaised(cornerRadius = 14.dp)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No .onnx remover models imported yet. Tap Import to load .onnx models (including 1 GB–5 GB+ with .data weights) or a .zip archive.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("bg_remove_model_list"),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 4.dp)
            ) {
                items(models, key = { it.id }) { model ->
                    val isSelected = model.id == selectedModelId
                    val isRunning = isRemoving && model.id == runningModelId
                    val isApplied = !isRemoving && model.id == appliedModelId
                    val borderColor = when {
                        isRunning -> StudioAmber
                        isSelected -> MinimalistRoyalBlue
                        isApplied -> StudioEmerald.copy(alpha = 0.7f)
                        else -> style.glassBorderSubtle
                    }
                    val cardBg = when {
                        isRunning -> StudioAmber.copy(alpha = if (style.isDark) 0.16f else 0.08f)
                        isSelected -> MinimalistRoyalBlue.copy(alpha = if (style.isDark) 0.20f else 0.11f)
                        else -> Color.Transparent
                    }

                    if (isRunning) {
                        val progress = bgRemovalProgress?.takeIf { it.modelId == model.id }
                        val elapsedMs = (progress?.elapsedMs ?: 0L).coerceAtLeast(0L)
                        val estTotalMs = (progress?.estimatedTotalMs ?: 1000L).coerceAtLeast(1000L)
                        val progressFraction = (elapsedMs.toFloat() / estTotalMs.toFloat())
                            .coerceIn(0.02f, 0.99f)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .neumorphicRaised(
                                    cornerRadius = 16.dp,
                                    surfaceOverride = if (cardBg == Color.Transparent) null else cardBg,
                                    selectedBorderColor = borderColor,
                                    borderWidth = 1.5.dp
                                )
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                                .testTag("bg_model_item_${model.id}"),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("bg_model_running_timer_${model.id}"),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Big, wide, tall Start box (MM:SS phone-clock format, no milliseconds/date)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 104.dp)
                                        .neumorphicRecessed(cornerRadius = 14.dp)
                                        .padding(horizontal = 10.dp, vertical = 14.dp)
                                        .semantics(mergeDescendants = true) {}
                                        .testTag("bg_model_running_start_${model.id}"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = "START",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            letterSpacing = 1.2.sp
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = BgInferenceTimeEstimator.formatTimerMs(elapsedMs),
                                        style = MaterialTheme.typography.headlineMedium.copy(
                                            fontSize = 30.sp,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        fontWeight = FontWeight.ExtraBold,
                                        color = style.ink,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Clip
                                    )
                                }

                                // Big, wide, tall End box (MM:SS phone-clock format, no milliseconds/date)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 104.dp)
                                        .neumorphicRecessed(cornerRadius = 14.dp)
                                        .padding(horizontal = 10.dp, vertical = 14.dp)
                                        .semantics(mergeDescendants = true) {}
                                        .testTag("bg_model_running_end_${model.id}"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = "END",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            letterSpacing = 1.2.sp
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = BgInferenceTimeEstimator.formatTimerMs(estTotalMs),
                                        style = MaterialTheme.typography.headlineMedium.copy(
                                            fontSize = 30.sp,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        fontWeight = FontWeight.ExtraBold,
                                        color = StudioAmber,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Clip
                                    )
                                }
                            }

                            LinearProgressIndicator(
                                progress = { progressFraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = StudioAmber,
                                trackColor = StudioAmber.copy(alpha = 0.22f)
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .neumorphicRaised(
                                    cornerRadius = 12.dp,
                                    surfaceOverride = if (cardBg == Color.Transparent) null else cardBg,
                                    selectedBorderColor = borderColor,
                                    borderWidth = if (isSelected) 1.5.dp else 1.dp
                                )
                                .clickable(enabled = !isRemoving) { onSelectModel(model.id) }
                                .minimumInteractiveComponentSize()
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("bg_model_item_${model.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isSelected) {
                                            MinimalistRoyalBlue.copy(alpha = 0.20f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoFixHigh,
                                    contentDescription = "Remover",
                                    tint = style.ink,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = model.displayName,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = model.formattedSize,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "• ${model.inputSpecSummary}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (isSelected || isApplied) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = if (isSelected) "Selected" else "Applied",
                                    tint = style.ink,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            val modelReport = compatibilityReports[model.id]
                            IconButton(
                                onClick = { onInspectCompatibility(model.id) },
                                enabled = !isRemoving,
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("bg_model_info_${model.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = "Compatibility details for ${model.displayName}",
                                    tint = if (modelReport != null) {
                                        statusBadgeColor(modelReport.overallStatus)
                                    } else {
                                        style.ink
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            IconButton(
                                onClick = { onDeleteModel(model.id) },
                                enabled = !isRemoving,
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("bg_model_delete_${model.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete ${model.displayName}",
                                    tint = style.ink,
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
