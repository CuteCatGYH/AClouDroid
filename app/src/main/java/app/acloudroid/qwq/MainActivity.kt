package app.acloudroid.qwq

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.acloudroid.qwq.ui.AppShell
import app.acloudroid.qwq.ui.auth.AccountInfoDialog
import app.acloudroid.qwq.ui.auth.AuthScreen
import app.acloudroid.qwq.ui.auth.AuthUiState
import app.acloudroid.qwq.ui.auth.AuthViewModel
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppMaterialConfig
import app.acloudroid.qwq.ui.design.LocalHasRootMiuixScaffold
import app.acloudroid.qwq.ui.design.LocalRootBackdrop
import app.acloudroid.qwq.ui.design.appBackdropSource
import app.acloudroid.qwq.ui.design.rememberAppBackdrop
import app.acloudroid.qwq.ui.theme.UiStyle
import app.acloudroid.qwq.feature.photos.ui.PhotosViewModel
import top.yukonga.miuix.kmp.basic.Scaffold as MiuixScaffold

class MainActivity : AppCompatActivity() {

    private val authViewModel: AuthViewModel by viewModels()
    private val photosViewModel: PhotosViewModel by viewModels()
    private val localAlbumsViewModel: app.acloudroid.qwq.feature.local.ui.LocalAlbumsViewModel by viewModels()
    private val driveViewModel: app.acloudroid.qwq.feature.drive.ui.DriveViewModel by viewModels()

    /**
     * Set to true when launched via [Intent.ACTION_APPLICATION_PREFERENCES] from system App Info.
     */
    private val openSettingsRequested = mutableStateOf(false)

    /**
     * Asks for POST_NOTIFICATIONS once (Android 13+), so the background scan can show its
     * progress notification (P2-016).
     *
     * Requested without ceremony: the notification is purely informational, and denying it only
     * means the scan is invisible — everything still works, so refusal must never block anything.
     */
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            Log.d(TAG, "POST_NOTIFICATIONS granted=$granted")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // AppCompatActivity (appcompat 1.7.0) overrides setContentView without registering the
        // NavigationEventDispatcherOwner added in activity 1.13+; attach it explicitly so Miuix
        // OverlayDialog / OverlayBottomSheet / OverlayListPopup predictive-back handlers resolve it.
        window.decorView.setViewTreeNavigationEventDispatcherOwner(this)
        requestNotificationPermissionIfNeeded()
        checkPreferencesIntent(intent)
        val container = (applicationContext as IClouDroidApp).container
        val appSettings = container.appSettings

        setContent {
            val themeMode by appSettings.themeMode.collectAsState()
            val useDynamicColor by appSettings.useDynamicColor.collectAsState()
            val colorPalette by appSettings.colorPalette.collectAsState()
            val customThemeColor by appSettings.customThemeColor.collectAsState()
            val customThemeColorPreview by appSettings.customThemeColorPreview.collectAsState()
            val uiStyle by appSettings.uiStyle.collectAsState()
            val effectiveDynamicColor = if (customThemeColorPreview != null) false else useDynamicColor
            val effectiveColorPalette = if (customThemeColorPreview != null) {
                app.acloudroid.qwq.ui.theme.AppColorPalette.CUSTOM
            } else {
                colorPalette
            }
            val effectiveCustomSeedArgb = customThemeColorPreview ?: customThemeColor
            val miuixBlurEnabled by appSettings.miuixBlurEnabled.collectAsState()
            val miuixFloatingNavBar by appSettings.miuixFloatingNavBar.collectAsState()
            val miuixTiltHighlight by appSettings.miuixTiltHighlight.collectAsState()
            val materialConfig = remember(miuixBlurEnabled, miuixFloatingNavBar, miuixTiltHighlight) {
                AppMaterialConfig(
                    blurEnabled = miuixBlurEnabled,
                    floatingNavBar = miuixFloatingNavBar,
                    tiltHighlight = miuixTiltHighlight
                )
            }

            // Hoist Settings visibility above IClouDroidTheme so switching design languages live
            // inside Settings keeps the Settings screen open without any movableContentOf tricks.
            var settingsOpen by rememberSaveable { mutableStateOf(false) }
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
                    val authState by authViewModel.uiState.collectAsState()
                    var showAccountDialog by remember { mutableStateOf(false) }

                    when (val state = authState) {
                        // P2-013: 'else -> AuthScreen' used to swallow this transient state and
                        // speculatively build the login WebView. Route it out explicitly so the
                        // only thing on screen during restoration is a spinner.
                        is AuthUiState.Checking -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                AppCircularProgressIndicator()
                            }
                        }

                        is AuthUiState.LoggedIn -> {
                            @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
                            val windowSizeClass = calculateWindowSizeClass(this)

                            val shellAndAccount: @Composable (Modifier) -> Unit = { shellModifier ->
                                Box(modifier = shellModifier) {
                                    // Authentication is an app-level concern; once it succeeds we hand off
                                    // to the shell, which owns section switching (photos / drive / notes).
                                    AppShell(
                                        photosViewModel = photosViewModel,
                                        localAlbumsViewModel = localAlbumsViewModel,
                                        driveViewModel = driveViewModel,
                                        windowSizeClass = windowSizeClass,
                                        settingsOpen = settingsOpen,
                                        onSettingsOpenChange = { settingsOpen = it },
                                        onOpenAccountInfo = { showAccountDialog = true },
                                        onReLogin = { authViewModel.relogin() }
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
                                            authViewModel.logout()
                                        }
                                    )
                                }
                            }

                            if (uiStyle == UiStyle.MIUIX) {
                                val rootBackdrop = rememberAppBackdrop()
                                // Root MiuixScaffold hosts MiuixPopupHost in the same Activity window
                                // so OverlayDialog / OverlayBottomSheet / OverlayListPopup sample rootBackdrop live.
                                MiuixScaffold(
                                    modifier = Modifier.fillMaxSize(),
                                    contentWindowInsets = WindowInsets(0, 0, 0, 0)
                                ) {
                                    CompositionLocalProvider(
                                        LocalHasRootMiuixScaffold provides true,
                                        LocalRootBackdrop provides rootBackdrop
                                    ) {
                                        shellAndAccount(
                                            Modifier
                                                .fillMaxSize()
                                                .appBackdropSource(rootBackdrop)
                                        )
                                    }
                                }
                            } else {
                                shellAndAccount(Modifier.fillMaxSize())
                            }
                        }
                        else -> {
                            AuthScreen(viewModel = authViewModel)
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        checkPreferencesIntent(intent)
    }

    private fun checkPreferencesIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_APPLICATION_PREFERENCES) {
            Log.i(TAG, "Opened via ACTION_APPLICATION_PREFERENCES from system App Info")
            openSettingsRequested.value = true
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private companion object {
        private const val TAG = "MainActivity"
    }
}
