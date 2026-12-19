package com.parivaarpay.shared.domain.qr

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class QrParserTest {
    @Test
    fun parsesStaticUpiQr() {
        val r = QrParser.parse("upi://pay?pa=sharma.store@okaxis&pn=Sharma%20General%20Store&mc=5411&cu=INR")
        val parsed = assertIs<QrParseResult.ParsedPayee>(r)
        assertEquals("sharma.store@okaxis", parsed.payeeVpa)
        assertEquals("Sharma General Store", parsed.payeeName)
        assertEquals(null, parsed.amountPaise)
        assertEquals(true, parsed.isMerchant)
        assertEquals("5411", parsed.merchantCode)
        assertEquals(QrFormat.UPI_URI, parsed.format)
    }

    @Test
    fun parsesAmountAndMinAmountAsPaise() {
        val r = QrParser.parse("upi://pay?pa=shop@paytm&pn=Shop&am=1200.5&mam=50&cu=INR&mc=0000")
        val parsed = assertIs<QrParseResult.ParsedPayee>(r)
        assertEquals(120_050L, parsed.amountPaise)
        assertEquals(5_000L, parsed.minAmountPaise)
        assertEquals(false, parsed.isMerchant)
    }

    @Test
    fun fallsBackToVpaHandleWhenNameMissing() {
        val parsed = assertIs<QrParseResult.ParsedPayee>(QrParser.parse("upi://pay?pa=kamla.devi@ybl&am=10"))
        assertEquals("kamla.devi", parsed.payeeName)
    }

    @Test
    fun plusIsSpaceAndPercentIsUtf8() {
        val parsed = assertIs<QrParseResult.ParsedPayee>(
            QrParser.parse("upi://pay?pa=shop@paytm&pn=Ravi+Kumar+%E2%82%B9+Store"),
        )
        assertEquals("Ravi Kumar ₹ Store", parsed.payeeName)
    }

    @Test
    fun rejectsNonInrAndInvalidInputs() {
        assertEquals(QrParseResult.Invalid("invalid_currency"), QrParser.parse("upi://pay?pa=shop@paytm&cu=USD"))
        assertEquals(QrParseResult.Invalid("invalid_pa"), QrParser.parse("upi://pay?pa=ab@&pn=x"))
        assertEquals(QrParseResult.Invalid("missing_pa"), QrParser.parse("upi://pay?pn=x"))
        assertEquals(QrParseResult.Invalid("invalid_amount"), QrParser.parse("upi://pay?pa=shop@paytm&am=0"))
        assertEquals(QrParseResult.Invalid("duplicate_param"), QrParser.parse("upi://pay?pa=a@paytm&pa=b@paytm"))
        assertEquals(QrParseResult.Invalid("invalid_encoding"), QrParser.parse("upi://pay?pa=shop@paytm&pn=%ZZ"))
        assertEquals(QrParseResult.NotUpi, QrParser.parse("https://example.com"))
        assertEquals(QrParseResult.NotUpi, QrParser.parse("upi://payee?pa=shop@paytm"))
        assertEquals(QrParseResult.NotUpi, QrParser.parse(""))
    }

    @Test
    fun parsesEmvCoTlvMerchant() {
        val tlv = "000201" + "010212" +
            "26380011in.npci.upi0119sharma.store@okaxis" +
            "52045411" + "5303356" + "54071200.00" +
            "5802IN" + "5920Sharma General Store" + "6004Pune"
        val parsed = assertIs<QrParseResult.ParsedPayee>(QrParser.parse(tlv))
        assertEquals(QrFormat.EMVCO_TLV, parsed.format)
        assertEquals("sharma.store@okaxis", parsed.payeeVpa)
        assertEquals("Sharma General Store", parsed.payeeName)
        assertEquals(120_000L, parsed.amountPaise)
        assertEquals(true, parsed.isMerchant)
        assertEquals("5411", parsed.merchantCode)
    }

    @Test
    fun emvWithoutVpaIsNotUpiAndMalformedIsInvalid() {
        val noUpi = "000201" + "010212" + "5802IN" + "5904Test" + "6004Pune"
        assertEquals(QrParseResult.NotUpi, QrParser.parse(noUpi))
        assertEquals(QrParseResult.Invalid("malformed_tlv"), QrParser.parse("0002010102"))
    }

    @Test
    fun vpaRegexBoundaries() {
        assertTrue(QrParser.isValidVpa("a.b-c_1@okaxis"))
        assertTrue(!QrParser.isValidVpa("a@b"))
        assertTrue(!QrParser.isValidVpa("bad name@okaxis"))
        assertTrue(!QrParser.isValidVpa("shop@123"))
    }
}
