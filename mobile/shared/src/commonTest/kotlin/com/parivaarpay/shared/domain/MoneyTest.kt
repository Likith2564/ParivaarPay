package com.parivaarpay.shared.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MoneyTest {
    @Test
    fun formatsIndianGrouping() {
        assertEquals("₹0", Money.formatIndian(0))
        assertEquals("₹1", Money.formatIndian(100))
        assertEquals("₹1,200", Money.formatIndian(120_000))
        assertEquals("₹10,000", Money.formatIndian(1_000_000))
        assertEquals("₹1,00,000", Money.formatIndian(10_000_000))
        assertEquals("₹11,00,000", Money.formatIndian(110_000_000))
        assertEquals("₹1,23,45,678", Money.formatIndian(1_234_567_800))
        assertEquals("₹1,234.56", Money.formatIndian(123_456))
        assertEquals("₹1,234.50", Money.formatIndian(123_450))
        assertEquals("1,000", Money.formatIndian(100_000, includeSymbol = false))
    }

    @Test
    fun parsesDecimalsExactlyWithoutFloatingPoint() {
        assertEquals(120_000L, Money.parseDecimalToPaise("1200"))
        assertEquals(120_050L, Money.parseDecimalToPaise("1200.50"))
        assertEquals(120_005L, Money.parseDecimalToPaise("1200.05"))
        assertEquals(100L, Money.parseDecimalToPaise("1"))
        assertEquals(10L, Money.parseDecimalToPaise("0.10"))
        assertEquals(100L, Money.parseDecimalToPaise("01.00"))
        assertNull(Money.parseDecimalToPaise(""))
        assertNull(Money.parseDecimalToPaise("10."))
        assertNull(Money.parseDecimalToPaise(".50"))
        assertNull(Money.parseDecimalToPaise("10.999"))
        assertNull(Money.parseDecimalToPaise("-5"))
        assertNull(Money.parseDecimalToPaise("1,200"))
        assertNull(Money.parseDecimalToPaise("abc"))
        assertNull(Money.parseDecimalToPaise("99999999999999999999"))
    }

    @Test
    fun parsesKeypadWholeRupees() {
        assertEquals(100L, Money.parseWholeRupeesToPaise("1"))
        assertEquals(123_400L, Money.parseWholeRupeesToPaise("1234"))
        assertNull(Money.parseWholeRupeesToPaise(""))
        assertNull(Money.parseWholeRupeesToPaise("12.5"))
        assertNull(Money.parseWholeRupeesToPaise("99999999999999999999"))
    }

    @Test
    fun formatsUpiAmountWithTwoDecimals() {
        assertEquals("1200.00", Money.formatUpiAmount(120_000))
        assertEquals("1.00", Money.formatUpiAmount(100))
        assertEquals("1.05", Money.formatUpiAmount(105))
        assertEquals("0.50", Money.formatUpiAmount(50))
    }
}
