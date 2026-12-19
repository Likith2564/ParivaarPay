package com.parivaarpay.shared.domain.upi

enum class UpiOutcome {
    SUCCESS,
    FAILURE,
    UNCONFIRMED,
}

data class UpiResult(
    val outcome: UpiOutcome,
    val txnRef: String?,
    /** Sanitized and truncated to 8 KiB; safe to submit as `rawResponse`. */
    val rawResponse: String,
    /** Normalized Status value when present (`SUCCESS`, `FAILURE`, ...). */
    val statusValue: String?,
)

/**
 * Defensive parser for the result extra returned by UPI apps after a
 * `upi://pay` intent. Keys and casing vary per app [VERIFY per app in M0
 * Spike A]. Anything other than an explicit SUCCESS or FAILURE/FAILED maps to
 * UNCONFIRMED so the approver is asked "Did the payment go through?".
 */
object UpiResultParser {
    private const val MAX_RAW_BYTES = 8192
    private const val MAX_TXN_REF_CHARS = 200
    private val TXN_REF_KEYS = listOf("txnref", "txnid", "approvalrefno", "rrn", "utr")

    fun parse(raw: String?): UpiResult {
        val sanitized = sanitizeRaw(raw.orEmpty())
        if (raw.isNullOrBlank()) {
            return UpiResult(UpiOutcome.UNCONFIRMED, null, sanitized, null)
        }
        var status: String? = null
        val txnCandidates = HashMap<String, String>()
        val normalized = raw.trim().trimStart('?', '&')
        for (segment in normalized.split('&', '\n')) {
            val seg = segment.trim()
            if (seg.isEmpty()) continue
            val eq = seg.indexOf('=')
            if (eq <= 0) continue
            val key = decode(seg.substring(0, eq)).trim().lowercase()
            val value = decode(seg.substring(eq + 1)).trim()
            if (key == "status" || key == "txnstatus" || key == "txnstatusdesc") {
                if (key == "status" || key == "txnstatus") status = value
            }
            if (key in TXN_REF_KEYS && value.isNotEmpty() && !txnCandidates.containsKey(key)) {
                txnCandidates[key] = value
            }
            // Some apps return a JSON-ish or space-separated blob; explicit
            // status keys above win, otherwise we stay conservative.
        }
        val normalizedStatus = status?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val outcome = when (normalizedStatus) {
            "SUCCESS" -> UpiOutcome.SUCCESS
            "FAILURE", "FAILED" -> UpiOutcome.FAILURE
            else -> UpiOutcome.UNCONFIRMED
        }
        val txnRef = TXN_REF_KEYS.firstNotNullOfOrNull { txnCandidates[it] }
            ?.take(MAX_TXN_REF_CHARS)
            ?.takeIf { it.isNotEmpty() }
        return UpiResult(outcome, txnRef, sanitized, normalizedStatus)
    }

    /** Strips control characters and truncates to [maxBytes] UTF-8 bytes. */
    fun sanitizeRaw(raw: String, maxBytes: Int = MAX_RAW_BYTES): String {
        val sb = StringBuilder(raw.length)
        var bytes = 0
        for (ch in raw) {
            val code = ch.code
            if (code < 0x20 || code == 0x7F) continue
            val chunk = ch.toString().encodeToByteArray()
            if (bytes + chunk.size > maxBytes) break
            sb.append(ch)
            bytes += chunk.size
        }
        return sb.toString()
    }

    private fun decode(input: String): String {
        val trimmed = input.trim()
        if ('%' !in trimmed && '+' !in trimmed) return trimmed
        return runCatching { decodePercent(trimmed) }.getOrDefault(trimmed)
    }

    private fun decodePercent(input: String): String {
        val out = ArrayList<Byte>(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when {
                ch == '+' -> {
                    out.add(' '.code.toByte())
                    i++
                }
                ch == '%' && i + 2 < input.length -> {
                    val hi = hex(input[i + 1])
                    val lo = hex(input[i + 2])
                    if (hi < 0 || lo < 0) {
                        out.add(ch.code.toByte())
                        i++
                    } else {
                        out.add(((hi shl 4) or lo).toByte())
                        i += 3
                    }
                }
                else -> {
                    for (b in ch.toString().encodeToByteArray()) out.add(b)
                    i++
                }
            }
        }
        return out.toByteArray().decodeToString()
    }

    private fun hex(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> -1
    }
}
