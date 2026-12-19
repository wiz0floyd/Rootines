package com.example

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.ParentSettingsStore
import com.example.data.RoutineStoreProvider
import com.example.timer.ActiveTimerSessionStore
import com.example.timer.RoutineTimerService
import com.example.ui.theme.AppTapDebouncer
import org.junit.rules.ExternalResource
import java.io.File

/**
 * Resets on-device Rootines state before and after each instrumented UI test so every test
 * runs against a deterministic clean slate without revoking runtime permissions.
 */
class RootinesTestStateRule : ExternalResource() {

    override fun before() {
        resetAppState()
    }

    override fun after() {
        resetAppState()
    }

    companion object {
        private val PREFS_TO_CLEAR = listOf(
            "rootines_prefs",
            "rootines_parent_prefs",
            "rootines_notification_prefs"
        )

        private val LOCAL_DATA_FILES = listOf(
            "rootines_local_data.json",
            "rootines_local_data.json.tmp"
        )

        fun resetAppState() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
            runCatching { context.stopService(Intent(context, RoutineTimerService::class.java)) }
            AppTapDebouncer.reset()
            RoutineStoreProvider.clear()
            ActiveTimerSessionStore(context).clear()

            PREFS_TO_CLEAR.forEach { name ->
                context.getSharedPreferences(name, Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .commit()
            }
            ParentSettingsStore.setRequireParentGate(context, true)

            LOCAL_DATA_FILES.forEach { fileName ->
                val file = File(context.filesDir, fileName)
                if (file.exists()) {
                    file.delete()
                }
            }
        }
    }
}

/**
 * Resets the toddler tap-debounce cooldown right before performing an automated test click
 * so rapid sequential test steps are never swallowed.
 */
fun SemanticsNodeInteraction.performTestClick(): SemanticsNodeInteraction {
    AppTapDebouncer.reset()
    return performClick()
}
