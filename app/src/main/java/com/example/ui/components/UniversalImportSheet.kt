package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.importer.ArchiveSortOrder
import com.example.importer.ImportableDirectoryNode
import com.example.importer.ImportableFileItem
import com.example.importer.ImportableFileKind
import com.example.importer.UniversalImportContext
import com.example.importer.UniversalImportTab
import com.example.importer.UniversalImportUiState
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioCoral
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioPurple
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.glassSurface
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed
import com.example.ui.theme.studioOutlinedButtonColors
import com.example.ui.theme.studioTextButtonColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UniversalImportSheet(
    state: UniversalImportUiState,
    onSelectTab: (UniversalImportTab) -> Unit,
    onSelectSortOrder: (ArchiveSortOrder) -> Unit,
    onNavigateDirectory: (ImportableDirectoryNode) -> Unit,
    onNavigateBreadcrumb: (Int) -> Unit,
    onNavigateUpDirectory: () -> Boolean,
    onImportItem: (ImportableFileItem) -> Unit,
    onGrantFolderAccess: () -> Unit,
    onRefresh: () -> Unit,
    onClearStatus: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!state.isVisible) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val style = StudioStyleTheme.colors
    val dateFormatter = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()) }

    BackHandler(enabled = state.activeTab == UniversalImportTab.FILE && state.fileListing.breadcrumbs.isNotEmpty()) {
        onNavigateUpDirectory()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = style.glassFillStrong,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .testTag("universal_import_sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top bar: Close | Import + Context Badge | Refresh + Grant Folder Access
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onDismiss,
                        enabled = !state.isImporting,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("universal_import_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.universal_import_close),
                            tint = style.ink
                        )
                    }
                    Text(
                        text = stringResource(R.string.universal_import_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = style.ink
                    )
                    val contextLabel = when (state.context) {
                        UniversalImportContext.ALL -> stringResource(R.string.universal_import_context_all)
                        UniversalImportContext.FONTS_ONLY -> stringResource(R.string.universal_import_context_fonts)
                        UniversalImportContext.MODELS_ONLY -> stringResource(R.string.universal_import_context_models)
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = style.minimalistPrimary.copy(alpha = if (style.isDark) 0.24f else 0.12f)
                    ) {
                        Text(
                            text = contextLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = style.ink,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = onGrantFolderAccess,
                        enabled = !state.isImporting,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("universal_import_grant_folder_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CreateNewFolder,
                            contentDescription = stringResource(R.string.universal_import_add_folder),
                            tint = style.ink
                        )
                    }
                    IconButton(
                        onClick = onRefresh,
                        enabled = !state.isScanning && !state.isImporting,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("universal_import_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.universal_import_refresh),
                            tint = style.ink
                        )
                    }
                }
            }

            // Strictly Three Tabs: ZIP | Text | File (No "All" tab)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .neumorphicRecessed(cornerRadius = 16.dp)
                    .padding(4.dp)
                    .testTag("universal_import_tab_bar"),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                UniversalImportTab.entries.forEach { tab ->
                    val selected = state.activeTab == tab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .then(
                                if (selected) {
                                    Modifier.neumorphicRaised(
                                        cornerRadius = 12.dp,
                                        surfaceOverride = style.minimalistPrimary.copy(alpha = if (style.isDark) 0.28f else 0.16f),
                                        selectedBorderColor = style.minimalistPrimary,
                                        borderWidth = 1.5.dp
                                    )
                                } else {
                                    Modifier.clip(RoundedCornerShape(12.dp))
                                }
                            )
                            .clickable(enabled = !state.isImporting) { onSelectTab(tab) }
                            .testTag("universal_import_tab_${tab.name.lowercase(Locale.ROOT)}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            color = if (selected) style.minimalistPrimary else style.ink,
                            maxLines = 1
                        )
                    }
                }
            }

            // Progress or status banner
            if (state.isImporting) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassSurface(shape = RoundedCornerShape(14.dp), elevated = true)
                        .padding(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Importing ${state.importingFileName ?: "file"}...",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = style.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            } else if (state.statusMessage != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassSurface(shape = RoundedCornerShape(14.dp), elevated = true)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = state.statusMessage,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (state.isErrorStatus) StudioCoral else style.ink,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onClearStatus,
                            colors = studioTextButtonColors()
                        ) {
                            Text("OK")
                        }
                    }
                }
            }

            if (state.isScanning && !state.isImporting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            when (state.activeTab) {
                UniversalImportTab.ZIP -> {
                    ZipArchivesTabContent(
                        archives = state.archiveItems,
                        sortOrder = state.sortOrder,
                        grantedSafFolderCount = state.grantedSafFolderCount,
                        dateFormatter = dateFormatter,
                        enabled = !state.isImporting,
                        onSelectSortOrder = onSelectSortOrder,
                        onImportItem = onImportItem,
                        onGrantFolderAccess = onGrantFolderAccess,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                }

                UniversalImportTab.TEXT -> {
                    TextFontsTabContent(
                        fonts = state.fontItems,
                        importContext = state.context,
                        grantedSafFolderCount = state.grantedSafFolderCount,
                        dateFormatter = dateFormatter,
                        enabled = !state.isImporting,
                        onImportItem = onImportItem,
                        onGrantFolderAccess = onGrantFolderAccess,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                }

                UniversalImportTab.FILE -> {
                    FileBrowserTabContent(
                        state = state,
                        dateFormatter = dateFormatter,
                        enabled = !state.isImporting,
                        onNavigateDirectory = onNavigateDirectory,
                        onNavigateBreadcrumb = onNavigateBreadcrumb,
                        onNavigateUpDirectory = onNavigateUpDirectory,
                        onImportItem = onImportItem,
                        onGrantFolderAccess = onGrantFolderAccess,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun ZipArchivesTabContent(
    archives: List<ImportableFileItem>,
    sortOrder: ArchiveSortOrder,
    grantedSafFolderCount: Int,
    dateFormatter: SimpleDateFormat,
    enabled: Boolean,
    onSelectSortOrder: (ArchiveSortOrder) -> Unit,
    onImportItem: (ImportableFileItem) -> Unit,
    onGrantFolderAccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = StudioStyleTheme.colors
    var sortMenuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.testTag("universal_import_zip_panel"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Top header row for ZIP tab with 3-dot New/Old sort menu
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Archives (.zip, .rar, .tar) • ${archives.size}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = style.ink
                )
                Text(
                    text = "Sorted: ${sortOrder.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Box {
                IconButton(
                    onClick = { sortMenuExpanded = true },
                    enabled = enabled,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .neumorphicRaised(cornerRadius = 14.dp)
                        .testTag("universal_import_zip_menu_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.universal_import_sort_menu),
                        tint = style.ink
                    )
                }

                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false },
                    containerColor = style.glassFillStrong,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.testTag("universal_import_zip_sort_menu")
                ) {
                    ArchiveSortOrder.entries.forEach { option ->
                        val isSelected = sortOrder == option
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = option.label,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = style.ink
                                )
                            },
                            trailingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = style.minimalistPrimary
                                    )
                                }
                            } else null,
                            onClick = {
                                sortMenuExpanded = false
                                onSelectSortOrder(option)
                            },
                            modifier = Modifier.testTag("universal_import_sort_${option.name.lowercase(Locale.ROOT)}")
                        )
                    }
                }
            }
        }

        if (archives.isEmpty()) {
            EmptyImportStateCard(
                message = "No .zip, .rar, or .tar archive files found in accessible storage.",
                showGrantFolder = grantedSafFolderCount == 0,
                onGrantFolderAccess = onGrantFolderAccess
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("universal_import_zip_list"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(archives, key = { it.id }) { item ->
                    ImportableFileRow(
                        item = item,
                        dateFormatter = dateFormatter,
                        enabled = enabled,
                        onClick = { onImportItem(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun TextFontsTabContent(
    fonts: List<ImportableFileItem>,
    importContext: UniversalImportContext,
    grantedSafFolderCount: Int,
    dateFormatter: SimpleDateFormat,
    enabled: Boolean,
    onImportItem: (ImportableFileItem) -> Unit,
    onGrantFolderAccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = StudioStyleTheme.colors

    Column(
        modifier = modifier.testTag("universal_import_text_panel"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Font Files (.ttf, .otf) • ${fonts.size}",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = style.ink
        )

        if (importContext == UniversalImportContext.MODELS_ONLY) {
            EmptyImportStateCard(
                message = "Model import mode only imports .onnx models and archives containing .onnx models. Switch to ZIP or File.",
                showGrantFolder = false,
                onGrantFolderAccess = onGrantFolderAccess
            )
        } else if (fonts.isEmpty()) {
            EmptyImportStateCard(
                message = "No .ttf or .otf font files found in accessible storage.",
                showGrantFolder = grantedSafFolderCount == 0,
                onGrantFolderAccess = onGrantFolderAccess
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("universal_import_text_list"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(fonts, key = { it.id }) { item ->
                    ImportableFileRow(
                        item = item,
                        dateFormatter = dateFormatter,
                        enabled = enabled,
                        onClick = { onImportItem(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun FileBrowserTabContent(
    state: UniversalImportUiState,
    dateFormatter: SimpleDateFormat,
    enabled: Boolean,
    onNavigateDirectory: (ImportableDirectoryNode) -> Unit,
    onNavigateBreadcrumb: (Int) -> Unit,
    onNavigateUpDirectory: () -> Boolean,
    onImportItem: (ImportableFileItem) -> Unit,
    onGrantFolderAccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = StudioStyleTheme.colors
    val listing = state.fileListing

    Column(
        modifier = modifier.testTag("universal_import_file_panel"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Breadcrumb bar with Up navigation
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (listing.breadcrumbs.isNotEmpty()) {
                IconButton(
                    onClick = { onNavigateUpDirectory() },
                    enabled = enabled,
                    modifier = Modifier
                        .size(40.dp)
                        .neumorphicRaised(cornerRadius = 12.dp)
                        .testTag("universal_import_file_up_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.universal_import_up),
                        tint = style.ink,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (listing.breadcrumbs.isEmpty()) {
                        style.minimalistPrimary.copy(alpha = 0.18f)
                    } else {
                        style.neuSurface
                    },
                    modifier = Modifier
                        .clickable(enabled = enabled && listing.breadcrumbs.isNotEmpty()) {
                            onNavigateBreadcrumb(-1)
                        }
                        .testTag("universal_import_breadcrumb_root")
                ) {
                    Text(
                        text = "Storage",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = style.ink,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                listing.breadcrumbs.forEachIndexed { idx, crumb ->
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    val isLast = idx == listing.breadcrumbs.lastIndex
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isLast) {
                            style.minimalistPrimary.copy(alpha = 0.18f)
                        } else {
                            style.neuSurface
                        },
                        modifier = Modifier
                            .clickable(enabled = enabled && !isLast) {
                                onNavigateBreadcrumb(idx)
                            }
                    ) {
                        Text(
                            text = crumb.name,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isLast) FontWeight.Bold else FontWeight.Medium,
                            color = style.ink,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        if (listing.directories.isEmpty() && listing.files.isEmpty()) {
            val emptyHint = when (state.context) {
                UniversalImportContext.FONTS_ONLY ->
                    "No folders or files with .ttf, .otf, .zip, .rar, or .tar resources found here."
                UniversalImportContext.MODELS_ONLY ->
                    "No folders or files with .onnx, .zip, .rar, or .tar resources found here."
                UniversalImportContext.ALL ->
                    "No folders or files with .zip, .rar, .tar, .ttf, .otf, or .onnx resources found here."
            }
            EmptyImportStateCard(
                message = emptyHint,
                showGrantFolder = state.grantedSafFolderCount == 0 && listing.breadcrumbs.isEmpty(),
                onGrantFolderAccess = onGrantFolderAccess
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("universal_import_file_list"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(listing.directories, key = { it.id }) { dir ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .neumorphicRaised(cornerRadius = 16.dp)
                            .clickable(enabled = enabled) { onNavigateDirectory(dir) }
                            .minimumInteractiveComponentSize()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("universal_import_dir_${dir.name}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(StudioAmber.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = StudioAmber,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = dir.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = style.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (dir.isSafRoot) "Granted Storage Folder" else dir.displayPath,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = "Open folder",
                            tint = style.ink
                        )
                    }
                }

                items(listing.files, key = { it.id }) { item ->
                    ImportableFileRow(
                        item = item,
                        dateFormatter = dateFormatter,
                        enabled = enabled,
                        onClick = { onImportItem(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportableFileRow(
    item: ImportableFileItem,
    dateFormatter: SimpleDateFormat,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val style = StudioStyleTheme.colors
    val (iconVector, accentColor) = when {
        item.kind.isArchive -> Icons.Rounded.FolderZip to MinimalistRoyalBlue
        item.kind.isFont -> Icons.Rounded.FontDownload to StudioPurple
        else -> Icons.Rounded.AutoFixHigh to StudioEmerald
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicRaised(cornerRadius = 16.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .minimumInteractiveComponentSize()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("universal_import_item_${item.displayName}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = iconVector,
                contentDescription = item.kind.badgeLabel,
                tint = accentColor,
                modifier = Modifier.size(20.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = item.displayName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = style.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val dateText = if (item.modifiedAtMillis > 0L) {
                dateFormatter.format(Date(item.modifiedAtMillis))
            } else {
                "Unknown date"
            }
            Text(
                text = "${formatFileSize(item.sizeBytes)} • $dateText • ${item.parentDisplayPath}",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Surface(
            shape = RoundedCornerShape(999.dp),
            color = accentColor.copy(alpha = 0.14f)
        ) {
            Text(
                text = item.kind.badgeLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = style.ink,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun EmptyImportStateCard(
    message: String,
    showGrantFolder: Boolean,
    onGrantFolderAccess: () -> Unit
) {
    val style = StudioStyleTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicRecessed(cornerRadius = 18.dp)
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (showGrantFolder) {
                OutlinedButton(
                    onClick = onGrantFolderAccess,
                    colors = studioOutlinedButtonColors(),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("universal_import_empty_grant_folder_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CreateNewFolder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.universal_import_grant_folder_cta),
                        fontWeight = FontWeight.SemiBold,
                        color = style.ink
                    )
                }
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
