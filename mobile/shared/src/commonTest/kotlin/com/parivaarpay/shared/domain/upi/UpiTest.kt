package com.parivaarpay.shared.domain.upi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpiTest {
    @Test
    fun buildsUpiUriWithRequiredParams() {
        val uri = UpiUriBuilder.build(
            payeeVpa = "sharma.store@okaxis",
            payeeName = "Sharma General Store",
            amountPaise = 120_000,
            shortId = "ABCD1234",
        )
        assertEquals(
            "upi://pay?pa=sharma.store%40okaxis&pn=Sharma%20General%20Store&am=1200.00&cu=INR&tn=ParivaarPay%20ABCD1234&tr=PPABCD1234",
            uri,
        )
    }

    @Test
    fun buildsUriWithoutPayeeName() {
        val uri = UpiUriBuilder.build("maa.help@ybl", null, 100, "SHORT123")
        assertTrue(uri.contains("am=1.00"))
        assertTrue(!uri.contains("pn="))
        assertTrue(uri.contains("tr=PPSHORT123"))
    }

    @Test
    fun parsesSuccessResponseCaseInsensitively() {
        val result = UpiResultParser.parse("txnId=123456789&responseCode=00&Status=success&txnRef=REF-1")
        assertEquals(UpiOutcome.SUCCESS, result.outcome)
        assertEquals("REF-1", result.txnRef)
        assertEquals("SUCCESS", result.statusValue)
    }

    @Test
    fun parsesTxnIdFallbackAndEncodedValues() {
        val result = UpiResultParser.parse("Status=SUCCESS&txnId=TX%2F123&responseCode=00")
        assertEquals(UpiOutcome.SUCCESS, result.outcome)
        assertEquals("TX/123", result.txnRef)
    }

    @Test
    fun mapsFailureAndFailed() {
        assertEquals(UpiOutcome.FAILURE, UpiResultParser.parse("Status=FAILURE&responseCode=01").outcome)
        assertEquals(UpiOutcome.FAILURE, UpiResultParser.parse("status=FAILED&responseCode=1").outcome)
    }

    @Test
    fun ambiguousOrMissingIsUnconfirmed() {
        assertEquals(UpiOutcome.UNCONFIRMED, UpiResultParser.parse(null).outcome)
        assertEquals(UpiOutcome.UNCONFIRMED, UpiResultParser.parse("").outcome)
        assertEquals(UpiOutcome.UNCONFIRMED, UpiResultParser.parse("Status=SUBMITTED").outcome)
        assertEquals(UpiOutcome.UNCONFIRMED, UpiResultParser.parse("Status=PENDING").outcome)
        assertEquals(UpiOutcome.UNCONFIRMED, UpiResultParser.parse("Status=CANCELLED").outcome)
        assertEquals(UpiOutcome.UNCONFIRMED, UpiResultParser.parse("responseCode=00").outcome)
        assertEquals(UpiOutcome.UNCONFIRMED, UpiResultParser.parse("garbage").outcome)
    }

    @Test
    fun sanitizesRawResponseAndLimitsTxnRef() {
        val dirty = "Status=SUCCESS\u0000\u0007&txnRef=" + "A".repeat(300) + "\n"
        val result = UpiResultParser.parse(dirty)
        assertTrue(!result.rawResponse.contains('\u0000'))
        assertTrue(!result.rawResponse.contains('\u0007'))
        assertEquals(200, result.txnRef?.length)
        val big = "x".repeat(9000)
        assertTrue(UpiResultParser.sanitizeRaw(big).encodeToByteArray().size <= 8192)
        assertNull(UpiResultParser.parse("Status=SUCCESS").txnRef)
    }
}
