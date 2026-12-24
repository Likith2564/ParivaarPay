package com.parivaarpay.shared.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ValidationTest {
    @Test
    fun normalizesOptionalPhoneNumbersForDialer() {
        assertEquals("+919876543210", Validation.normalizePhoneNumber(" +91 (98765) 43210 "))
        assertEquals("9876543210", Validation.normalizePhoneNumber("9876543210"))
        assertEquals("", Validation.normalizePhoneNumber("   "))
        assertNull(Validation.normalizePhoneNumber("123456"))
        assertNull(Validation.normalizePhoneNumber("98765HELLO"))
        assertNull(Validation.normalizePhoneNumber("++919876543210"))
    }
}
