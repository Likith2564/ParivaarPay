package com.parivaarpay.shared.domain

/**
 * Extracts an invite token from a scanned invite link (`.../i/<token>`), a
 * raw invite URL, or a pasted token. Invites are 128-bit base64url tokens.
 */
object InviteTokens {
    private val RAW_RE = Regex("^[A-Za-z0-9_-]{16,128}$")

    fun extract(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        val marker = "/i/"
        val idx = s.indexOf(marker, ignoreCase = true)
        val candidate = if (idx >= 0) {
            s.substring(idx + marker.length).substringBefore('?').substringBefore('#').trim()
        } else {
            s
        }
        val compact = candidate.replace("-", "").replace(" ", "")
        return compact.takeIf { RAW_RE.matches(it) }
    }
}
