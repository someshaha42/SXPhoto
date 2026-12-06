package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.BackgroundConfig
import com.example.ui.theme.CheckerDark1
import com.example.ui.theme.CheckerDark2
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.glassSurface
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed
import kotlin.math.roundToInt

@Composable
fun BackgroundSettingsPanel(
    background: BackgroundConfig,
    onUpdateBackground: ((BackgroundConfig) -> BackgroundConfig) -> Unit
) {
    val styleColors = StudioStyleTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .glassSurface(shape = RoundedCornerShape(20.dp), strong = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Background",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Icon(
                    imageVector = Icons.Rounded.Palette,
                    contentDescription = "Background",
                    tint = styleColors.ink,
                    modifier = Modifier.size(20.dp)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .neumorphicRaised(
                        cornerRadius = 12.dp,
                        surfaceOverride = styleColors.minimalistPrimary.copy(alpha = 0.14f),
                        selectedBorderColor = styleColors.minimalistPrimary,
                        borderWidth = 1.5.dp
                    )
                    .padding(vertical = 10.dp, horizontal = 12.dp)
                    .testTag("bg_tab_transparent"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Transparent",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = styleColors.ink
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .neumorphicRecessed(cornerRadius = 14.dp)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(80.dp)
                        .clip(RoundedCornerShape(12.dp))
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cell = 12.dp.toPx()
                        val cols = (size.width / cell).toInt() + 1
                        val rows = (size.height / cell).toInt() + 1
                        for (r in 0..rows) {
                            for (c in 0..cols) {
                                val base = if ((r + c) % 2 == 0) CheckerDark1 else CheckerDark2
                                drawRect(
                                    color = base.copy(alpha = background.checkerboardOpacity),
                                    topLeft = Offset(c * cell, r * cell),
                                    size = Size(cell, cell)
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Grid Opacity", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "${(background.checkerboardOpacity * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                InfiniteSlider(
                    value = background.checkerboardOpacity,
                    onValueChange = { op ->
                        onUpdateBackground { it.copy(checkerboardOpacity = op) }
                    },
                    label = "Grid Opacity",
                    minValue = 0.1f,
                    maxValue = 1f,
                    sensitivityPerFullSwipe = 0.9f,
                    modifier = Modifier.testTag("bg_grid_opacity_slider")
                )
            }
        }
    }
}
