package com.example.ui.components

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.compat.DeviceEnvironment
import com.example.data.AppSettings
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAzure
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.glassSurface
import com.example.ui.theme.neumorphicRaised

@Composable
fun SettingsDialog(
    settings: AppSettings,
    onToggleKeepLocalMediaCopy: (Boolean) -> Unit,
    onToggleUnlimitedLayers: (Boolean) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val env = remember(context, config.screenWidthDp, config.screenHeightDp) {
        DeviceEnvironment.detect(
            context = context,
            availWidthDp = config.screenWidthDp.toFloat(),
            availHeightDp = config.screenHeightDp.toFloat()
        )
    }
    val style = StudioStyleTheme.colors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = style.glassFillStrong,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SettingsToggleRow(
                    icon = Icons.Rounded.SaveAlt,
                    iconTint = style.ink,
                    title = "Keep Local Copy of Media",
                    subtitle = "Save a duplicate copy inside the app so your project stays safe even if you delete the original file from your gallery.",
                    checked = settings.keepLocalMediaCopy,
                    onCheckedChange = onToggleKeepLocalMediaCopy,
                    switchTag = "setting_keep_local_copy_switch"
                )

                SettingsToggleRow(
                    icon = Icons.Rounded.Layers,
                    iconTint = style.ink,
                    title = "Unlimited Layers",
                    subtitle = "Add unlimited photo and text layers.",
                    checked = settings.unlimitedLayers,
                    onCheckedChange = onToggleUnlimitedLayers,
                    switchTag = "setting_unlimited_layers_switch"
                )

                SettingsToggleRow(
                    icon = Icons.Rounded.DarkMode,
                    iconTint = style.ink,
                    title = "Dark Mode",
                    subtitle = if (settings.isDarkTheme) "Dark Studio" else "White Studio (Default)",
                    checked = settings.isDarkTheme,
                    onCheckedChange = onToggleDarkTheme,
                    switchTag = "setting_dark_mode_switch"
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassSurface(shape = RoundedCornerShape(16.dp), elevated = true)
                        .padding(12.dp)
                        .testTag("settings_runtime_platform_card"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .neumorphicRaised(cornerRadius = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Devices,
                            contentDescription = null,
                            tint = style.ink,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${env.primaryFormFactor.displayName} • ${env.androidVersionLabel}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Engine: ${env.nativeBackendLabel} • Pure Kotlin Compose • SDK 23–37",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = style.minimalistPrimary,
                    contentColor = Color.White
                )
            ) {
                Text("Done", fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

@Composable
private fun SettingsToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicRaised(cornerRadius = 16.dp)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .glassSurface(shape = CircleShape, elevated = true),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(switchTag)
        )
    }
}
