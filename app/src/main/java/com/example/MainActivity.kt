package com.example

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.audio.ChimeAudioEngine
import com.example.auth.AuthScreen
import com.example.auth.signOut
import com.example.data.ChildProfile
import com.example.data.LocalRoutineRepository
import com.example.data.ParentSettingsStore
import com.example.data.RoutineStore
import com.example.data.RoutineStoreProvider
import com.example.data.SyncDiagnosticsLogger
import com.example.data.SyncLogCategory
import com.example.timer.NotificationSettingsStore
import com.example.timer.RoutineNotificationHelper
import com.example.timer.RoutineReminderScheduler
import com.example.ui.ActiveTimerScreen
import com.example.ui.ChildProfileSheetContent
import com.example.ui.DrawingSpaceScreen
import com.example.ui.NotificationSettingsSheetContent
import com.example.ui.ParentsCornerScreen
import com.example.ui.RoutineEditorScreen
import com.example.ui.RoutineHomeScreen
import com.example.ui.SyncAndBackupSheetContent
import com.example.ui.SyncDiagnosticsSheetContent
import com.example.ui.theme.RootinesTheme
import com.example.viewmodel.RoutineEditorViewModel
import com.example.viewmodel.RoutineListViewModel
import com.example.viewmodel.TimerViewModel
import com.example.viewmodel.UiState
import androidx.lifecycle.lifecycleScope
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

const val ROUTE_HOME = "home"
const val ROUTE_TIMER = "timer"
const val ROUTE_EDITOR = "editor"
const val ROUTE_DRAWINGS = "drawings"
const val ROUTE_PARENTS = "parents"

private const val PREFS_NAME = "rootines_prefs"
private const val KEY_LOCAL_ONLY = "use_local_only"
private const val KEY_DARK_MODE = "dark_mode_pref"
private const val KEY_CHRISTMAS_MODE = "christmas_mode_enabled"

class MainActivity : ComponentActivity() {

    private val openTimerTrigger = MutableStateFlow(0L)
    private val pendingStartRoutineId = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleLaunchIntent(intent)
        lifecycleScope.launch(Dispatchers.IO) {
            SyncDiagnosticsLogger.init(applicationContext)
            RoutineNotificationHelper.ensureChannels(applicationContext)
        }

        val appPrefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val initialDarkOverride: Boolean? = when (appPrefs.getString(KEY_DARK_MODE, "system")) {
            "dark" -> true
            "light" -> false
            else -> null
        }
        val initialChristmas = appPrefs.getBoolean(KEY_CHRISTMAS_MODE, false)
        ChimeAudioEngine.isChristmasMode = initialChristmas

