package com.piwza.applejuice

import com.piwza.applejuice.AutoAnswerPolicy.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoAnswerPolicyTest {

    private val list = listOf("081-234-5678", "0823456789")

    private fun decide(
        number: String?,
        enabled: Boolean = true,
        hidden: Boolean = false,
        busy: Boolean = false,
    ) = AutoAnswerPolicy.decide(enabled, number, hidden, list, busy)

    @Test
    fun answersNumbersInTheList() {
        assertEquals(Decision.ANSWER, decide("0812345678"))
        assertEquals(Decision.ANSWER, decide("+66812345678"))
        assertEquals(Decision.ANSWER, decide("+66 82 345 6789"))
    }

    @Test
    fun leavesOtherNumbersAlone() {
        assertEquals(Decision.NOT_IN_LIST, decide("0899999999"))
    }

    @Test
    fun doesNothingWhenSwitchedOff() {
        assertEquals(Decision.DISABLED, decide("0812345678", enabled = false))
    }

    @Test
    fun neverAnswersHiddenNumbers() {
        assertEquals(Decision.HIDDEN_NUMBER, decide("0812345678", hidden = true))
        assertEquals(Decision.HIDDEN_NUMBER, decide(null))
        assertEquals(Decision.HIDDEN_NUMBER, decide(""))
    }

    @Test
    fun neverAnswersOverAnotherCall() {
        assertEquals(Decision.BUSY, decide("0812345678", busy = true))
    }

    @Test
    fun emptyListAnswersNothing() {
        assertEquals(
            Decision.NOT_IN_LIST,
            AutoAnswerPolicy.decide(true, "0812345678", false, emptyList(), false),
        )
    }
}
