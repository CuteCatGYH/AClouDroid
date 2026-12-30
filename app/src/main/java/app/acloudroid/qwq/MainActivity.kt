package app.acloudroid.qwq

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.navigationevent.setViewTreeNavigationEventDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.acloudroid.qwq.ui.AppShell
import app.acloudroid.qwq.ui.ExternalNoteLaunchRequest
import app.acloudroid.qwq.ui.auth.AccountInfoDialog
import app.acloudroid.qwq.ui.auth.AuthScreen
import app.acloudroid.qwq.ui.auth.AuthUiState
import app.acloudroid.qwq.ui.auth.AuthViewModel
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppMaterialConfig
import app.acloudroid.qwq.ui.design.LocalHasRootMiuixScaffold
import app.acloudroid.qwq.ui.design.LocalRootBackdrop
import app.acloudroid.qwq.ui.design.appBackdropSource
import app.acloudroid.qwq.ui.design.rememberAppBackdrop
import app.acloudroid.qwq.ui.oobe.OobeContainer
import app.acloudroid.qwq.ui.oobe.OobePolicy
import app.acloudroid.qwq.ui.theme.UiStyle
import app.acloudroid.qwq.feature.photos.ui.PhotosViewModel
import top.yukonga.miuix.kmp.basic.Scaffold as MiuixScaffold

class MainActivity : AppCompatActivity() {

    private val authViewModel: AuthViewModel by viewModels()
    private val photosViewModel: PhotosViewModel by viewModels()
    private val localAlbumsViewModel: app.acloudroid.qwq.feature.local.ui.LocalAlbumsViewModel by viewModels()
    private val driveViewModel: app.acloudroid.qwq.feature.drive.ui.DriveViewModel by viewModels()
    private val notesViewModel: app.acloudroid.qwq.feature.notes.ui.NotesViewModel by viewModels()
    private val remindersViewModel: app.acloudroid.qwq.feature.reminders.ui.RemindersViewModel by viewModels()

    /**
     * Set to true when launched via [Intent.ACTION_APPLICATION_PREFERENCES] from system App Info.
     */
    private val openSettingsRequested = mutableStateOf(false)
    private val externalNoteLaunch = mutableStateOf<ExternalNoteLaunchRequest?>(null)
    private val openRemindersNonce = mutableStateOf(0L)
    private val newReminderNonce = mutableStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // AppCompatActivity (appcompat 1.7.0) overrides setContentView without registering the
        // NavigationEventDispatcherOwner added in activity 1.13+; attach it explicitly so Miuix
        // OverlayDialog / OverlayBottomSheet / OverlayListPopup predictive-back handlers resolve it.
        window.decorView.setViewTreeNavigationEventDispatcherOwner(this)
        handleIncomingIntent(intent)
        val container = (applicationContext as IClouDroidApp).container
        val appSettings = container.appSettings
        val sessionManager = container.sessionManager