        setContent {
            val systemDark = isSystemInDarkTheme()
            var darkOverride by rememberSaveable { mutableStateOf(initialDarkOverride) }
            var isChristmasTheme by rememberSaveable { mutableStateOf(initialChristmas) }
            val effectiveDark = darkOverride ?: systemDark
            val openTimerSignal by openTimerTrigger.collectAsStateWithLifecycle()
            val startRoutineIdSignal by pendingStartRoutineId.collectAsStateWithLifecycle()
            val previewChimeEngine = remember { ChimeAudioEngine() }
            DisposableEffect(previewChimeEngine) {
                onDispose { previewChimeEngine.release() }
            }

            LaunchedEffect(isChristmasTheme) {
                ChimeAudioEngine.isChristmasMode = isChristmasTheme
            }

            RootinesTheme(
                darkTheme = effectiveDark,
                christmasTheme = isChristmasTheme
            ) {
                RootinesAppContent(
                    isDarkTheme = effectiveDark,
                    isChristmasTheme = isChristmasTheme,
                    openTimerSignal = openTimerSignal,
                    startRoutineIdSignal = startRoutineIdSignal,
                    onConsumeStartRoutineId = { pendingStartRoutineId.value = null },
                    onToggleTheme = {
                        val nextDark = !effectiveDark
                        darkOverride = nextDark
                        appPrefs.edit().putString(KEY_DARK_MODE, if (nextDark) "dark" else "light").apply()
                    },
                    onToggleChristmasTheme = {
                        val nextChristmas = !isChristmasTheme
                        isChristmasTheme = nextChristmas
                        ChimeAudioEngine.isChristmasMode = nextChristmas
                        appPrefs.edit().putBoolean(KEY_CHRISTMAS_MODE, nextChristmas).apply()
                        if (nextChristmas) {
                            previewChimeEngine.playSleighBellPreview()
                        }
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(RoutineNotificationHelper.EXTRA_OPEN_ACTIVE_TIMER, false) == true) {
            intent.removeExtra(RoutineNotificationHelper.EXTRA_OPEN_ACTIVE_TIMER)
            openTimerTrigger.value = System.currentTimeMillis()
        }
        val startRoutineId = intent?.getStringExtra(RoutineNotificationHelper.EXTRA_START_ROUTINE_ID)
        if (!startRoutineId.isNullOrBlank()) {
            intent.removeExtra(RoutineNotificationHelper.EXTRA_START_ROUTINE_ID)
            pendingStartRoutineId.value = startRoutineId
        }
    }
}

@Composable
private fun RootinesAppContent(
    isDarkTheme: Boolean,
    isChristmasTheme: Boolean,
    openTimerSignal: Long,
    startRoutineIdSignal: String?,
    onConsumeStartRoutineId: () -> Unit,
    onToggleTheme: () -> Unit,
    onToggleChristmasTheme: () -> Unit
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
            val nextUser = auth.currentUser
            currentUser = nextUser
            if (nextUser != null) {
                useLocalOnly = false
                prefs.edit().putBoolean(KEY_LOCAL_ONLY, false).apply()
                SyncDiagnosticsLogger.info(
                    category = SyncLogCategory.AUTH,
                    action = "auth_state_signed_in",
                    message = "Auth state -> signed in (uid=${SyncDiagnosticsLogger.shortUid(nextUser.uid)}, account=${SyncDiagnosticsLogger.maskEmail(nextUser.email)})"
                )
            } else {
                SyncDiagnosticsLogger.info(
                    category = SyncLogCategory.AUTH,
                    action = "auth_state_signed_out",
                    message = "Auth state -> signed out (localOnly=$useLocalOnly)"
                )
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
            val caregiverName = user.displayName?.takeIf { it.isNotBlank() }
                ?: user.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                ?: "Parent"
            key("cloud_$uid") {
                RootinesWorkspace(
                    isCloudMode = true,
                    sessionKey = "cloud_$uid",
                    currentUserId = uid,
                    userEmail = user.email,
                    userDisplayName = caregiverName,
                    isDarkTheme = isDarkTheme,
                    isChristmasTheme = isChristmasTheme,
                    openTimerSignal = openTimerSignal,
                    startRoutineIdSignal = startRoutineIdSignal,
                    onConsumeStartRoutineId = onConsumeStartRoutineId,
                    onToggleTheme = onToggleTheme,
                    onToggleChristmasTheme = onToggleChristmasTheme,
                    onSignedInFromLocal = { currentUser = Firebase.auth.currentUser },
                    onSignedOutComplete = {
                        RoutineStoreProvider.clear()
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
                    userDisplayName = "Parent",
                    isDarkTheme = isDarkTheme,
                    isChristmasTheme = isChristmasTheme,
                    openTimerSignal = openTimerSignal,
                    startRoutineIdSignal = startRoutineIdSignal,
                    onConsumeStartRoutineId = onConsumeStartRoutineId,
                    onToggleTheme = onToggleTheme,
                    onToggleChristmasTheme = onToggleChristmasTheme,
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
    userDisplayName: String,
    isDarkTheme: Boolean,
    isChristmasTheme: Boolean,
    openTimerSignal: Long,
    startRoutineIdSignal: String?,
    onConsumeStartRoutineId: () -> Unit,
    onToggleTheme: () -> Unit,
    onToggleChristmasTheme: () -> Unit,
    onSignedInFromLocal: () -> Unit,
    onSignedOutComplete: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { lazy { CredentialManager.create(context) } }
    val navController = rememberNavController()

    // Process-scoped shared RoutineStore so ViewModels, configuration changes,
    // and background notification handlers share one consistent store & sync tracker.
    val store: RoutineStore = remember(sessionKey) {
        RoutineStoreProvider.getOrCreate(
            context = context.applicationContext,
            isCloudMode = isCloudMode,
            sessionKey = sessionKey
        )
    }

    val listViewModel: RoutineListViewModel = viewModel(
        key = "list_$sessionKey",
        factory = viewModelFactory {
            initializer {
                checkNotNull(this[APPLICATION_KEY])
                RoutineListViewModel(store, currentUserId, userDisplayName)
            }
        }
    )

    val timerViewModel: TimerViewModel = viewModel(
        key = "timer_$sessionKey",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                TimerViewModel(app, store, currentUserId, isCloudMode, userDisplayName)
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

    val lifecycleOwner = LocalLifecycleOwner.current
    var hasNotificationPermission by remember {
        mutableStateOf(RoutineNotificationHelper.canPostNotifications(context))
    }
    var canScheduleExactAlarms by remember {
        mutableStateOf(RoutineReminderScheduler.canScheduleExactAlarms(context))
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationPermission = RoutineNotificationHelper.canPostNotifications(context)
                canScheduleExactAlarms = RoutineReminderScheduler.canScheduleExactAlarms(context)
                timerViewModel.onAppResumed()
            } else if (event == Lifecycle.Event.ON_PAUSE) {
                timerViewModel.onAppBackgrounded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = RoutineNotificationHelper.canPostNotifications(context)
        if (granted) {
            timerViewModel.refreshNotificationAfterPermissionGrant()
        }
    }

    fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasPerm = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasPerm) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun openSystemNotificationSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
        }
        runCatching { context.startActivity(intent) }
    }

    fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
            runCatching { context.startActivity(intent) }
        }
    }

    // Automatically restore an active routine across app kills or phone restarts off the main thread
    LaunchedEffect(sessionKey) {
        val restored = timerViewModel.restoreSessionIfAvailableAsync()
        if (restored && navController.currentDestination?.route != ROUTE_TIMER) {
            navController.navigate(ROUTE_TIMER) {
                launchSingleTop = true
            }
        }
    }

    // Open active timer screen whenever user taps the ongoing live notification
    LaunchedEffect(openTimerSignal) {
        if (openTimerSignal > 0L) {
            val active = timerViewModel.restoreSessionIfAvailableAsync()
            if (active && navController.currentDestination?.route != ROUTE_TIMER) {
                navController.navigate(ROUTE_TIMER) {
                    launchSingleTop = true
                }
            }
        }
    }

    val routinesState by listViewModel.routinesState.collectAsStateWithLifecycle()
    val children by listViewModel.children.collectAsStateWithLifecycle()
    val selectedChild by listViewModel.selectedChild.collectAsStateWithLifecycle()
    val household by listViewModel.household.collectAsStateWithLifecycle()
    val liveSyncEnabled by listViewModel.liveSyncEnabled.collectAsStateWithLifecycle()
    val isHouseholdBusy by listViewModel.isHouseholdBusy.collectAsStateWithLifecycle()
    val customIcons by listViewModel.customIcons.collectAsStateWithLifecycle()
    val customIconsByKey by listViewModel.customIconsByKey.collectAsStateWithLifecycle()
    val customIconUsageCounts by listViewModel.customIconUsageCounts.collectAsStateWithLifecycle()
    val notificationSettings by remember(context) {
        NotificationSettingsStore.observe(context.applicationContext)
    }.collectAsStateWithLifecycle()
    val parentSettings by remember(context) {
        ParentSettingsStore.observe(context.applicationContext)
    }.collectAsStateWithLifecycle()
    val treeState by listViewModel.treeGrowthState.collectAsStateWithLifecycle()
    val syncStatus by listViewModel.syncStatus.collectAsStateWithLifecycle()
    val isManualSyncing by listViewModel.isManualSyncing.collectAsStateWithLifecycle()
    val diagnosticLogs by listViewModel.diagnosticLogs.collectAsStateWithLifecycle()
    val syncCheckReport by listViewModel.syncCheckReport.collectAsStateWithLifecycle()
    val isRunningSyncCheck by listViewModel.isRunningSyncCheck.collectAsStateWithLifecycle()
    val actionMessage by listViewModel.actionMessage.collectAsStateWithLifecycle()
    val timerState by timerViewModel.uiState.collectAsStateWithLifecycle()
    val allTimerSessions by timerViewModel.allSessions.collectAsStateWithLifecycle()
    val editorState by editorViewModel.state.collectAsStateWithLifecycle()

    // Keep AlarmManager start-time reminders synced whenever routines or notification settings change
    LaunchedEffect(routinesState, notificationSettings) {
        val list = (routinesState as? UiState.Success)?.data ?: return@LaunchedEffect
        RoutineReminderScheduler.syncAll(context.applicationContext, list)
    }

    // Launch routine immediately when user taps "Start Now" on a Start-Time Reminder notification
    LaunchedEffect(startRoutineIdSignal, routinesState) {
        val targetId = startRoutineIdSignal ?: return@LaunchedEffect
        val list = (routinesState as? UiState.Success)?.data ?: return@LaunchedEffect
        val routine = list.firstOrNull { it.id == targetId } ?: return@LaunchedEffect
        onConsumeStartRoutineId()
        val deadlineMillis = if (routine.targetTimeEnabled && (routine.oneTime || routine.isScheduledToday())) {
            val nowMs = System.currentTimeMillis()
            val scheduled = com.example.domain.TreeGrowthEngine.computeTargetEpochMillis(
                targetHour = routine.targetHour,
                targetMinute = routine.targetMinute,
                nowMillis = nowMs
            )
            val diff = scheduled - nowMs
            if (diff in 60_000L..(6 * 3600_000L)) scheduled else null
        } else {
            null
        }
        val activeChild = selectedChild ?: ChildProfile.defaultChild()
        timerViewModel.startRoutine(
            routine = routine,
            effectiveTargetEpochMillis = deadlineMillis,
            currentTotalOnTime = treeState.totalOnTimeCompletions,
            currentTotalCompletions = treeState.totalCompletions,
            child = activeChild
        )
        navController.navigate(ROUTE_TIMER) {
            launchSingleTop = true
        }
    }

    NavHost(
        navController = navController,
        startDestination = ROUTE_HOME
    ) {
        composable(ROUTE_HOME) {
            RoutineHomeScreen(
                routinesState = routinesState,
                treeState = treeState,
                children = children,
                selectedChild = selectedChild,
                household = household,
                liveSyncEnabled = liveSyncEnabled,
                isHouseholdBusy = isHouseholdBusy,
                currentUserId = currentUserId,
                customIconsByKey = customIconsByKey,
                isCloudMode = isCloudMode,
                syncStatus = syncStatus,
                isManualSyncing = isManualSyncing,
                diagnosticLogs = diagnosticLogs,
                syncCheckReport = syncCheckReport,
                isRunningSyncCheck = isRunningSyncCheck,
                activeTimerState = timerState,
                activeSessions = allTimerSessions,
                userEmail = userEmail,
                isDarkTheme = isDarkTheme,
                isChristmasTheme = isChristmasTheme,
                notificationSettings = notificationSettings,
                hasNotificationPermission = hasNotificationPermission,
                canScheduleExactAlarms = canScheduleExactAlarms,
                actionMessage = actionMessage,
                onClearMessage = listViewModel::clearMessage,
                onShowMessage = listViewModel::showMessage,
                onToggleTheme = onToggleTheme,
                onToggleChristmasTheme = onToggleChristmasTheme,
                onUpdateNotificationSettings = { transform ->
                    NotificationSettingsStore.update(context.applicationContext, transform)
                    timerViewModel.onNotificationSettingsChanged()
                    RoutineReminderScheduler.rescheduleFromPersisted(context.applicationContext)
                },
                onRequestNotificationPermission = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        openSystemNotificationSettings()
                    }
                },
                onOpenExactAlarmSettings = ::openExactAlarmSettings,
                onOpenSystemNotificationSettings = ::openSystemNotificationSettings,
                onOpenDrawingSpace = {
                    navController.navigate(ROUTE_DRAWINGS) {
                        launchSingleTop = true
                    }
                },
                requireParentGate = parentSettings.requireParentGate,
                onOpenParentsCorner = {
                    navController.navigate(ROUTE_PARENTS) {
                        launchSingleTop = true
                    }
                },
                onSyncNow = listViewModel::syncNow,
                onRunSyncCheck = listViewModel::runSyncCheck,
                onRestartSyncListeners = listViewModel::restartSyncListeners,
                onClearDiagnosticLogs = listViewModel::clearDiagnosticLogs,
                onToggleLiveSync = listViewModel::toggleLiveSync,
                onUpdateHouseholdName = listViewModel::updateHouseholdName,
                onRegenerateJoinCode = listViewModel::regenerateJoinCode,
                onJoinHouseholdByCode = { code, onJoined ->
                    listViewModel.joinHouseholdByCode(code, onJoined)
                },
                onLeaveHousehold = listViewModel::leaveHousehold,
                onSelectChild = listViewModel::selectChild,
                onCreateChild = listViewModel::createChild,
                onUpdateChild = listViewModel::updateChild,
                onDeleteChild = listViewModel::deleteChild,
                onResumeActiveRoutine = {
                    if (timerState.routine != null && !timerState.isFinished) {
                        navController.navigate(ROUTE_TIMER) {
                            launchSingleTop = true
                        }
                    }
                },
                onFocusActiveChild = { childId ->
                    timerViewModel.focusChild(childId)
                    navController.navigate(ROUTE_TIMER) {
                        launchSingleTop = true
                    }
                },
                onExportBackupJson = listViewModel::exportBackupJson,
                onImportBackupJson = listViewModel::importBackupJson,
                onExportCustomIconsJson = listViewModel::exportCustomIconsJson,
                onImportCustomIconsJson = listViewModel::importCustomIconsJson,
                onSignedInFromLocal = onSignedInFromLocal,
                onSignOut = {
                    // Stop all running child timers and detach Firestore listeners BEFORE FirebaseAuth signs out
                    // so active snapshot listeners don't emit spurious PERMISSION_DENIED errors.
                    timerViewModel.stopAllRoutines(clearRemoteLiveSession = false)
                    RoutineStoreProvider.clear()
                    signOut(credentialManager.value, scope, onSignOutComplete = onSignedOutComplete)
                },
                onStartRoutine = { routine, effectiveDeadlineMillis ->
                    requestNotificationsIfNeeded()
                    val activeChild = selectedChild ?: ChildProfile.defaultChild()
                    timerViewModel.startRoutine(
                        routine = routine,
                        effectiveTargetEpochMillis = effectiveDeadlineMillis,
                        currentTotalOnTime = treeState.totalOnTimeCompletions,
                        currentTotalCompletions = treeState.totalCompletions,
                        child = activeChild
                    )
                    navController.navigate(ROUTE_TIMER) {
                        launchSingleTop = true
                    }
                },
                onEditRoutine = { routine ->
                    editorViewModel.initEditRoutine(routine)
                    navController.navigate(ROUTE_EDITOR)
                },
                onDuplicateRoutine = listViewModel::duplicateRoutine,
                onMoveRoutine = listViewModel::moveRoutineLocally,
                onCommitRoutineOrder = listViewModel::commitRoutineOrder,
                onCreateRoutine = { nextOrder ->
                    val defaultAssigned = if (children.size > 1 && selectedChild != null) {
                        listOf(selectedChild!!.id)
                    } else {
                        emptyList()
                    }
                    editorViewModel.initNewRoutine(nextOrder, defaultAssigned)
                    navController.navigate(ROUTE_EDITOR)
                },
                onCreateOneTimeTemplate = { template, nextOrder ->
                    val defaultAssigned = if (children.size > 1 && selectedChild != null) {
                        listOf(selectedChild!!.id)
                    } else {
                        emptyList()
                    }
                    editorViewModel.initOneTimeTemplate(template, nextOrder, defaultAssigned)
                    navController.navigate(ROUTE_EDITOR)
                }
            )
        }

        composable(ROUTE_TIMER) {
            ActiveTimerScreen(
                state = timerState,
                allSessions = allTimerSessions,
                customIcons = customIcons,
                customIconsByKey = customIconsByKey,
                onSwitchActiveChild = timerViewModel::focusChild,
                onMinimizeToHome = {
                    navController.popBackStack(ROUTE_HOME, inclusive = false)
                },
                onMarkStepDone = timerViewModel::markStepDone,
                onSwitchToSegment = timerViewModel::switchToSegment,
                onMarkSegmentDoneEarly = timerViewModel::markSegmentDoneEarly,
                onUndoCompletedSegment = timerViewModel::undoCompletedSegment,
                onToggleSkipSegment = timerViewModel::toggleSkipSegment,
                onAddLiveSegment = timerViewModel::addLiveSegment,
                onReorderLiveSegment = timerViewModel::reorderLiveSegment,
                onAdjustSegmentDuration = timerViewModel::adjustSegmentDuration,
                onSetSaveChangesChecked = timerViewModel::setSaveChangesChecked,
                onSetParentAwardedStarOnCompletion = timerViewModel::setParentAwardedStarOnCompletion,
                onPreviewChime = timerViewModel::previewChime,
                onTogglePause = timerViewModel::togglePause,
                onAddOneMinute = timerViewModel::addOneMinute,
                onPreviousStep = timerViewModel::goToPreviousStep,
                onToggleMute = timerViewModel::toggleMute,
                onUpdateSegmentAppearance = timerViewModel::updateSegmentAppearance,
                onSaveCustomIcon = listViewModel::saveCustomIcon,
                onUpdateCustomIcon = listViewModel::updateCustomIcon,
                onDeleteCustomIcon = listViewModel::deleteCustomIcon,
                onImportCustomIconsJson = listViewModel::importCustomIconsJson,
                onKeepOneTimeAsDaily = timerViewModel::keepOneTimeAsDaily,
                onExitRoutine = {
                    timerViewModel.exitRoutine()
                    if (timerViewModel.uiState.value.routine == null) {
                        navController.popBackStack(ROUTE_HOME, inclusive = false)
                    }
                }
            )
        }

        composable(ROUTE_EDITOR) {
            val editingId = editorState.editingRoutineId
            RoutineEditorScreen(
                state = editorState,
                children = children,
                customIcons = customIcons,
                customIconsByKey = customIconsByKey,
                defaultReminderLeadMinutes = notificationSettings.defaultReminderLeadMinutes,
                onBack = { navController.popBackStack() },
                onTitleChange = editorViewModel::updateTitle,
                onIconChange = editorViewModel::updateIconKey,
                onThemeChange = editorViewModel::updateThemeKey,
                onToggleAssignedChild = { cid ->
                    editorViewModel.toggleAssignedChild(cid, children.map { it.id })
                },
                onSelectAllChildren = editorViewModel::selectAllChildren,
                onOneTimeChange = editorViewModel::updateOneTime,
                onTargetTimeEnabledChange = editorViewModel::updateTargetTimeEnabled,
                onTargetTimeChange = editorViewModel::updateTargetTime,
                onToggleTargetDay = editorViewModel::toggleTargetDay,
                onSetTargetDaysPreset = editorViewModel::setTargetDaysPreset,
                onStartReminderEnabledChange = editorViewModel::updateStartReminderEnabled,
                onStartReminderMinutesBeforeChange = editorViewModel::updateStartReminderMinutesBefore,
                onMoveSegment = editorViewModel::moveSegment,
                onDuplicateSegment = editorViewModel::duplicateSegment,
                onDeleteSegment = editorViewModel::deleteSegment,
                onUpsertSegment = editorViewModel::upsertSegment,
                onSaveCustomIcon = listViewModel::saveCustomIcon,
                onUpdateCustomIcon = listViewModel::updateCustomIcon,
                onDeleteCustomIcon = listViewModel::deleteCustomIcon,
                onImportCustomIconsJson = listViewModel::importCustomIconsJson,
                onPreviewChime = editorViewModel::previewChime,
                onSave = {
                    editorViewModel.saveRoutine {
                        navController.popBackStack(ROUTE_HOME, inclusive = false)
                    }
                },
                onStartOneTimeNow = {
                    editorViewModel.saveAndStartOneTime { oneTimeRoutine ->
                        requestNotificationsIfNeeded()
                        val deadlineMillis = if (oneTimeRoutine.targetTimeEnabled) {
                            val nowMs = System.currentTimeMillis()
                            val targetMs = com.example.domain.TreeGrowthEngine.computeTargetEpochMillis(
                                targetHour = oneTimeRoutine.targetHour,
                                targetMinute = oneTimeRoutine.targetMinute,
                                nowMillis = nowMs
                            )
                            val diff = targetMs - nowMs
                            if (diff in 60_000L..(6 * 3600_000L)) targetMs else null
                        } else {
                            null
                        }
                        val activeChild = selectedChild ?: ChildProfile.defaultChild()
                        timerViewModel.startRoutine(
                            routine = oneTimeRoutine,
                            effectiveTargetEpochMillis = deadlineMillis,
                            currentTotalOnTime = treeState.totalOnTimeCompletions,
                            currentTotalCompletions = treeState.totalCompletions,
                            child = activeChild
                        )
                        navController.navigate(ROUTE_TIMER) {
                            popUpTo(ROUTE_HOME) { inclusive = false }
                            launchSingleTop = true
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

        composable(ROUTE_DRAWINGS) {
            DrawingSpaceScreen(
                customIcons = customIcons,
                usageCountsByIconKey = customIconUsageCounts,
                onBack = { navController.popBackStack() },
                onCreateCustomIcon = listViewModel::saveCustomIcon,
                onUpdateCustomIcon = listViewModel::updateCustomIcon,
                onDuplicateCustomIcon = listViewModel::duplicateCustomIcon,
                onDeleteCustomIcon = listViewModel::deleteCustomIcon,
                onImportCustomIconsJson = listViewModel::importCustomIconsJson,
                onExportCustomIconsJson = listViewModel::exportCustomIconsJson,
                onShowMessage = listViewModel::showMessage
            )
        }

        composable(ROUTE_PARENTS) {
            com.example.ui.ParentsCornerRouteHost(
                children = children,
                selectedChildId = selectedChild?.id,
                routines = (routinesState as? UiState.Success)?.data ?: emptyList(),
                customIconsByKey = customIconsByKey,
                household = household,
                liveSyncEnabled = liveSyncEnabled,
                isHouseholdBusy = isHouseholdBusy,
                currentUserId = currentUserId,
                isCloudMode = isCloudMode,
                syncStatus = syncStatus,
                isManualSyncing = isManualSyncing,
                diagnosticLogs = diagnosticLogs,
                syncCheckReport = syncCheckReport,
                isRunningSyncCheck = isRunningSyncCheck,
                userEmail = userEmail,
                notificationSettings = notificationSettings,
                hasNotificationPermission = hasNotificationPermission,
                canScheduleExactAlarms = canScheduleExactAlarms,
                requireParentGate = parentSettings.requireParentGate,
                actionMessage = actionMessage,
                onClearMessage = listViewModel::clearMessage,
                onShowMessage = listViewModel::showMessage,
                onBack = { navController.popBackStack() },
                onSaveStarAdjustment = listViewModel::adjustChildStars,
                onToggleRequireParentGate = { enabled ->
                    ParentSettingsStore.setRequireParentGate(context.applicationContext, enabled)
                },
                onCreateChild = listViewModel::createChild,
                onUpdateChild = listViewModel::updateChild,
                onDeleteChild = listViewModel::deleteChild,
                onUpdateNotificationSettings = { transform ->
                    NotificationSettingsStore.update(context.applicationContext, transform)
                    timerViewModel.onNotificationSettingsChanged()
                    RoutineReminderScheduler.rescheduleFromPersisted(context.applicationContext)
                },
                onRequestNotificationPermission = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        openSystemNotificationSettings()
                    }
                },
                onOpenExactAlarmSettings = ::openExactAlarmSettings,
                onOpenSystemNotificationSettings = ::openSystemNotificationSettings,
                onSyncNow = listViewModel::syncNow,
                onRunSyncCheck = listViewModel::runSyncCheck,
                onRestartSyncListeners = listViewModel::restartSyncListeners,
                onClearDiagnosticLogs = listViewModel::clearDiagnosticLogs,
                onToggleLiveSync = listViewModel::toggleLiveSync,
                onUpdateHouseholdName = listViewModel::updateHouseholdName,
                onRegenerateJoinCode = listViewModel::regenerateJoinCode,
                onJoinHouseholdByCode = { code, onJoined ->
                    listViewModel.joinHouseholdByCode(code, onJoined)
                },
                onLeaveHousehold = listViewModel::leaveHousehold,
                onExportBackupJson = listViewModel::exportBackupJson,
                onImportBackupJson = listViewModel::importBackupJson,
                onExportCustomIconsJson = listViewModel::exportCustomIconsJson,
                onImportCustomIconsJson = listViewModel::importCustomIconsJson,
                onOpenDrawingSpace = {
                    navController.navigate(ROUTE_DRAWINGS) {
                        launchSingleTop = true
                    }
                },
                onSignedInFromLocal = onSignedInFromLocal,
                onSignOut = {
                    timerViewModel.stopAllRoutines(clearRemoteLiveSession = false)
                    RoutineStoreProvider.clear()
                    signOut(credentialManager.value, scope, onSignOutComplete = onSignedOutComplete)
                }
            )
        }
    }
}
