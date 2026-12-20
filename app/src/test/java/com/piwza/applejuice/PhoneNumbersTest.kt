package com.piwza.applejuice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNumbersTest {

    @Test
    fun thaiMobileInEveryFormatMatches() {
        assertTrue(PhoneNumbers.matches("0812345678", "+66812345678"))
        assertTrue(PhoneNumbers.matches("081-234-5678", "66812345678"))
        assertTrue(PhoneNumbers.matches("081 234 5678", "+66 81 234 5678"))
        assertTrue(PhoneNumbers.matches("+660812345678", "0812345678"))
        assertTrue(PhoneNumbers.matches("00 66 81 234 5678", "0812345678"))
        assertTrue(PhoneNumbers.matches("(081) 234-5678", "0812345678"))
    }

    @Test
    fun thaiDigitsWork() {
        assertTrue(PhoneNumbers.matches("๐๘๑๒๓๔๕๖๗๘", "0812345678"))
    }

    @Test
    fun mobileStartingWith06Matches() {
        assertTrue(PhoneNumbers.matches("0661234567", "+66661234567"))
        assertEquals("661234567", PhoneNumbers.normalize("0661234567"))
    }

    @Test
    fun landlineMatches() {
        assertTrue(PhoneNumbers.matches("021234567", "+6621234567"))
        assertTrue(PhoneNumbers.matches("02-123-4567", "6621234567"))
    }

    @Test
    fun differentNumbersDoNotMatch() {
        assertFalse(PhoneNumbers.matches("0812345678", "0812345679"))
        assertFalse(PhoneNumbers.matches("0812345678", "812345"))
        assertFalse(PhoneNumbers.matches("0812345678", "0912345678"))
    }

    @Test
    fun plausibleNumbers() {
        assertTrue(PhoneNumbers.isPlausible("0812345678"))
        assertTrue(PhoneNumbers.isPlausible("+66 81 234 5678"))
        assertTrue(PhoneNumbers.isPlausible("1669"))
        assertFalse(PhoneNumbers.isPlausible("12"))
        assertFalse(PhoneNumbers.isPlausible("abc"))
        // two numbers typed into one box by mistake
        assertFalse(PhoneNumbers.isPlausible("0812345678082-345-6789"))
    }

    @Test
    fun emptyOrShortNeverMatches() {
        assertFalse(PhoneNumbers.matches("", ""))
        assertFalse(PhoneNumbers.matches(null, "0812345678"))
        assertFalse(PhoneNumbers.matches("0812345678", null))
        assertFalse(PhoneNumbers.matches("1", "1"))
    }
}
