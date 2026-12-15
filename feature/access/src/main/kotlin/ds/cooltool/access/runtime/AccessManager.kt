package ds.cooltool.access.runtime

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import ds.cooltool.access.Access
import ds.cooltool.access.AccessState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The app-wide view of every [Access]: one state map, refreshed whenever an activity resumes and
 * after every request. When an access that sources depend on changes, [onSourcesAffected] runs
 * (the app restarts them), so no activity needs to know which sensor uses which access.
 */
class AccessManager(
    context: Context,
    private val handlers: List<AccessHandler>,
    private val onSourcesAffected: () -> Unit,
) {
    private val app = context.applicationContext
    private val byAccess = handlers.associateBy { it.access }
    private var environment = readEnvironment()
    private val mutable = MutableStateFlow(read())

    val state: StateFlow<Map<Access, AccessState>> = mutable.asStateFlow()

    fun handler(access: Access): AccessHandler = byAccess.getValue(access)
    val all: List<AccessHandler> get() = handlers

    /** Reads every grant again; call from the main thread. */
    fun refresh() {
        val before = mutable.value
        val beforeEnvironment = environment
        val after = read()
        environment = readEnvironment()
        mutable.value = after
        val affected = environment != beforeEnvironment ||
            handlers.any { it.restartsSources && before[it.access] != after[it.access] }
        if (affected) onSourcesAffected()
    }

    /** [access] read after a settings page closed (the handler may wait for a slow grant). */
    suspend fun settle(access: Access): AccessState {
        val settled = byAccess.getValue(access).settle(app)
        refresh()
        return settled
    }

    /** Refreshes on every activity resume; replaces the old per-screen permission signature. */
    fun refreshOnResume(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = refresh()
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private fun read(): Map<Access, AccessState> = handlers.associate { it.access to it.check(app) }
    private fun readEnvironment(): List<Any?> = handlers.map { it.environment(app) }
}
