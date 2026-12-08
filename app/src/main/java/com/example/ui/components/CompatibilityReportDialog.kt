package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bgremove.CompatibilityStatus
import com.example.bgremove.OnnxCompatibilityReport
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioCoral
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed
import com.example.ui.theme.studioOutlinedButtonColors

@Composable
fun CompatibilityReportDialog(
    report: OnnxCompatibilityReport,
    isRunningCheck: Boolean,
    onRunFullCheck: () -> Unit,
    onDismiss: () -> Unit
) {
    val style = StudioStyleTheme.colors
    val statusColor = statusBadgeColor(report.overallStatus)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = style.glassFillStrong,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.testTag("onnx_compatibility_dialog"),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = report.modelName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    StatusPill(status = report.overallStatus, color = statusColor)
                }
                Text(
                    text = report.architectureName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Readiness banner
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .neumorphicRecessed(cornerRadius = 12.dp)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "Readiness Verdict: ${report.overallStatus.label}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = statusColor
                    )
                    Text(
                        text = report.readinessSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Model Specs & Adaptation
                ReportSectionCard(title = "Architecture & Tensor Contracts") {
                    val paramText = if (report.parameterCountEstimate > 0L) {
                        String.format(java.util.Locale.US, "%,d params", report.parameterCountEstimate)
                    } else {
                        "Unknown param count"
                    }
                    ReportLine("Adapter", "${report.adapterId} ($paramText)")
                    ReportLine(
                        "Inputs",
                        report.inputSpecs.joinToString("; ") { "${it.name}${it.formattedShape} ${it.dataType}" }
                            .ifBlank { "Inferred runtime tensor" }
                    )
                    ReportLine(
                        "Outputs",
                        report.outputSpecs.joinToString("; ") { "${it.name}${it.formattedShape} ${it.dataType}" }
                            .ifBlank { "Inspected on init" }
                    )
                    ReportLine("Resolution", "${report.resolvedResolution} • ${report.adaptationStrategy}")
                    ReportLine("Preprocess", report.preprocessingSummary)
                }

                // RAM & Memory Compatibility
                ReportSectionCard(title = "Memory Compatibility${if (report.memoryAssessment.isEstimated) " (Estimated)" else ""}") {
                    val mem = report.memoryAssessment
                    ReportLine("Est. Peak RAM", "~${mem.estimatedRequiredMb} MB")
                    ReportLine("Available RAM", "${mem.availableRamMb} MB system • ${mem.appFreeHeapMb} MB heap free")
                    ReportLine("Status", "${mem.status.label} — ${mem.summaryMessage}")
                }

                // Execution Provider & Operators
                ReportSectionCard(title = "Execution Provider & Operators") {
                    val ep = report.executionProviderAssessment
                    val op = report.operatorAssessment
                    ReportLine("Active / Selected EP", ep.selectedProvider)
                    ReportLine("Candidate Order", ep.evaluatedProviders.joinToString(" -> "))
                    ep.providerStatuses.forEach { (k, v) ->
                        ReportLine("EP [$k]", v)
                    }
                    ReportLine("Opset / Ops", "Opset ${op.opsetVersion.takeIf { it > 0 } ?: "?"} (${op.totalOperators} ops) • ${op.status.label}")
                    ReportLine("Op Notes", op.notes)
                }

                // Runtime Probes & Last Stage Timings
                ReportSectionCard(title = "Validation Probes & Timings") {
                    ReportLine("Init Test", "${report.initStatus.label}: ${report.initDetail}")
                    ReportLine("Dummy Inference", "${report.dummyTestStatus.label}: ${report.dummyTestDetail}")
                    ReportLine("Output Check", "${report.outputValidationStatus.label}: ${report.outputValidationDetail}")
                    report.lastStageTimings?.let { t ->
                        ReportLine(
                            "Last Run (ms)",
                            "Load=${t.modelLoadMs} | Init=${t.runtimeInitMs} | Pre=${t.preprocessingMs} | Inf=${t.inferenceMs} | Post=${t.postprocessingMs} | Total=${t.totalMs}"
                        )
                    }
                }

                // Limitations
                if (report.limitations.isNotEmpty()) {
                    ReportSectionCard(title = "Known Limitations & Notes") {
                        report.limitations.forEach { note ->
                            Text(
                                text = "• $note",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 12-Stage Pre-Execution Checklist
                ReportSectionCard(title = "12-Stage Compatibility Checks") {
                    report.stageResults.forEach { st ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${st.stageNumber}. ${st.stageName}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = st.status.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.Bold,
                                color = statusBadgeColor(st.status)
                            )
                        }
                        Text(
                            text = st.summary,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onRunFullCheck,
                    enabled = !isRunningCheck && report.overallStatus != CompatibilityStatus.FAILED,
                    shape = RoundedCornerShape(999.dp),
                    colors = studioOutlinedButtonColors(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("onnx_compatibility_run_check_button")
                ) {
                    if (isRunningCheck) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = style.ink
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = if (isRunningCheck) "Checking..." else "Run Check",
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MinimalistRoyalBlue,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("onnx_compatibility_close_button")
                ) {
                    Text(
                        text = "Close",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    )
}

@Composable
private fun ReportSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicRaised(cornerRadius = 14.dp)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        content()
    }
}

@Composable
private fun ReportLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun StatusPill(status: CompatibilityStatus, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.18f))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

fun statusBadgeColor(status: CompatibilityStatus): Color {
    return when (status) {
        CompatibilityStatus.PASS, CompatibilityStatus.READY_TO_RUN -> StudioEmerald
        CompatibilityStatus.WARNING, CompatibilityStatus.UNKNOWN -> StudioAmber
        CompatibilityStatus.FAILED, CompatibilityStatus.NOT_SUPPORTED, CompatibilityStatus.INSUFFICIENT_RAM -> StudioCoral
    }
}
