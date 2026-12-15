package app.grabber.core

import java.util.Locale

object Links {
    private val URL = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** Pulls the first web link out of shared text, such as "Look at this https://… via App". */
    fun extract(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val match = URL.find(text) ?: return null
        return match.value.trimEnd('.', ',', ')', ']', '!', '?', ';')
    }
}

object Sizes {
    fun human(bytes: Long?): String {
        if (bytes == null || bytes <= 0) return "Size unknown"
        val units = listOf("B", "KB", "MB", "GB")
        var value = bytes.toDouble()
        var i = 0
        while (value >= 1024 && i < units.lastIndex) {
            value /= 1024
            i++
        }
        return if (i <= 1) String.format(Locale.US, "%.0f %s", value, units[i])
        else String.format(Locale.US, "%.1f %s", value, units[i])
    }

    fun duration(seconds: Int): String {
        if (seconds <= 0) return ""
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    fun eta(seconds: Long): String = when {
        seconds <= 0 -> ""
        seconds < 60 -> "${seconds}s left"
        seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s left"
        else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m left"
    }
}

object FileNames {
    private val BAD = Regex("""[\\/:*?"<>|\p{Cntrl}]""")

    /** Makes a title safe to use as a file name on Android storage. */
    fun safe(title: String?, ext: String): String {
        val base = (title ?: "download").replace(BAD, "_").trim().trim('.').take(80).ifBlank { "download" }
        return "$base.$ext"
    }
}
