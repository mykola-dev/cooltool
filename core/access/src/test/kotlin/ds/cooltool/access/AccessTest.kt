package ds.cooltool.access

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class AccessTest {
    @Test fun onlyGrantedCountsAsGranted() {
        assertTrue(AccessState.Granted.granted)
        assertFalse(AccessState.Missing.granted)
        assertFalse(AccessState.Unsupported("Needs Android 11").granted)
    }

    @Test fun notGrantedKeepsAccessOrderAndTreatsUnknownAsMissing() {
        val states = mapOf(
            Access.Overlay to AccessState.Granted,
            Access.ShellLink to AccessState.Unsupported("old"),
            Access.UsageAccess to AccessState.Missing,
        )
        val wanted = setOf(Access.ShellLink, Access.Overlay, Access.UsageAccess, Access.Microphone)
        assertEquals(listOf(Access.Microphone, Access.UsageAccess, Access.ShellLink), wanted.notGranted(states))
    }

    @Test fun nothingRequiredNeedsNothing() {
        assertTrue(emptySet<Access>().notGranted(emptyMap()).isEmpty())
    }
}
