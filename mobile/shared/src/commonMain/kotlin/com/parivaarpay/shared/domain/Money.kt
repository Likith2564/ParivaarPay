package com.parivaarpay.shared.domain

/**
 * Money helpers. All amounts are integer paise (docs/PRODUCT.md §17.3):
 * never use floating point for money.
 */
object Money {
    const val MIN_PAISE: Long = 100L // ₹1
    const val DEFAULT_MAX_PAISE: Long = 100_000L // ₹1,000 (family rules default)

    private val DECIMAL_RE = Regex("^[0-9]+(\\.[0-9]{1,2})?$")

    /**
     * Formats paise with Indian lakh/crore grouping, e.g. 120000 -> "₹1,200",
     * 10000000 -> "₹1,00,000", 123456 -> "₹1,234.56".
     */
    fun formatIndian(paise: Long, includeSymbol: Boolean = true): String {
        val negative = paise < 0
        val abs = if (negative) -paise else paise
        val rupees = abs / 100L
        val fraction = (abs % 100L).toInt()
        val grouped = groupIndian(rupees.toString())
        val body = buildString {
            if (negative) append('-')
            if (includeSymbol) append('₹')
            append(grouped)
            if (fraction != 0) {
                append('.')
                append(fraction.toString().padStart(2, '0'))
            }
        }
        return body
    }

    /** Groups a non-negative integer digit string with Indian grouping. */
    fun groupIndian(digits: String): String {
        if (digits.length <= 3) return digits
        val lastThree = digits.substring(digits.length - 3)
        var rest = digits.substring(0, digits.length - 3)
        val groups = ArrayDeque<String>()
        while (rest.length > 2) {
            groups.addFirst(rest.substring(rest.length - 2))
            rest = rest.substring(0, rest.length - 2)
        }
        if (rest.isNotEmpty()) groups.addFirst(rest)
        return (groups + lastThree).joinToString(",")
    }

    /**
     * Parses a decimal rupee string (e.g. UPI QR `am=1200.50`) into paise.
     * Returns null for malformed input or overflow.
     */
    fun parseDecimalToPaise(raw: String): Long? {
        val s = raw.trim()
        if (s.isEmpty() || !DECIMAL_RE.matches(s)) return null
        val dot = s.indexOf('.')
        val rupeePart = if (dot < 0) s else s.substring(0, dot)
        val paisePart = if (dot < 0) "" else s.substring(dot + 1)
        val rupees = parseNonNegativeLong(rupeePart) ?: return null
        if (rupees > (Long.MAX_VALUE / 100L)) return null
        var paise = rupees * 100L
        if (paisePart.isNotEmpty()) {
            val padded = paisePart.padEnd(2, '0')
            val frac = padded.toLongOrNull() ?: return null
            if (paise > Long.MAX_VALUE - frac) return null
            paise += frac
        }
        return paise
    }

    /**
     * Parses whole-rupee keypad digits into paise. Empty or overflow returns
     * null.
     */
    fun parseWholeRupeesToPaise(digits: String): Long? {
        val s = digits.trim()
        if (s.isEmpty() || !s.all { it in '0'..'9' }) return null
        val rupees = parseNonNegativeLong(s) ?: return null
        if (rupees > (Long.MAX_VALUE / 100L)) return null
        return rupees * 100L
    }

    /** Formats paise for a `upi://pay` `am` parameter, e.g. 120000 -> "1200.00". */
    fun formatUpiAmount(paise: Long): String {
        require(paise >= 0) { "amount must be non-negative" }
        val rupees = paise / 100L
        val frac = (paise % 100L).toInt()
        return "$rupees.${frac.toString().padStart(2, '0')}"
    }

    private fun parseNonNegativeLong(s: String): Long? {
        if (s.isEmpty()) return null
        var value = 0L
        for (ch in s) {
            if (ch !in '0'..'9') return null
            val digit = (ch - '0').toLong()
            if (value > (Long.MAX_VALUE - digit) / 10L) return null
            value = value * 10L + digit
        }
        return value
    }
}
