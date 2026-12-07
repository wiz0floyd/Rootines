package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Process-scoped cache for RoutineStore instances keyed by sessionKey ("cloud_<uid>" or "local_only").
 * Ensures MainActivity, ViewModels, and background notification/boot handlers always share the exact
 * same RoutineRepository / LocalRoutineRepository instance (including sync status and listeners)
 * across screen rotations and background execution.
 */
object RoutineStoreProvider {
    private val lock = Any()
    private var cachedSessionKey: String? = null
    private var cachedStore: RoutineStore? = null

    fun getOrCreate(
        context: Context,
        isCloudMode: Boolean,
        sessionKey: String
    ): RoutineStore = synchronized(lock) {
        val existing = cachedStore
        if (existing != null && cachedSessionKey == sessionKey) {
            return existing
        }
        (existing as? RoutineRepository)?.release()
        val appContext = context.applicationContext
        val created: RoutineStore = if (isCloudMode) {
            val dbId = appContext.getString(R.string.firestore_database_id)
            RoutineRepository(
                dbLazy = lazy { FirebaseFirestore.getInstance(dbId) },
                appContext = appContext
            )
        } else {
            LocalRoutineRepository(appContext)
        }
        cachedSessionKey = sessionKey
        cachedStore = created
        created
    }

    fun clear() = synchronized(lock) {
        (cachedStore as? RoutineRepository)?.release()
        cachedSessionKey = null
        cachedStore = null
    }
}
