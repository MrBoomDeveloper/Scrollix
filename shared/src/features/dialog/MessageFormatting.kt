package com.mrboomdev.scrollix.features.dialog

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.mrboomdev.scrollix.features.search.formatFileSize

internal fun formatFileSize(bytes: Long): String {
    return when {
        bytes <= 0 -> ""
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        bytes < 1024 * 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
        else -> "${bytes / (1024 * 1024 * 1024)} GB"
    }
}
