package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.compat.rememberDeviceEnvironment
import com.example.data.AppThemeMode
import com.example.data.ProjectEntity
import com.example.importer.AllFilesAccessUiState
import com.example.ui.theme.StudioAtmosphericBackground
import com.example.ui.theme.StudioAzure
import com.example.ui.theme.StudioCoral
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.glassSurface
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed
import com.example.ui.theme.studioTextButtonColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    projects: List<ProjectEntity>,
    statusBanner: String? = null,
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    allFilesAccessState: AllFilesAccessUiState = AllFilesAccessUiState(isGranted = true),
    onRequestAllFilesAccess: () -> Unit = {},
    onDismissAllFilesPrompt: () -> Unit = {},
    onSelectThemeMode: (AppThemeMode) -> Unit = {},
    onClearBanner: () -> Unit = {},
    onImportClick: () -> Unit = {},
    onSavedMediaClick: () -> Unit = {},
    onNewProjectClick: () -> Unit,
    onOpenProject: (String) -> Unit,
    onSaveProject: (String) -> Unit = {},
    onDeleteProject: (String) -> Unit,
    onDeleteProjects: (Set<String>) -> Unit = { ids -> ids.forEach(onDeleteProject) }
) {
    val dateFormat = remember { SimpleDateFormat("dd MMM yyyy • hh:mm a", Locale.getDefault()) }
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedProjectIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var themeMenuExpanded by remember { mutableStateOf(false) }
    val isSelectionMode = selectedProjectIds.isNotEmpty()
    val style = StudioStyleTheme.colors

    LaunchedEffect(projects) {
        val validIds = projects.mapTo(HashSet()) { it.id }
        if (selectedProjectIds.any { it !in validIds }) {
            selectedProjectIds = selectedProjectIds.intersect(validIds)
        }
    }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            onClearBanner()
        }
    }

    BackHandler(enabled = isSelectionMode) {
        selectedProjectIds = emptySet()
    }

    fun toggleSelection(projectId: String) {
        selectedProjectIds = if (projectId in selectedProjectIds) {
            selectedProjectIds - projectId
        } else {
            selectedProjectIds + projectId
        }
    }

    StudioAtmosphericBackground {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassSurface(
                            shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp),
                            elevated = false
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (isSelectionMode) "${selectedProjectIds.size} Selected" else "PixelForge",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )

                        if (isSelectionMode) {
                            IconButton(
                                onClick = { selectedProjectIds = emptySet() },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .neumorphicRaised(cornerRadius = 22.dp)
                                    .testTag("home_clear_selection_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear Selection",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box {
                                    val themeButtonIcon = when (themeMode) {
                                        AppThemeMode.AUTO -> Icons.Rounded.BrightnessAuto
                                        AppThemeMode.LIGHT -> Icons.Rounded.LightMode
                                        AppThemeMode.DARK -> Icons.Rounded.DarkMode
                                    }
                                    Row(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .neumorphicRaised(
                                                cornerRadius = 999.dp,
                                                surfaceOverride = style.neuSurface,
                                                selectedBorderColor = style.glassBorderSubtle,
                                                borderWidth = 1.dp
                                            )
                                            .clickable { themeMenuExpanded = true }
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                            .testTag("home_theme_button"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = themeButtonIcon,
                                            contentDescription = "Theme",
                                            tint = style.ink,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Theme",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = style.ink,
                                            maxLines = 1
                                        )
                                    }

                                    DropdownMenu(
                                        expanded = themeMenuExpanded,
                                        onDismissRequest = { themeMenuExpanded = false },
                                        containerColor = style.glassFillStrong,
                                        shape = RoundedCornerShape(18.dp),
                                        modifier = Modifier.testTag("home_theme_menu")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            AppThemeMode.entries.forEach { option ->
                                                val isSelected = themeMode == option
                                                val optionIcon = when (option) {
                                                    AppThemeMode.AUTO -> Icons.Rounded.BrightnessAuto
                                                    AppThemeMode.LIGHT -> Icons.Rounded.LightMode
                                                    AppThemeMode.DARK -> Icons.Rounded.DarkMode
                                                }
                                                Row(
                                                    modifier = Modifier
                                                        .minimumInteractiveComponentSize()
                                                        .neumorphicRaised(
                                                            cornerRadius = 14.dp,
                                                            surfaceOverride = if (isSelected) {
                                                                style.minimalistPrimary.copy(alpha = if (style.isDark) 0.24f else 0.14f)
                                                            } else {
                                                                style.neuSurface
                                                            },
                                                            selectedBorderColor = if (isSelected) {
                                                                style.minimalistPrimary.copy(alpha = 0.78f)
                                                            } else {
                                                                style.glassBorderSubtle
                                                            },
                                                            borderWidth = if (isSelected) 1.5.dp else 1.dp
                                                        )
                                                        .clickable {
                                                            onSelectThemeMode(option)
                                                            themeMenuExpanded = false
                                                        }
                                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                                        .testTag("home_theme_option_${option.name.lowercase()}"),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = optionIcon,
                                                        contentDescription = option.label,
                                                        tint = if (isSelected) style.minimalistPrimary else style.ink,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Text(
                                                        text = option.label,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                        color = style.ink,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                IconButton(
                                    onClick = onImportClick,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .minimumInteractiveComponentSize()
                                        .neumorphicRaised(
                                            cornerRadius = 999.dp,
                                            surfaceOverride = style.neuSurface,
                                            selectedBorderColor = style.glassBorderSubtle,
                                            borderWidth = 1.dp
                                        )
                                        .testTag("home_import_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderOpen,
                                        contentDescription = "Import",
                                        tint = style.ink,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .navigationBarsPadding(),
                contentAlignment = Alignment.Center
            ) {
                val deviceEnv = rememberDeviceEnvironment(maxWidth.value, maxHeight.value)
                val horizontalPad = if (deviceEnv.compactChrome) 12.dp else 18.dp
                val verticalPad = if (deviceEnv.compactChrome) 10.dp else 14.dp
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = deviceEnv.recommendedMaxContentWidth),
                    contentPadding = PaddingValues(horizontal = horizontalPad, vertical = verticalPad),
                    verticalArrangement = Arrangement.spacedBy(if (deviceEnv.compactChrome) 8.dp else 12.dp, Alignment.CenterVertically)
                ) {
                    // Saved Media Action: Frosted Glassmorphism Card Button with Neumorphic Badge
                    item {
                        Button(
                            onClick = onSavedMediaClick,
                            shape = RoundedCornerShape(22.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                            contentPadding = PaddingValues(
                                horizontal = if (deviceEnv.compactChrome) 12.dp else 16.dp,
                                vertical = if (deviceEnv.compactChrome) 8.dp else 10.dp
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (deviceEnv.compactChrome) 50.dp else 54.dp)
                                .glassSurface(
                                    shape = RoundedCornerShape(22.dp),
                                    elevated = true
                                )
                                .focusable()
                                .testTag("saved_media_button")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .neumorphicRaised(cornerRadius = 17.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PermMedia,
                                    contentDescription = "Saved Media",
                                    tint = style.ink,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Saved Media",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Primary Action: Minimalist Vibrant Royal Blue Pill CTA
                    item {
                        Button(
                            onClick = onNewProjectClick,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = style.minimalistPrimary,
                                contentColor = Color.White
                            ),
                            elevation = ButtonDefaults.buttonElevation(
                                defaultElevation = 6.dp,
                                pressedElevation = 2.dp
                            ),
                            contentPadding = PaddingValues(
                                horizontal = if (deviceEnv.compactChrome) 14.dp else 18.dp,
                                vertical = if (deviceEnv.compactChrome) 8.dp else 10.dp
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (deviceEnv.compactChrome) 50.dp else 54.dp)
                                .border(
                                    width = 1.dp,
                                    color = Color.White.copy(alpha = 0.28f),
                                    shape = CircleShape
                                )
                                .focusable()
                                .testTag("new_project_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "New Project",
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "New Project",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Minimalist History Section Header
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 2.dp, top = 6.dp, end = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = style.ink
                                )
                                Text(
                                    text = "History",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .neumorphicRecessed(cornerRadius = 12.dp)
                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = if (isSelectionMode) "${selectedProjectIds.size}/${projects.size}" else "${projects.size}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (projects.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .glassSurface(shape = RoundedCornerShape(24.dp), elevated = true)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(64.dp)
                                            .neumorphicRaised(cornerRadius = 32.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PhotoLibrary,
                                            contentDescription = null,
                                            tint = style.ink,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                    Text(
                                        text = "No projects yet",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Tap New Project to start designing.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        // Ordered newest -> oldest at top, keeping oldest numbered #1 at bottom
                        itemsIndexed(projects, key = { _, item -> item.id }) { index, project ->
                            val number = projects.size - index
                            val isSelected = project.id in selectedProjectIds
                            HistoryProjectCard(
                                number = number,
                                project = project,
                                formattedDate = dateFormat.format(Date(project.updatedAtMillis)),
                                isSelected = isSelected,
                                isSelectionMode = isSelectionMode,
                                onTap = {
                                    if (isSelectionMode) {
                                        toggleSelection(project.id)
                                    } else {
                                        onOpenProject(project.id)
                                    }
                                },
                                onHoldSelect = {
                                    selectedProjectIds = selectedProjectIds + project.id
                                },
                                onSave = { onSaveProject(project.id) },
                                onDeleteAllSelected = {
                                    val toDelete = selectedProjectIds
                                    selectedProjectIds = emptySet()
                                    onDeleteProjects(toDelete)
                                }
                            )
                        }
                    }
                }
            }
        }

        if (allFilesAccessState.shouldShowPromptDialog && !allFilesAccessState.isGranted) {
            AlertDialog(
                onDismissRequest = onDismissAllFilesPrompt,
                containerColor = style.glassFillStrong,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.testTag("all_files_access_dialog"),
                title = {
                    Text(
                        text = stringResource(
                            if (allFilesAccessState.isRevokedNotice) {
                                R.string.all_files_dialog_revoked_title
                            } else {
                                R.string.all_files_dialog_title
                            }
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = style.ink
                    )
                },
                text = {
                    Text(
                        text = stringResource(
                            if (allFilesAccessState.isRevokedNotice) {
                                R.string.all_files_dialog_revoked_message
                            } else {
                                R.string.all_files_dialog_message
                            }
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                confirmButton = {
                    Button(
                        onClick = onRequestAllFilesAccess,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = style.minimalistPrimary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("all_files_allow_button")
                    ) {
                        Text(
                            text = stringResource(R.string.all_files_dialog_allow),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onDismissAllFilesPrompt,
                        colors = studioTextButtonColors(),
                        modifier = Modifier.testTag("all_files_dismiss_button")
                    ) {
                        Text(stringResource(R.string.all_files_dialog_not_now))
                    }
                }
            )
        }
    }
}

@Composable
private fun HistoryProjectCard(
    number: Int,
    project: ProjectEntity,
    formattedDate: String,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onTap: () -> Unit,
    onHoldSelect: () -> Unit,
    onSave: () -> Unit,
    onDeleteAllSelected: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val style = StudioStyleTheme.colors

    val thumbBitmap = remember(project.thumbnailPath, project.updatedAtMillis) {
        project.thumbnailPath?.let { path ->
            val f = File(path)
            if (f.exists()) BitmapFactory.decodeFile(path)?.asImageBitmap() else null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .focusable()
            .neumorphicRaised(
                cornerRadius = 20.dp,
                surfaceOverride = if (isSelected) style.minimalistPrimary.copy(alpha = 0.18f) else style.neuSurface,
                selectedBorderColor = if (isSelected) style.minimalistPrimary else null,
                borderWidth = if (isSelected) 2.dp else 1.dp
            )
            .semantics {
                onClick {
                    onTap()
                    true
                }
            }
            .pointerInput(project.id, isSelectionMode) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var triggeredHold = false
                    val progressJob = scope.launch {
                        delay(500L)
                        triggeredHold = true
                        onHoldSelect()
                    }
                    val up = waitForUpOrCancellation()
                    progressJob.cancel()
                    if (up != null && !triggeredHold) {
                        onTap()
                    }
                }
            }
            .testTag("history_project_card_$number")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (isSelectionMode) {
                Icon(
                    imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = if (isSelected) "Selected" else "Select",
                    tint = style.ink,
                    modifier = Modifier.size(26.dp)
                )
            } else {
                // Neumorphic Circular Index Badge
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .neumorphicRecessed(cornerRadius = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = number.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = style.ink
                    )
                }
            }

            // Recessed Thumbnail Well
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .neumorphicRecessed(cornerRadius = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                if (thumbBitmap != null) {
                    Image(
                        bitmap = thumbBitmap,
                        contentDescription = project.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(12.dp))
                    )
                }
            }

            // Title + Ratio + Date/Time
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = project.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .glassSurface(shape = RoundedCornerShape(8.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = project.aspectLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Box(
                        modifier = Modifier
                            .glassSurface(shape = RoundedCornerShape(8.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${project.layerCount} layers",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text(
                    text = formattedDate,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (isSelectionMode) {
                if (isSelected) {
                    IconButton(
                        onClick = onDeleteAllSelected,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .neumorphicRaised(cornerRadius = 22.dp)
                            .testTag("history_delete_selected_button_$number")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete Selected",
                            tint = style.ink
                        )
                    }
                }
            } else {
                IconButton(
                    onClick = onSave,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .neumorphicRaised(cornerRadius = 22.dp)
                        .testTag("history_save_button_$number")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Save,
                        contentDescription = "Save Project",
                        tint = style.ink
                    )
                }
            }
        }
    }
}
