package com.piwza.applejuice

/** Decides whether an incoming call should be answered automatically. No Android code, so it is unit-tested. */
object AutoAnswerPolicy {

    enum class Decision { ANSWER, DISABLED, HIDDEN_NUMBER, NOT_IN_LIST, BUSY }

    fun decide(
        enabled: Boolean,
        incomingNumber: String?,
        numberHidden: Boolean,
        allowedNumbers: List<String>,
        hasOtherCall: Boolean,
    ): Decision {
        if (!enabled) return Decision.DISABLED
        if (numberHidden || PhoneNumbers.normalize(incomingNumber).length < 3) return Decision.HIDDEN_NUMBER
        if (allowedNumbers.none { PhoneNumbers.matches(it, incomingNumber) }) return Decision.NOT_IN_LIST
        if (hasOtherCall) return Decision.BUSY
        return Decision.ANSWER
    }
}
