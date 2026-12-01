package com.leaftalk.app

import com.leaftalk.app.core.security.LeafIdGenerator
import com.leaftalk.app.data.models.AppThemeMode
import com.leaftalk.app.data.models.CallDirection
import com.leaftalk.app.data.models.CallOutcome
import com.leaftalk.app.data.models.CallStatus
import com.leaftalk.app.data.models.CallType
import com.leaftalk.app.features.callhistory.formatDurationSeconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeafTalkUnitTests {

    @Test
    fun `generated leaf ids match strict six-digit LEAF format`() {
        repeat(50) {
            val candidate = LeafIdGenerator.generateCandidate()
            assertTrue("Invalid candidate: $candidate", LeafIdGenerator.isValidLeafId(candidate))
            assertTrue(candidate.startsWith("LEAF-"))
            assertEquals(11, candidate.length)
        }
    }

    @Test
    fun `leaf id normalization handles lowercase bare digits and whitespace`() {
        assertEquals("LEAF-829451", LeafIdGenerator.normalizeLeafId("  leaf-829451 "))
        assertEquals("LEAF-829451", LeafIdGenerator.normalizeLeafId("829451"))
        assertTrue(LeafIdGenerator.isValidLeafId("leaf-100001"))
        assertFalse(LeafIdGenerator.isValidLeafId("LEAF-12345"))
        assertFalse(LeafIdGenerator.isValidLeafId("LEAF-1234567"))
        assertFalse(LeafIdGenerator.isValidLeafId("LEAF-ABC123"))
    }

    @Test
    fun `username display name and bio validation enforce rules`() {
        assertEquals("forest_caller", LeafIdGenerator.normalizeUsername("  @forest_caller "))
        assertTrue(LeafIdGenerator.isValidUsername("leaf_99"))
        assertFalse(LeafIdGenerator.isValidUsername("ab"))
        assertFalse(LeafIdGenerator.isValidUsername("bad user!"))

        assertTrue(LeafIdGenerator.isValidDisplayName("Jordan Reed"))
        assertFalse(LeafIdGenerator.isValidDisplayName("   "))
        assertFalse(LeafIdGenerator.isValidDisplayName("a".repeat(51)))

        assertTrue(LeafIdGenerator.isValidBio("Available on Wi-Fi"))
        assertFalse(LeafIdGenerator.isValidBio("x".repeat(201)))
    }

    @Test
    fun `enum deserialization safely handles unknown raw values`() {
        assertEquals(AppThemeMode.DARK, AppThemeMode.fromRaw("DARK"))
        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.fromRaw("UNKNOWN_THEME"))

        assertEquals(CallType.VIDEO, CallType.fromRaw("VIDEO"))
        assertEquals(CallType.VOICE, CallType.fromRaw(null))

        assertEquals(CallStatus.CONNECTED, CallStatus.fromRaw("CONNECTED"))
        assertEquals(CallStatus.ENDED, CallStatus.fromRaw("LEGACY_VALUE"))
        assertTrue(CallStatus.ENDED.isTerminal())
        assertTrue(CallStatus.DECLINED.isTerminal())
        assertTrue(CallStatus.MISSED.isTerminal())
        assertTrue(CallStatus.CANCELLED.isTerminal())
        assertTrue(CallStatus.FAILED.isTerminal())
        assertFalse(CallStatus.RINGING.isTerminal())
        assertFalse(CallStatus.CONNECTED.isTerminal())

        assertEquals(CallDirection.INCOMING, CallDirection.fromRaw("INCOMING"))
        assertEquals(CallDirection.OUTGOING, CallDirection.fromRaw("BAD"))

        assertEquals(CallOutcome.MISSED, CallOutcome.fromRaw("MISSED"))
        assertEquals(CallOutcome.COMPLETED, CallOutcome.fromRaw("BAD"))
    }

    @Test
    fun `duration formatting renders mm ss accurately`() {
        assertEquals("00:00", formatDurationSeconds(0))
        assertEquals("00:09", formatDurationSeconds(9))
        assertEquals("02:05", formatDurationSeconds(125))
        assertEquals("65:30", formatDurationSeconds(3930))
    }
}
