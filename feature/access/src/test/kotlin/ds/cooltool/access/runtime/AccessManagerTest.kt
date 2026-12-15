package ds.cooltool.access.runtime

import android.content.Context
import android.content.ContextWrapper
import ds.cooltool.access.Access
import ds.cooltool.access.AccessState
import ds.cooltool.cockpit.icon.CockpitIcon
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class AccessManagerTest {
    private class FakeHandler(access: Access, override val restartsSources: Boolean) :
        AccessHandler(access, 0, 0, CockpitIcon.Alert, 0, 0) {
        var state: AccessState = AccessState.Missing
        var settled: AccessState? = null
        var environment: Any? = null
        override val request: AccessRequest = AccessRequest.InApp
        override fun check(context: Context) = state
        override suspend fun settle(context: Context): AccessState = settled?.also { state = it } ?: state
        override fun environment(context: Context) = environment
    }

    private val context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
    }
    private val location = FakeHandler(Access.PreciseLocation, restartsSources = true)
    private val overlay = FakeHandler(Access.Overlay, restartsSources = false)
    private var restarts = 0
    private val manager = AccessManager(context, listOf(location, overlay)) { restarts++ }

    @Test
    fun refreshWithoutChangesLeavesSourcesAlone() {
        manager.refresh()
        manager.refresh()
        assertEquals(0, restarts)
        assertEquals(AccessState.Missing, manager.state.value[Access.PreciseLocation])
    }

    @Test
    fun aChangedSourceAccessRestartsSourcesOnce() {
        location.state = AccessState.Granted
        manager.refresh()
        manager.refresh()
        assertEquals(1, restarts)
        assertEquals(AccessState.Granted, manager.state.value[Access.PreciseLocation])
        location.state = AccessState.Missing
        manager.refresh()
        assertEquals(2, restarts)
    }

    @Test
    fun accessesThatSourcesIgnoreOnlyUpdateTheState() {
        overlay.state = AccessState.Granted
        manager.refresh()
        assertEquals(0, restarts)
        assertEquals(AccessState.Granted, manager.state.value[Access.Overlay])
    }

    @Test
    fun anEnvironmentChangeCountsAsAnAccessChange() {
        overlay.environment = "location off"
        manager.refresh()
        assertEquals(1, restarts)
        manager.refresh()
        assertEquals(1, restarts)
    }

    @Test
    fun settleReturnsTheSettledGrantAndPublishesIt() = runTest {
        location.settled = AccessState.Granted
        assertEquals(AccessState.Granted, manager.settle(Access.PreciseLocation))
        assertEquals(AccessState.Granted, manager.state.value[Access.PreciseLocation])
        assertEquals(1, restarts)
    }
}