        setContent {
            val themeMode by appSettings.themeMode.collectAsStateWithLifecycle()
            val useDynamicColor by appSettings.useDynamicColor.collectAsStateWithLifecycle()
            val colorPalette by appSettings.colorPalette.collectAsStateWithLifecycle()
            val customThemeColor by appSettings.customThemeColor.collectAsStateWithLifecycle()
            val customThemeColorPreview by appSettings.customThemeColorPreview.collectAsStateWithLifecycle()
            val uiStyle by appSettings.uiStyle.collectAsStateWithLifecycle()
            val seenGuideVersions by appSettings.seenGuideVersions.collectAsStateWithLifecycle()
            val effectiveDynamicColor = if (customThemeColorPreview != null) false else useDynamicColor
            val effectiveColorPalette = if (customThemeColorPreview != null) {
                app.acloudroid.qwq.ui.theme.AppColorPalette.CUSTOM
            } else {
                colorPalette
            }
            val effectiveCustomSeedArgb = customThemeColorPreview ?: customThemeColor
            val miuixBlurEnabled by appSettings.miuixBlurEnabled.collectAsStateWithLifecycle()
            val miuixFloatingNavBar by appSettings.miuixFloatingNavBar.collectAsStateWithLifecycle()
            val miuixTiltHighlight by appSettings.miuixTiltHighlight.collectAsStateWithLifecycle()
            val materialConfig = remember(miuixBlurEnabled, miuixFloatingNavBar, miuixTiltHighlight) {
                AppMaterialConfig(
                    blurEnabled = miuixBlurEnabled,
                    floatingNavBar = miuixFloatingNavBar,
                    tiltHighlight = miuixTiltHighlight
                )
            }

            // Hoist Settings & Guide navigation state above IClouDroidTheme so switching design
            // languages live (or changing locale) keeps the user on the exact same screen/step
            // without any movableContentOf tricks (ISS-091).
            var settingsOpen by rememberSaveable { mutableStateOf(false) }
            var oobeReplayOpen by rememberSaveable { mutableStateOf(false) }
            var oobeStepIndex by rememberSaveable { mutableIntStateOf(0) }
            val activeGuideFlow = remember(seenGuideVersions, oobeReplayOpen) {
                OobePolicy.resolveActiveFlow(
                    seenVersions = seenGuideVersions,
                    replayRequested = oobeReplayOpen
                )
            }

            LaunchedEffect(openSettingsRequested.value) {
                if (openSettingsRequested.value) {
                    settingsOpen = true
                    openSettingsRequested.value = false
                }
            }

            app.acloudroid.qwq.ui.theme.IClouDroidTheme(
                themeMode = themeMode,
                dynamicColor = effectiveDynamicColor,
                colorPalette = effectiveColorPalette,
                customSeedArgb = effectiveCustomSeedArgb,
                uiStyle = uiStyle,
                materialConfig = materialConfig
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val authState by authViewModel.uiState.collectAsStateWithLifecycle()
                    var showAccountDialog by remember { mutableStateOf(false) }
                    var showDemoConfirmDialog by rememberSaveable { mutableStateOf(false) }
                    var demoConfirmFromOobe by rememberSaveable { mutableStateOf(false) }

                    val renderRootContent: @Composable (Modifier) -> Unit = { rootModifier ->
                        when (val state = authState) {
                            // P2-013: 'else -> AuthScreen' used to swallow this transient state and
                            // speculatively build the login WebView. Route it out explicitly so the
                            // only thing on screen during restoration is a spinner.
                            is AuthUiState.Checking -> {
                                Box(
                                    modifier = rootModifier,
                                    contentAlignment = Alignment.Center
                                ) {
                                    AppCircularProgressIndicator()
                                }
                            }

                            else -> {
                                if (activeGuideFlow != null) {
                                    val isLoggedIn = state is AuthUiState.LoggedIn
                                    var isChinaRegion by remember(state) {
                                        mutableStateOf(
                                            when (state) {
                                                is AuthUiState.NotLoggedIn -> state.isChinaMainland
                                                is AuthUiState.LoggedIn -> state.isChinaMainland
                                                else -> sessionManager.isChinaMainland()
                                            }
                                        )
                                    }
                                    OobeContainer(
                                        flow = activeGuideFlow,
                                        stepIndex = oobeStepIndex,
                                        onStepIndexChange = { oobeStepIndex = it },
                                        settings = appSettings,
                                        isLoggedIn = isLoggedIn,
                                        isReplayMode = oobeReplayOpen,
                                        isChinaMainland = isChinaRegion,
                                        onRegionSelected = { isChina ->
                                            isChinaRegion = isChina
                                            authViewModel.setRegion(isChina)
                                        },
                                        onRequestEnterDemoMode = if (!isLoggedIn) {
                                            {
                                                demoConfirmFromOobe = true
                                                showDemoConfirmDialog = true
                                            }
                                        } else {
                                            null
                                        },
                                        onComplete = {
                                            if (!oobeReplayOpen) {
                                                appSettings.markGuidesSeen(
                                                    OobePolicy.guidesToMarkSeenOnComplete(activeGuideFlow)
                                                )
                                            }
                                            oobeReplayOpen = false
                                            oobeStepIndex = 0
                                        },
                                        modifier = rootModifier
                                    )
                                } else if (state is AuthUiState.LoggedIn) {
                                    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
                                    val windowSizeClass = calculateWindowSizeClass(this)

                                    Box(modifier = rootModifier) {
                                        // Authentication is an app-level concern; once it succeeds we hand off
                                        // to the shell, which owns section switching (photos / drive / notes).
                                        AppShell(
                                            photosViewModel = photosViewModel,
                                            localAlbumsViewModel = localAlbumsViewModel,
                                            driveViewModel = driveViewModel,
                                            notesViewModel = notesViewModel,
                                            remindersViewModel = remindersViewModel,
                                            windowSizeClass = windowSizeClass,
                                            isDemoMode = state.isDemoMode,
                                            settingsOpen = settingsOpen,
                                            onSettingsOpenChange = { settingsOpen = it },
                                            accountInfoOpen = showAccountDialog,
                                            externalNoteLaunch = externalNoteLaunch.value,
                                            onConsumeExternalNoteLaunch = { externalNoteLaunch.value = null },
                                            openRemindersNonce = openRemindersNonce.value,
                                            onConsumeOpenReminders = { openRemindersNonce.value = 0L },
                                            newReminderNonce = newReminderNonce.value,
                                            onConsumeNewReminder = { newReminderNonce.value = 0L },
                                            onOpenAccountInfo = { showAccountDialog = true },
                                            onReLogin = {
                                                if (state.isDemoMode) {
                                                    settingsOpen = false
                                                    authViewModel.exitDemoMode()
                                                } else {
                                                    authViewModel.relogin()
                                                }
                                            },
                                            onOpenOobe = {
                                                oobeStepIndex = 0
                                                oobeReplayOpen = true
                                            }
                                        )
                                    }

                                    if (showAccountDialog) {
                                        AccountInfoDialog(
                                            state = state,
                                            onDismiss = { showAccountDialog = false },
                                            onOpenSettings = {
                                                showAccountDialog = false
                                                settingsOpen = true
                                            },
                                            onLogout = {
                                                showAccountDialog = false
                                                if (state.isDemoMode) {
                                                    authViewModel.exitDemoMode()
                                                } else {
                                                    authViewModel.logout()
                                                }
                                            }
                                        )
                                    }
                                } else {
                                    AuthScreen(
                                        viewModel = authViewModel,
                                        onRequestEnterDemoMode = {
                                            demoConfirmFromOobe = false
                                            showDemoConfirmDialog = true
                                        },
                                        modifier = rootModifier
                                    )
                                }

                                if (showDemoConfirmDialog) {
                                    val hasCachedRealData = authViewModel.hasPreservedRealAccountData()
                                    AppAlertDialog(
                                        show = true,
                                        onDismissRequest = { showDemoConfirmDialog = false },
                                        title = androidx.compose.ui.res.stringResource(R.string.demo_confirm_title),
                                        summary = androidx.compose.ui.res.stringResource(
                                            if (hasCachedRealData) {
                                                R.string.demo_confirm_message_clear_cache
                                            } else {
                                                R.string.demo_confirm_message
                                            }
                                        ),
                                        confirmText = androidx.compose.ui.res.stringResource(R.string.demo_confirm_action),
                                        onConfirm = {
                                            showDemoConfirmDialog = false
                                            if (demoConfirmFromOobe && activeGuideFlow != null) {
                                                if (!oobeReplayOpen) {
                                                    appSettings.markGuidesSeen(
                                                        OobePolicy.guidesToMarkSeenOnComplete(activeGuideFlow)
                                                    )
                                                }
                                                oobeReplayOpen = false
                                                oobeStepIndex = 0
                                            }
                                            authViewModel.enterDemoMode()
                                        },
                                        dismissText = androidx.compose.ui.res.stringResource(R.string.action_cancel),
                                        useFilledConfirmInMaterial = true
                                    )
                                }
                            }
                        }
                    }

                    if (uiStyle == UiStyle.MIUIX) {
                        val rootBackdrop = rememberAppBackdrop()
                        // Root MiuixScaffold hosts MiuixPopupHost in the same Activity window
                        // so OverlayDialog / OverlayBottomSheet / OverlayListPopup (across OOBE,
                        // Auth, and AppShell) sample rootBackdrop live.
                        MiuixScaffold(
                            modifier = Modifier.fillMaxSize(),
                            contentWindowInsets = WindowInsets(0, 0, 0, 0)
                        ) {
                            CompositionLocalProvider(
                                LocalHasRootMiuixScaffold provides true,
                                LocalRootBackdrop provides rootBackdrop
                            ) {
                                renderRootContent(
                                    Modifier
                                        .fillMaxSize()
                                        .appBackdropSource(rootBackdrop)
                                )
                            }
                        }
                    } else {
                        renderRootContent(Modifier.fillMaxSize())
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_APPLICATION_PREFERENCES -> {
                Log.i(TAG, "Opened via ACTION_APPLICATION_PREFERENCES from system App Info")
                openSettingsRequested.value = true
            }
            ACTION_NEW_NOTE -> {
                Log.i(TAG, "Opened via shortcut ACTION_NEW_NOTE")
                externalNoteLaunch.value = ExternalNoteLaunchRequest.CreateNewNote(System.nanoTime())
            }
            ACTION_OPEN_REMINDERS -> {
                Log.i(TAG, "Opened via ACTION_OPEN_REMINDERS")
                openRemindersNonce.value = System.nanoTime()
            }
            ACTION_NEW_REMINDER -> {
                Log.i(TAG, "Opened via ACTION_NEW_REMINDER")
                newReminderNonce.value = System.nanoTime()
            }
        }
        val openNoteId = intent.getStringExtra(EXTRA_OPEN_NOTE_ID)
        if (!openNoteId.isNullOrBlank()) {
            Log.i(TAG, "Opened via external entry note=$openNoteId")
            externalNoteLaunch.value = ExternalNoteLaunchRequest.OpenNote(openNoteId, System.nanoTime())
        }
    }

    companion object {
        private const val TAG = "MainActivity"
        const val ACTION_NEW_NOTE = "app.acloudroid.qwq.action.NEW_NOTE"
        const val ACTION_OPEN_REMINDERS = "app.acloudroid.qwq.action.OPEN_REMINDERS"
        const val ACTION_NEW_REMINDER = "app.acloudroid.qwq.action.NEW_REMINDER"
        const val EXTRA_OPEN_NOTE_ID = "extra_open_note_id"
    }
}
