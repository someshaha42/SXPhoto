package com.example.importer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings

data class AllFilesAccessUiState(
    val isGranted: Boolean = false,
    val shouldShowPromptDialog: Boolean = false,
    val isRevokedNotice: Boolean = false
)

/**
 * Helper for Android 16 (API 36) MANAGE_EXTERNAL_STORAGE (All Files Access) permission checks
 * and system settings navigation.
 */
object AllFilesAccessHelper {

    fun isAllFilesAccessGranted(): Boolean {
        return runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
    }

    fun buildManageAllFilesSettingsIntent(context: Context): Intent {
        val packageIntent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        return if (packageIntent.resolveActivity(context.packageManager) != null) {
            packageIntent
        } else {
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        }
    }
}
