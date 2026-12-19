package com.parivaarpay.shared.domain.upi

import com.parivaarpay.shared.domain.Money

/**
 * Builds the `upi://pay` deep link handed to the approver's UPI app
 * (docs/PRODUCT.md §8.5, F-APR-05). We never handle money or UPI PINs; the
 * licensed UPI app performs the payment.
 */
object UpiUriBuilder {
    fun build(
        payeeVpa: String,
        payeeName: String?,
        amountPaise: Long,
        shortId: String,
        txnRef: String = defaultTxnRef(shortId),
    ): String {
        val params = ArrayList<Pair<String, String>>()
        params.add("pa" to payeeVpa)
        if (!payeeName.isNullOrBlank()) params.add("pn" to payeeName)
        params.add("am" to Money.formatUpiAmount(amountPaise))
        params.add("cu" to "INR")
        params.add("tn" to "ParivaarPay $shortId")
        if (txnRef.isNotBlank()) params.add("tr" to txnRef)
        val query = params.joinToString("&") { (k, v) -> "${percentEncode(k)}=${percentEncode(v)}" }
        return "upi://pay?$query"
    }

    /** `tr` is optional in some P2P flows [VERIFY per UPI app]; keep it short. */
    fun defaultTxnRef(shortId: String): String = "PP$shortId"

    /** RFC 3986 percent-encoding with UTF-8. */
    fun percentEncode(input: String): String {
        val bytes = input.encodeToByteArray()
        val sb = StringBuilder(bytes.size)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            val safe = (c in 'A'.code..'Z'.code) || (c in 'a'.code..'z'.code) ||
                (c in '0'.code..'9'.code) || c == '-'.code || c == '.'.code || c == '_'.code || c == '~'.code
            if (safe) {
                sb.append(c.toChar())
            } else {
                sb.append('%')
                sb.append(HEX[(c shr 4) and 0xF])
                sb.append(HEX[c and 0xF])
            }
        }
        return sb.toString()
    }

    private const val HEX = "0123456789ABCDEF"
}
