package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ParentSettings(
    val requireParentGate: Boolean = true
)

/**
 * Per-device parent preference store (SharedPreferences + StateFlow), allowing families to keep
 * the Parent Gate enabled on shared tablets while optionally disabling it on parent-only phones.
 */
object ParentSettingsStore {
    private const val PREFS_NAME = "rootines_parent_prefs"
    private const val KEY_REQUIRE_PARENT_GATE = "require_parent_gate"

    private val lock = Any()

    @Volatile
    private var initialized = false
    private val stateFlow = MutableStateFlow(ParentSettings())

    private fun ensureLoaded(context: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            stateFlow.value = ParentSettings(
                requireParentGate = prefs.getBoolean(KEY_REQUIRE_PARENT_GATE, true)
            )
            initialized = true
        }
    }

    fun observe(context: Context): StateFlow<ParentSettings> {
        ensureLoaded(context)
        return stateFlow.asStateFlow()
    }

    fun current(context: Context): ParentSettings {
        ensureLoaded(context)
        return stateFlow.value
    }

    fun setRequireParentGate(context: Context, enabled: Boolean) {
        ensureLoaded(context)
        synchronized(lock) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putBoolean(KEY_REQUIRE_PARENT_GATE, enabled).apply()
            stateFlow.value = ParentSettings(requireParentGate = enabled)
        }
    }

    internal fun reloadFromDiskForTest(context: Context) {
        synchronized(lock) {
            initialized = false
            ensureLoaded(context)
        }
    }

    internal fun resetForTest(context: Context) {
        synchronized(lock) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().clear().commit()
            stateFlow.value = ParentSettings()
            initialized = false
        }
    }
}
