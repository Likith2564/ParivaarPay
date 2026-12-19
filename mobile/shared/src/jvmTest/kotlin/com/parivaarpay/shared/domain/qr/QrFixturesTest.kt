package com.parivaarpay.shared.domain.qr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Runs every golden vector in fixtures/qr/ (PRODUCT §8.4, §15). Both this
 * Kotlin parser and any future Rust implementation must pass the same files.
 */
class QrFixturesTest {
    @Test
    fun allQrFixturesMatch() {
        val dirPath = System.getProperty("parivaarpay.fixturesDir")
            ?: fail("parivaarpay.fixturesDir system property not set")
        val dir = File(dirPath)
        assertTrue(dir.isDirectory, "fixtures dir not found: $dirPath")
        val txtFiles = dir.listFiles { f -> f.isFile && f.name.endsWith(".txt") }?.sortedBy { it.name }.orEmpty()
        assertTrue(txtFiles.size >= 10, "expected at least 10 QR fixtures, found ${txtFiles.size}")
        for (txt in txtFiles) {
            val name = txt.name.removeSuffix(".txt")
            val jsonFile = File(dir, "$name.json")
            assertTrue(jsonFile.isFile, "missing expected json for $name")
            val raw = txt.readText(Charsets.UTF_8)
            val expected = Json.parseToJsonElement(jsonFile.readText(Charsets.UTF_8)).jsonObject
            val actual = QrParser.parse(raw)
            if (!matches(actual, expected)) {
                fail("QR fixture $name mismatch: expected=$expected actual=$actual raw=$raw")
            }
        }
    }

    private fun matches(actual: QrParseResult, expected: JsonObject): Boolean {
        return when (expected.str("kind")) {
            "NOT_UPI" -> actual is QrParseResult.NotUpi
            "INVALID" -> actual is QrParseResult.Invalid && actual.reason == expected.str("reason")
            "PARSED" -> {
                if (actual !is QrParseResult.ParsedPayee) return false
                var ok = actual.payeeVpa == expected.str("payeeVpa") &&
                    actual.payeeName == expected.str("payeeName")
                if (expected.containsKey("amountPaise")) {
                    ok = ok && actual.amountPaise == expected["amountPaise"]?.jsonPrimitive?.longOrNull
                }
                if (expected.containsKey("minAmountPaise")) {
                    ok = ok && actual.minAmountPaise == expected["minAmountPaise"]?.jsonPrimitive?.longOrNull
                }
                if (expected.containsKey("isMerchant")) {
                    ok = ok && actual.isMerchant == expected["isMerchant"]?.jsonPrimitive?.booleanOrNull
                }
                if (expected.containsKey("merchantCode")) {
                    ok = ok && actual.merchantCode == expected.str("merchantCode")
                }
                if (expected.containsKey("txnRef")) ok = ok && actual.txnRef == expected.str("txnRef")
                if (expected.containsKey("note")) ok = ok && actual.note == expected.str("note")
                if (expected.containsKey("format")) {
                    ok = ok && actual.format.name == expected.str("format")
                }
                ok
            }
            else -> false
        }
    }

    private fun JsonObject.str(key: String): String? =
        this[key]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.jsonPrimitive?.content
}
