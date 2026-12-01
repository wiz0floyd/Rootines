package com.example

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.auth.AuthScreen
import com.example.auth.signOut
import com.example.data.LocalRoutineRepository
import com.example.data.RoutineRepository
import com.example.data.RoutineStore
import com.example.ui.ActiveTimerScreen
import com.example.ui.RoutineEditorScreen
import com.example.ui.RoutineHomeScreen
import com.example.ui.theme.RootinesTheme
import com.example.viewmodel.RoutineEditorViewModel
import com.example.viewmodel.RoutineListViewModel
import com.example.viewmodel.TimerViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

const val ROUTE_HOME = "home"
const val ROUTE_TIMER = "timer"
const val ROUTE_EDITOR = "editor"

private const val PREFS_NAME = "rootines_prefs"
private const val KEY_LOCAL_ONLY = "use_local_only"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val systemDark = isSystemInDarkTheme()
            var darkOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
            val effectiveDark = darkOverride ?: systemDark

            RootinesTheme(darkTheme = effectiveDark) {
                RootinesAppContent(
                    isDarkTheme = effectiveDark,
                    onToggleTheme = { darkOverride = !effectiveDark }
                )
            }
        }
    }
}

@Composable
private fun RootinesAppContent(
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var useLocalOnly by remember {
        mutableStateOf(prefs.getBoolean(KEY_LOCAL_ONLY, false))
    }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
            if (auth.currentUser != null) {
                useLocalOnly = false
                prefs.edit().putBoolean(KEY_LOCAL_ONLY, false).apply()
            }
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    val user = currentUser
    when {
        user != null -> {
            val uid = user.uid
            key("cloud_$uid") {
                RootinesWorkspace(
                    isCloudMode = true,
                    sessionKey = "cloud_$uid",
                    currentUserId = uid,
                    userEmail = user.email,
                    isDarkTheme = isDarkTheme,
                    onToggleTheme = onToggleTheme,
                    onSignedInFromLocal = { currentUser = Firebase.auth.currentUser },
                    onSignedOutComplete = {
                        useLocalOnly = false
                        prefs.edit().putBoolean(KEY_LOCAL_ONLY, false).apply()
                    }
                )
            }
        }

        useLocalOnly -> {
            key("local_only") {
                RootinesWorkspace(
                    isCloudMode = false,
                    sessionKey = "local_only",
                    currentUserId = LocalRoutineRepository.LOCAL_USER_ID,
                    userEmail = null,
                    isDarkTheme = isDarkTheme,
                    onToggleTheme = onToggleTheme,
                    onSignedInFromLocal = {
                        useLocalOnly = false
                        prefs.edit().putBoolean(KEY_LOCAL_ONLY, false).apply()
                        currentUser = Firebase.auth.currentUser
                    },
                    onSignedOutComplete = {}
                )
            }
        }

        else -> {
            AuthScreen(
                onAuthSuccess = {
                    useLocalOnly = false
                    prefs.edit().putBoolean(KEY_LOCAL_ONLY, false).apply()
                    currentUser = Firebase.auth.currentUser
                },
                onSkipSignIn = {
                    useLocalOnly = true
                    prefs.edit().putBoolean(KEY_LOCAL_ONLY, true).apply()
                }
            )
        }
    }
}

