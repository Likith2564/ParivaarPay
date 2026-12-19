package com.parivaarpay.shared.domain.qr

import com.parivaarpay.shared.domain.Money

enum class QrFormat { UPI_URI, EMVCO_TLV }

/**
 * Result of parsing a decoded QR string (docs/PRODUCT.md §8.4).
 */
sealed interface QrParseResult {
    data class ParsedPayee(
        val payeeVpa: String,
        val payeeName: String,
        val amountPaise: Long? = null,
        val minAmountPaise: Long? = null,
        val currency: String = "INR",
        val merchantCode: String? = null,
        val isMerchant: Boolean = false,
        val txnRef: String? = null,
        val note: String? = null,
        val merchantTxnId: String? = null,
        val url: String? = null,
        val mode: String? = null,
        val orgId: String? = null,
        val sign: String? = null,
        val format: QrFormat = QrFormat.UPI_URI,
    ) : QrParseResult

    data object NotUpi : QrParseResult

    /** Malformed UPI/EMVCo payload. [reason] is a stable code, never user text. */
    data class Invalid(val reason: String) : QrParseResult
}

/**
 * Pure QR parser for UPI URI QRs and EMVCo/BharatQR TLV payloads.
 *
 * Security note: never trust `pn` for risk decisions; [ParsedPayee.payeeVpa] is
 * the identity. EMVCo TLV tag layout is marked [VERIFY] against real BharatQR
 * samples (docs/PRODUCT.md §8.4); this parser is deliberately tolerant about
 * which merchant-account-info tag (26..51) carries the VPA.
 */
object QrParser {
    private const val UPI_PREFIX = "upi://pay"
    private const val MAX_INPUT_CHARS = 8192
    private val VPA_RE = Regex("^[a-zA-Z0-9.\\-_]{2,256}@[a-zA-Z]{2,64}$")
    private val CRITICAL_KEYS = setOf("pa", "am", "mam", "cu", "mc")

    fun isValidVpa(vpa: String): Boolean = VPA_RE.matches(vpa)

    fun parse(raw: String): QrParseResult {
        val s = raw.trim()
        if (s.isEmpty()) return QrParseResult.NotUpi
        if (s.length > MAX_INPUT_CHARS) return QrParseResult.Invalid("too_long")

        if (s.length >= UPI_PREFIX.length && s.substring(0, UPI_PREFIX.length).equals(UPI_PREFIX, ignoreCase = true)) {
            if (s.length == UPI_PREFIX.length) return QrParseResult.Invalid("missing_pa")
            if (s[UPI_PREFIX.length] != '?') return QrParseResult.NotUpi
            return parseUpiUri(s.substring(UPI_PREFIX.length + 1))
        }
        if (s.startsWith("000201")) {
            return parseEmvCo(s)
        }
        return QrParseResult.NotUpi
    }

    private fun parseUpiUri(query: String): QrParseResult {
        val parsed = parseQuery(query)
            ?: return QrParseResult.Invalid("invalid_encoding")
        if (parsed.duplicateCritical) return QrParseResult.Invalid("duplicate_param")
        val params = parsed.values

        val rawPa = params["pa"]?.trim().orEmpty()
        if (rawPa.isEmpty()) return QrParseResult.Invalid("missing_pa")
        if (!VPA_RE.matches(rawPa)) return QrParseResult.Invalid("invalid_pa")

        val rawName = params["pn"]?.trim().orEmpty()
        val payeeName = rawName.ifEmpty { rawPa.substringBefore('@') }
        return finishUpi(params, rawPa, payeeName)
    }

