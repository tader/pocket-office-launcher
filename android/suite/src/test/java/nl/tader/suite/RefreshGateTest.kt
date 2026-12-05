package nl.tader.suite

import org.junit.Assert.*
import org.junit.Test

class RefreshGateTest {
    @Test fun burstQueuesOnlyOneFollowUpAndCanRefreshAgain() {
        val gate = RefreshGate()
        assertTrue(gate.request())
        repeat(100) { assertFalse(gate.request()) }
        assertTrue(gate.finish())
        assertTrue(gate.request())
        assertFalse(gate.finish())
        assertTrue(gate.request())
        assertFalse(gate.finish())
    }
}