@Composable
private fun RootinesWorkspace(
    isCloudMode: Boolean,
    sessionKey: String,
    currentUserId: String,
    userEmail: String?,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onSignedInFromLocal: () -> Unit,
    onSignedOutComplete: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val navController = rememberNavController()

    // Keep a single shared RoutineStore per workspace session:
    // - Cloud mode uses named Firestore database (strictly gated behind authenticated Google user)
    // - Local mode uses on-device file-backed LocalRoutineRepository (zero Firestore calls)
    val store: RoutineStore = remember(sessionKey) {
        if (isCloudMode) {
            val db = FirebaseFirestore.getInstance(
                context.applicationContext.getString(R.string.firestore_database_id)
            )
            RoutineRepository(db)
        } else {
            LocalRoutineRepository(context.applicationContext)
        }
    }

    val listViewModel: RoutineListViewModel = viewModel(
        key = "list_$sessionKey",
        factory = viewModelFactory {
            initializer {
                checkNotNull(this[APPLICATION_KEY])
                RoutineListViewModel(store, currentUserId)
            }
        }
    )

    val timerViewModel: TimerViewModel = viewModel(
        key = "timer_$sessionKey",
        factory = viewModelFactory {
            initializer {
                checkNotNull(this[APPLICATION_KEY])
                TimerViewModel(store, currentUserId)
            }
        }
    )

    val editorViewModel: RoutineEditorViewModel = viewModel(
        key = "editor_$sessionKey",
        factory = viewModelFactory {
            initializer {
                checkNotNull(this[APPLICATION_KEY])
                RoutineEditorViewModel(store, currentUserId)
            }
        }
    )

    val routinesState by listViewModel.routinesState.collectAsStateWithLifecycle()
    val customIcons by listViewModel.customIcons.collectAsStateWithLifecycle()
    val customIconsByKey by listViewModel.customIconsByKey.collectAsStateWithLifecycle()
    val treeState by listViewModel.treeGrowthState.collectAsStateWithLifecycle()
    val syncStatus by listViewModel.syncStatus.collectAsStateWithLifecycle()
    val actionMessage by listViewModel.actionMessage.collectAsStateWithLifecycle()
    val timerState by timerViewModel.uiState.collectAsStateWithLifecycle()
    val editorState by editorViewModel.state.collectAsStateWithLifecycle()

    NavHost(
        navController = navController,
        startDestination = ROUTE_HOME
    ) {
        composable(ROUTE_HOME) {
            RoutineHomeScreen(
                routinesState = routinesState,
                treeState = treeState,
                currentUserId = currentUserId,
                customIconsByKey = customIconsByKey,
                isCloudMode = isCloudMode,
                isSyncingInBackground = syncStatus.hasPendingWrites,
                userEmail = userEmail,
                isDarkTheme = isDarkTheme,
                actionMessage = actionMessage,
                onClearMessage = listViewModel::clearMessage,
                onShowMessage = listViewModel::showMessage,
                onToggleTheme = onToggleTheme,
                onExportBackupJson = listViewModel::exportBackupJson,
                onImportBackupJson = listViewModel::importBackupJson,
                onSignedInFromLocal = onSignedInFromLocal,
                onSignOut = {
                    timerViewModel.stopRoutine()
                    signOut(credentialManager, scope, onSignOutComplete = onSignedOutComplete)
                },
                onStartRoutine = { routine, effectiveDeadlineMillis ->
                    timerViewModel.startRoutine(
                        routine = routine,
                        effectiveTargetEpochMillis = effectiveDeadlineMillis,
                        currentTotalOnTime = treeState.totalOnTimeCompletions,
                        currentTotalCompletions = treeState.totalCompletions
                    )
                    navController.navigate(ROUTE_TIMER)
                },
                onEditRoutine = { routine ->
                    editorViewModel.initEditRoutine(routine)
                    navController.navigate(ROUTE_EDITOR)
                },
                onDuplicateRoutine = listViewModel::duplicateRoutine,
                onMoveRoutine = listViewModel::moveRoutineLocally,
                onCommitRoutineOrder = listViewModel::commitRoutineOrder,
                onCreateRoutine = { nextOrder ->
                    editorViewModel.initNewRoutine(nextOrder)
                    navController.navigate(ROUTE_EDITOR)
                },
                onCreateOneTimeTemplate = { template, nextOrder ->
                    editorViewModel.initOneTimeTemplate(template, nextOrder)
                    navController.navigate(ROUTE_EDITOR)
                }
            )
        }

        composable(ROUTE_TIMER) {
            ActiveTimerScreen(
                state = timerState,
                customIcons = customIcons,
                customIconsByKey = customIconsByKey,
                onMarkStepDone = timerViewModel::markStepDone,
                onSwitchToSegment = timerViewModel::switchToSegment,
                onMarkSegmentDoneEarly = timerViewModel::markSegmentDoneEarly,
                onUndoCompletedSegment = timerViewModel::undoCompletedSegment,
                onTogglePause = timerViewModel::togglePause,
                onAddOneMinute = timerViewModel::addOneMinute,
                onPreviousStep = timerViewModel::goToPreviousStep,
                onToggleMute = timerViewModel::toggleMute,
                onUpdateSegmentAppearance = timerViewModel::updateSegmentAppearance,
                onSaveCustomIcon = listViewModel::saveCustomIcon,
                onDeleteCustomIcon = listViewModel::deleteCustomIcon,
                onKeepOneTimeAsDaily = timerViewModel::keepOneTimeAsDaily,
                onExitRoutine = {
                    timerViewModel.exitRoutine()
                    navController.popBackStack(ROUTE_HOME, inclusive = false)
                }
            )
        }

        composable(ROUTE_EDITOR) {
            val editingId = editorState.editingRoutineId
            RoutineEditorScreen(
                state = editorState,
                customIcons = customIcons,
                customIconsByKey = customIconsByKey,
                onBack = { navController.popBackStack() },
                onTitleChange = editorViewModel::updateTitle,
                onThemeChange = editorViewModel::updateThemeKey,
                onOneTimeChange = editorViewModel::updateOneTime,
                onTargetTimeEnabledChange = editorViewModel::updateTargetTimeEnabled,
                onTargetTimeChange = editorViewModel::updateTargetTime,
                onMoveSegment = editorViewModel::moveSegment,
                onDuplicateSegment = editorViewModel::duplicateSegment,
                onDeleteSegment = editorViewModel::deleteSegment,
                onUpsertSegment = editorViewModel::upsertSegment,
                onSaveCustomIcon = listViewModel::saveCustomIcon,
                onDeleteCustomIcon = listViewModel::deleteCustomIcon,
                onPreviewChime = editorViewModel::previewChime,
                onSave = {
                    editorViewModel.saveRoutine {
                        navController.popBackStack(ROUTE_HOME, inclusive = false)
                    }
                },
                onStartOneTimeNow = {
                    editorViewModel.saveAndStartOneTime { oneTimeRoutine ->
                        val deadlineMillis = if (oneTimeRoutine.targetTimeEnabled) {
                            val cal = java.util.Calendar.getInstance().apply {
                                set(java.util.Calendar.HOUR_OF_DAY, oneTimeRoutine.targetHour)
                                set(java.util.Calendar.MINUTE, oneTimeRoutine.targetMinute)
                                set(java.util.Calendar.SECOND, 0)
                                set(java.util.Calendar.MILLISECOND, 0)
                            }
                            val diff = cal.timeInMillis - System.currentTimeMillis()
                            if (diff in 60_000L..(6 * 3600_000L)) cal.timeInMillis else null
                        } else {
                            null
                        }
                        timerViewModel.startRoutine(
                            routine = oneTimeRoutine,
                            effectiveTargetEpochMillis = deadlineMillis,
                            currentTotalOnTime = treeState.totalOnTimeCompletions,
                            currentTotalCompletions = treeState.totalCompletions
                        )
                        navController.navigate(ROUTE_TIMER) {
                            popUpTo(ROUTE_HOME) { inclusive = false }
                        }
                    }
                },
                onDeleteRoutine = if (editingId != null) {
                    {
                        listViewModel.deleteRoutine(editingId)
                        navController.popBackStack(ROUTE_HOME, inclusive = false)
                    }
                } else {
                    null
                }
            )
        }
    }
}