    private fun finishUpi(params: Map<String, String>, vpa: String, payeeName: String): QrParseResult {
        val amountPaise: Long?
        if (hasKey(params, "am")) {
            val raw = params["am"].orEmpty().trim()
            val parsed = Money.parseDecimalToPaise(raw)
            if (parsed == null || parsed <= 0L) return QrParseResult.Invalid("invalid_amount")
            amountPaise = parsed
        } else {
            amountPaise = null
        }

        val minAmountPaise: Long?
        if (hasKey(params, "mam")) {
            val raw = params["mam"].orEmpty().trim()
            val parsed = Money.parseDecimalToPaise(raw)
            if (parsed == null || parsed < 0L) return QrParseResult.Invalid("invalid_amount")
            minAmountPaise = parsed
        } else {
            minAmountPaise = null
        }

        val rawCu = params["cu"]
        if (rawCu != null && !rawCu.trim().equals("INR", ignoreCase = true)) {
            return QrParseResult.Invalid("invalid_currency")
        }

        val mc = params["mc"]?.trim()?.takeIf { it.isNotEmpty() }
        val isMerchant = mc != null && mc != "0000"

        return QrParseResult.ParsedPayee(
            payeeVpa = vpa,
            payeeName = payeeName,
            amountPaise = amountPaise,
            minAmountPaise = minAmountPaise,
            currency = "INR",
            merchantCode = mc,
            isMerchant = isMerchant,
            txnRef = opt(params, "tr"),
            note = opt(params, "tn"),
            merchantTxnId = opt(params, "tid"),
            url = opt(params, "url"),
            mode = opt(params, "mode"),
            orgId = opt(params, "orgid"),
            sign = opt(params, "sign"),
            format = QrFormat.UPI_URI,
        )
    }

    private fun hasKey(params: Map<String, String>, key: String): Boolean = params.containsKey(key)

    private fun opt(params: Map<String, String>, key: String): String? =
        params[key]?.trim()?.takeIf { it.isNotEmpty() }

    private data class ParsedQuery(
        val values: Map<String, String>,
        val duplicateCritical: Boolean,
    )

    private fun parseQuery(query: String): ParsedQuery? {
        val values = LinkedHashMap<String, String>()
        var duplicateCritical = false
        val segments = query.split('&')
        for (segment in segments) {
            if (segment.isEmpty()) continue
            val eq = segment.indexOf('=')
            val rawKey = if (eq < 0) segment else segment.substring(0, eq)
            val rawValue = if (eq < 0) "" else segment.substring(eq + 1)
            val key = percentDecode(rawKey) ?: return null
            val value = percentDecode(rawValue) ?: return null
            val normalizedKey = key.trim().lowercase()
            if (normalizedKey.isEmpty()) continue
            if (values.containsKey(normalizedKey)) {
                if (normalizedKey in CRITICAL_KEYS) duplicateCritical = true
                continue
            }
            values[normalizedKey] = value
        }
        return ParsedQuery(values, duplicateCritical)
    }

