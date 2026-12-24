package com.parivaarpay.shared.domain

/** Client-side validation mirroring backend D-1/D-11/D-14 limits. */
object Validation {
    private val PIN_RE = Regex("^\\d{4,6}$")

    fun displayName(raw: String): String? {
        val trimmed = raw.trim()
        return trimmed.takeIf { it.isNotEmpty() && it.length <= 60 }
    }

    fun familyName(raw: String): String? = displayName(raw)

    fun pin(raw: String): Boolean = PIN_RE.matches(raw)

    /** Returns a normalized base URL (no trailing slash) or null if invalid. */
    fun baseUrl(raw: String): String? {
        val s = raw.trim().trimEnd('/')
        if (s.isEmpty() || s.length > 300) return null
        if (!s.startsWith("http://", ignoreCase = true) && !s.startsWith("https://", ignoreCase = true)) return null
        val rest = s.substringAfter("://")
        if (rest.isEmpty() || rest.startsWith("/") || rest.any { it.isWhitespace() }) return null
        val hostPart = rest.substringBefore('/')
        if (hostPart.isEmpty() || hostPart.startsWith(":")) return null
        return s
    }

    fun declineNote(raw: String): String? {
        val s = raw.trim()
        return if (s.length <= 200) s.takeIf { it.isNotEmpty() } else null
    }

    /** Accepts common human formatting, stores an international dial string or empty to clear. */
    fun normalizePhoneNumber(raw: String): String? {
        val s = raw.trim().replace(Regex("[\\s().-]"), "")
        if (s.isEmpty()) return ""
        return s.takeIf { Regex("^\\+?[0-9]{7,15}$").matches(it) }
    }
}
