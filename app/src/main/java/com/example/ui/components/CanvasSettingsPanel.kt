package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Crop169
import androidx.compose.material.icons.rounded.Crop54
import androidx.compose.material.icons.rounded.CropPortrait
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.model.CanvasDimensions
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.glassSurface
import com.example.ui.theme.neumorphicRaised

@Composable
fun CanvasSettingsPanel(
    canvas: CanvasDimensions,
    onSelectSquare: () -> Unit,
    onSelectPreset: (CanvasDimensions) -> Unit = { preset ->
        if (preset == CanvasDimensions.SQUARE_1_1) onSelectSquare()
    },
    onApplyCustom: (ratioInput: String, pixelInput: String, preferPixels: Boolean) -> Boolean
) {
    var showCustomInputs by remember(canvas.isCustom) { mutableStateOf(canvas.isCustom) }
    var widthText by remember(canvas) { mutableStateOf(canvas.exportWidth.toString()) }
    var heightText by remember(canvas) { mutableStateOf(canvas.exportHeight.toString()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val squareSelected = !showCustomInputs && !canvas.isCustom &&
        canvas.ratioWidth == 1 && canvas.ratioHeight == 1
    val portrait45Selected = !showCustomInputs && !canvas.isCustom &&
        canvas.ratioWidth == 4 && canvas.ratioHeight == 5
    val wideSelected = !showCustomInputs && !canvas.isCustom &&
        canvas.ratioWidth == 16 && canvas.ratioHeight == 9
    val tallSelected = !showCustomInputs && !canvas.isCustom &&
        canvas.ratioWidth == 9 && canvas.ratioHeight == 16
    val customSelected = showCustomInputs || canvas.isCustom

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .glassSurface(shape = RoundedCornerShape(20.dp), strong = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Canvas",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                val headerStyle = StudioStyleTheme.colors
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = headerStyle.neuRecessed
                ) {
                    Text(
                        text = "${canvas.label} • ${canvas.pixelLabel}",
                        style = MaterialTheme.typography.labelLarge,
                        color = headerStyle.ink,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Presets Row 1: 1:1 | 4:5 | 16:9
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CanvasPresetCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.CropSquare,
                    label = "1:1",
                    selected = squareSelected,
                    tag = "canvas_preset_1_1",
                    onClick = {
                        showCustomInputs = false
                        errorMsg = null
                        onSelectPreset(CanvasDimensions.SQUARE_1_1)
                    }
                )
                CanvasPresetCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.Crop54,
                    label = "4:5",
                    selected = portrait45Selected,
                    tag = "canvas_preset_4_5",
                    onClick = {
                        showCustomInputs = false
                        errorMsg = null
                        onSelectPreset(CanvasDimensions.PORTRAIT_4_5)
                    }
                )
                CanvasPresetCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.Crop169,
                    label = "16:9",
                    selected = wideSelected,
                    tag = "canvas_preset_16_9",
                    onClick = {
                        showCustomInputs = false
                        errorMsg = null
                        onSelectPreset(CanvasDimensions.LANDSCAPE_16_9)
                    }
                )
            }

            // Presets Row 2: 9:16 | Custom
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CanvasPresetCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.CropPortrait,
                    label = "9:16",
                    selected = tallSelected,
                    tag = "canvas_preset_9_16",
                    onClick = {
                        showCustomInputs = false
                        errorMsg = null
                        onSelectPreset(CanvasDimensions.PORTRAIT_9_16)
                    }
                )
                CanvasPresetCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.Tune,
                    label = "Custom",
                    selected = customSelected,
                    tag = "canvas_preset_custom",
                    onClick = {
                        showCustomInputs = true
                        errorMsg = null
                    }
                )
            }

            if (showCustomInputs) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = widthText,
                        onValueChange = { input ->
                            widthText = input.filter { it.isDigit() }.take(4)
                            errorMsg = null
                        },
                        label = { Text("Width") },
                        placeholder = { Text("1080") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("custom_width_input")
                    )

                    OutlinedTextField(
                        value = heightText,
                        onValueChange = { input ->
                            heightText = input.filter { it.isDigit() }.take(4)
                            errorMsg = null
                        },
                        label = { Text("Height") },
                        placeholder = { Text("1920") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("custom_height_input")
                    )
                }

                if (errorMsg != null) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Button(
                    onClick = {
                        val w = widthText.trim().toIntOrNull()
                        val h = heightText.trim().toIntOrNull()
                        val ok = if (w != null && h != null && w in 64..8192 && h in 64..8192) {
                            onApplyCustom("", "${w}x${h}", true)
                        } else {
                            false
                        }
                        if (!ok) {
                            errorMsg = "Enter valid Width & Height (64–8192)"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue, contentColor = Color.White),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("apply_custom_canvas_button")
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = "Apply")
                    Spacer(Modifier.width(6.dp))
                    Text("Apply", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun CanvasPresetCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    val styleColors = StudioStyleTheme.colors
    Column(
        modifier = modifier
            .neumorphicRaised(
                cornerRadius = 14.dp,
                surfaceOverride = if (selected) styleColors.minimalistPrimary.copy(alpha = 0.16f) else styleColors.neuSurface,
                selectedBorderColor = if (selected) styleColors.minimalistPrimary else null,
                borderWidth = if (selected) 1.5.dp else 1.dp
            )
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = styleColors.ink,
            modifier = Modifier.size(24.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = styleColors.ink,
            maxLines = 1
        )
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Selected",
                tint = styleColors.ink,
                modifier = Modifier.size(14.dp)
            )
        } else {
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