    /** Decodes `application/x-www-form-urlencoded` style values (`+` = space). */
    internal fun percentDecode(input: String): String? {
        if ('%' !in input && '+' !in input) return input
        val out = ByteArrayBuilder()
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when {
                ch == '+' -> {
                    out.append(' '.code.toByte())
                    i++
                }
                ch == '%' -> {
                    if (i + 2 >= input.length) return null
                    val hi = hexVal(input[i + 1])
                    val lo = hexVal(input[i + 2])
                    if (hi < 0 || lo < 0) return null
                    out.append(((hi shl 4) or lo).toByte())
                    i += 3
                }
                else -> {
                    // Encode the char (handling surrogate pairs) as UTF-8.
                    val cp = if (ch.isHighSurrogate() && i + 1 < input.length && input[i + 1].isLowSurrogate()) {
                        val codePoint = 0x10000 + ((ch.code - 0xD800) shl 10) + (input[i + 1].code - 0xDC00)
                        i += 2
                        codePoint
                    } else {
                        i++
                        ch.code
                    }
                    val bytes = codePointToUtf8(cp)
                    out.append(bytes)
                }
            }
        }
        return out.toByteArray().decodeToString()
    }

    private fun hexVal(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> -1
    }

    private fun codePointToUtf8(cp: Int): ByteArray = when {
        cp < 0x80 -> byteArrayOf(cp.toByte())
        cp < 0x800 -> byteArrayOf(
            (0xC0 or (cp shr 6)).toByte(),
            (0x80 or (cp and 0x3F)).toByte(),
        )
        cp < 0x10000 -> byteArrayOf(
            (0xE0 or (cp shr 12)).toByte(),
            (0x80 or ((cp shr 6) and 0x3F)).toByte(),
            (0x80 or (cp and 0x3F)).toByte(),
        )
        else -> byteArrayOf(
            (0xF0 or (cp shr 18)).toByte(),
            (0x80 or ((cp shr 12) and 0x3F)).toByte(),
            (0x80 or ((cp shr 6) and 0x3F)).toByte(),
            (0x80 or (cp and 0x3F)).toByte(),
        )
    }

    private class ByteArrayBuilder {
        private var data = ByteArray(64)
        private var size = 0

        fun append(byte: Byte) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = byte
        }

        fun append(bytes: ByteArray) {
            for (b in bytes) append(b)
        }

        fun toByteArray(): ByteArray = data.copyOf(size)
    }

    // ---------------------------------------------------------------------
    // EMVCo / BharatQR TLV  (tag layout [VERIFY] with real QRs)
    // ---------------------------------------------------------------------

    private data class Tlv(val tag: String, val value: String)

    private fun parseTlvs(input: String): List<Tlv>? {
        val out = ArrayList<Tlv>()
        var i = 0
        while (i < input.length) {
            if (i + 4 > input.length) return null
            val tag = input.substring(i, i + 2)
            val lenStr = input.substring(i + 2, i + 4)
            if (!tag.all { it in '0'..'9' } || !lenStr.all { it in '0'..'9' }) return null
            val len = lenStr.toInt()
            i += 4
            if (i + len > input.length) return null
            val value = input.substring(i, i + len)
            out.add(Tlv(tag, value))
            i += len
        }
        return out
    }

    private fun parseEmvCo(payload: String): QrParseResult {
        val top = parseTlvs(payload) ?: return QrParseResult.Invalid("malformed_tlv")
        val map = top.associate { it.tag to it.value }
        // Payload format indicator must be "01" for merchant-presented QR.
        if (map["00"] != null && map["00"] != "01") return QrParseResult.NotUpi

        var vpa: String? = null
        // Merchant account information templates live in tags 26..51.
        for (tlv in top) {
            val tagNum = tlv.tag.toIntOrNull() ?: continue
            if (tagNum !in 26..51) continue
            val inner = parseTlvs(tlv.value) ?: continue
            val byTag = inner.associate { it.tag to it.value }
            val preferred = byTag["01"]?.trim()
            val candidate = when {
                preferred != null && VPA_RE.matches(preferred) -> preferred
                else -> inner.firstNotNullOfOrNull { item ->
                    val v = item.value.trim()
                    if (VPA_RE.matches(v)) v else null
                }
            }
            if (candidate != null) {
                vpa = candidate
                break
            }
        }
        if (vpa == null) return QrParseResult.NotUpi

        val name = map["59"]?.trim()?.takeIf { it.isNotEmpty() } ?: vpa.substringBefore('@')

        val currency = map["53"]?.trim()?.takeIf { it.isNotEmpty() }
        if (currency != null && currency != "356" && !currency.equals("INR", ignoreCase = true)) {
            return QrParseResult.Invalid("invalid_currency")
        }

        val amount: Long?
        val rawAmt = map["54"]?.trim()
        if (rawAmt != null) {
            val parsed = Money.parseDecimalToPaise(rawAmt)
            if (parsed == null || parsed <= 0L) return QrParseResult.Invalid("invalid_amount")
            amount = parsed
        } else {
            amount = null
        }

        val mcc = map["52"]?.trim()?.takeIf { it.isNotEmpty() }
        val isMerchant = mcc != null && mcc != "0000"

        return QrParseResult.ParsedPayee(
            payeeVpa = vpa,
            payeeName = name,
            amountPaise = amount,
            minAmountPaise = null,
            currency = "INR",
            merchantCode = mcc,
            isMerchant = isMerchant,
            format = QrFormat.EMVCO_TLV,
        )
    }
}
