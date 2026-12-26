package com.rufusdroid.app.engine

import java.util.Locale

object Formatters {
    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "-"
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.2f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    /**
     * Formats physical drive capacity showing both binary (GiB) and decimal (GB, as printed on labels).
     */
    fun formatDriveCapacity(bytes: Long): String {
        if (bytes <= 0L) return "Tidak diketahui"
        if (bytes >= 1_000_000_000_000L) {
            val tib = bytes / (1024.0 * 1024.0 * 1024.0 * 1024.0)
            val tb = bytes / 1_000_000_000_000.0
            return String.format(Locale.US, "%.2f TiB (%.2f TB)", tib, tb)
        }
        if (bytes >= 1_000_000_000L) {
            val gib = bytes / (1024.0 * 1024.0 * 1024.0)
            val gb = bytes / 1_000_000_000.0
            return String.format(Locale.US, "%.2f GiB (%.1f GB)", gib, gb)
        }
        return formatBytes(bytes)
    }

    fun formatEta(seconds: Long): String {
        if (seconds <= 0L) return "0d"
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return when {
            hrs > 0 -> "${hrs}j ${mins}m ${secs}d"
            mins > 0 -> "${mins}m ${secs}d"
            else -> "${secs}d"
        }
    }
}
