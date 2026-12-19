package com.piwza.applejuice

import org.junit.Assert.*
import org.junit.Test

class PhoneUtilTest {
    @Test fun thaiInternationalMatchesLocal() {
        assertTrue(PhoneUtil.same("+66 81 234 5678", "0812345678"))
        assertTrue(PhoneUtil.same("0066812345678", "081-234-5678"))
    }
    @Test fun differentNumbersDoNotMatch() {
        assertFalse(PhoneUtil.same("0812345678", "0812345679"))
        assertFalse(PhoneUtil.same("", "0812345678"))
    }
}
