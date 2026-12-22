package com.dextral.findphone.permissions

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The whole point of the truth table is that `shouldShowRequestPermissionRationale` cannot tell "never asked" from
 * "denied for good": both report false. [permState] must not send the user to the system dialog in the second case.
 */
class PermStateTest {
    @Test fun grantedIsGrantedWhateverTheHistory() {
        assertEquals(PermState.GRANTED, permState(granted = true, askedBefore = false, rationale = false))
        assertEquals(PermState.GRANTED, permState(granted = true, askedBefore = true, rationale = false))
        assertEquals(PermState.GRANTED, permState(granted = true, askedBefore = true, rationale = true))
    }

    @Test fun firstAskCanShowTheDialog() {
        assertEquals(PermState.CAN_ASK, permState(granted = false, askedBefore = false, rationale = false))
    }

    @Test fun denialThatStillShowsARationaleCanAskAgain() {
        assertEquals(PermState.CAN_ASK, permState(granted = false, askedBefore = true, rationale = true))
    }

    @Test fun denialWithNoRationaleIsBlocked() {
        assertEquals(PermState.BLOCKED, permState(granted = false, askedBefore = true, rationale = false))
    }
}
