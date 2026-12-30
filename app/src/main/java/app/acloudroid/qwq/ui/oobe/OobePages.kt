package app.acloudroid.qwq.ui.oobe

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AlarmOn
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.data.settings.AppLanguage
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.feature.calendar.account.ICloudCalendarAccountManager
import app.acloudroid.qwq.feature.contacts.account.ICloudContactsAccountManager
import app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmScheduler
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppGroupDivider
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIcons
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.design.AppSegmentedTabs
import app.acloudroid.qwq.ui.design.AppSwitch
import kotlinx.coroutines.launch
import app.acloudroid.qwq.ui.navigation.AppDestination
import app.acloudroid.qwq.ui.settings.CustomColorInputDialog
import app.acloudroid.qwq.ui.theme.AppColorPalette
import app.acloudroid.qwq.ui.theme.ThemeMode
import app.acloudroid.qwq.ui.theme.UiStyle

private val OOBE_CURATED_PALETTES = listOf(
    AppColorPalette.ROSE_PINK,
    AppColorPalette.CLASSIC_BLUE,
    AppColorPalette.DEFAULT_GREEN,
    AppColorPalette.TEAL,
    AppColorPalette.INDIGO,
    AppColorPalette.PURPLE,
    AppColorPalette.ORANGE,
    AppColorPalette.PINK
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OobeWelcomePage(
    settings: AppSettings,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val currentLanguage by settings.appLanguage.collectAsStateWithLifecycle()
    val appIconBitmap = remember(context) { loadAppIconBitmap(context) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
        Spacer(Modifier.height(16.dp))

        OobeStaggeredItem(index = 0, stepKey = GuidePage.WelcomeLanguage.id) {
            OobeFloatingHeroOrb(orbSize = 96.dp) {
                if (appIconBitmap != null) {
                    Image(
                        bitmap = appIconBitmap,
                        contentDescription = stringResource(R.string.app_name),
                        modifier = Modifier
                            .size(92.dp)
                            .clip(RoundedCornerShape(24.dp))
                    )
                } else {
                    Image(
                        painter = painterResource(id = R.mipmap.ic_launcher_foreground),
                        contentDescription = stringResource(R.string.app_name),
                        modifier = Modifier
                            .size(92.dp)
                            .clip(RoundedCornerShape(24.dp))
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        OobeStaggeredItem(index = 1, stepKey = GuidePage.WelcomeLanguage.id) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.oobe_welcome_title),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.oobe_welcome_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        OobeStaggeredItem(index = 2, stepKey = GuidePage.WelcomeLanguage.id) {
            OobeHighlightPill(
                icon = Icons.Rounded.CloudQueue,
                label = stringResource(R.string.oobe_badge_native_bridge)
            )
        }

        Spacer(Modifier.height(28.dp))

        // Language selector
        OobeStaggeredItem(index = 3, stepKey = GuidePage.WelcomeLanguage.id) {
            AppGroupedCard(
                modifier = Modifier.fillMaxWidth(),
                insideMargin = PaddingValues(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.settings_item_language),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(Modifier.height(12.dp))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppLanguage.entries.forEach { lang ->
                        val selected = lang == currentLanguage
                        val label = if (lang == AppLanguage.SYSTEM) {
                            stringResource(R.string.language_system_default)
                        } else {
                            lang.nativeName
                        }
                        OobeChoiceChip(
                            label = label,
                            selected = selected,
                            onClick = { settings.setAppLanguage(lang) }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OobeAppearancePage(
    settings: AppSettings,
    modifier: Modifier = Modifier
) {
    val uiStyle by settings.uiStyle.collectAsStateWithLifecycle()
    val themeMode by settings.themeMode.collectAsStateWithLifecycle()
    val useDynamicColor by settings.useDynamicColor.collectAsStateWithLifecycle()
    val colorPalette by settings.colorPalette.collectAsStateWithLifecycle()
    val customThemeColor by settings.customThemeColor.collectAsStateWithLifecycle()
    val blurEnabled by settings.miuixBlurEnabled.collectAsStateWithLifecycle()
    val floatingNavBar by settings.miuixFloatingNavBar.collectAsStateWithLifecycle()

    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val supportsDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val supportsBlurStyle = uiStyle == UiStyle.MIUIX || uiStyle == UiStyle.ONE_UI
    val supportsRealBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val blurActive = supportsRealBlur && blurEnabled
    val effectiveFloatingNav = floatingNavBar && blurActive

    var showCustomColorDialog by remember { mutableStateOf(false) }

    val previewAndStyleCards: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            OobeStaggeredItem(index = 1, stepKey = GuidePage.Appearance.id) {
                ThemeLivePreviewCard(
                    uiStyle = uiStyle,
                    floatingNavBar = effectiveFloatingNav,
                    blurEnabled = blurActive
                )
            }

            OobeStaggeredItem(index = 2, stepKey = GuidePage.Appearance.id) {
                val styles = UiStyle.selectableEntries
                if (styles.size > 3) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        styles.chunked(2).forEach { rowStyles ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rowStyles.forEach { style ->
                                    UiStyleOptionCard(
                                        style = style,
                                        selected = uiStyle == style,
                                        onClick = { settings.setUiStyle(style) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (rowStyles.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        styles.forEach { style ->
                            UiStyleOptionCard(
                                style = style,
                                selected = uiStyle == style,
                                onClick = { settings.setUiStyle(style) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }

    val controlsCard: @Composable () -> Unit = {
        OobeStaggeredItem(index = 3, stepKey = GuidePage.Appearance.id) {
            AppGroupedCard(
                modifier = Modifier.fillMaxWidth(),
                insideMargin = PaddingValues(16.dp)
            ) {
                val modes = ThemeMode.entries
                AppSegmentedTabs(
                    tabs = modes.map { stringResource(it.labelRes) },
                    selectedIndex = modes.indexOf(themeMode).coerceAtLeast(0),
                    onSelect = { idx -> modes.getOrNull(idx)?.let { settings.setThemeMode(it) } },
                    modifier = Modifier.fillMaxWidth()
                )

                // Contextual Miuix / One UI glass & floating nav toggles
                AnimatedVisibility(
                    visible = supportsBlurStyle,
                    enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column {
                        Spacer(Modifier.height(14.dp))
                        AppGroupDivider()
                        if (supportsRealBlur) {
                            OobeInlineSwitchRow(
                                title = stringResource(R.string.settings_item_miuix_blur),
                                checked = blurActive,
                                onCheckedChange = { settings.setMiuixBlurEnabled(it) }
                            )
                        }
                        OobeInlineSwitchRow(
                            title = stringResource(R.string.settings_item_miuix_floating_nav),
                            checked = effectiveFloatingNav,
                            enabled = blurActive,
                            onCheckedChange = { settings.setMiuixFloatingNavBar(it) }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                AppGroupDivider()

                if (supportsDynamic) {
                    OobeInlineSwitchRow(
                        title = stringResource(R.string.theme_dynamic_color),
                        checked = useDynamicColor,
                        onCheckedChange = { settings.setUseDynamicColor(it) }
                    )
                }

                val swatchesAlpha by animateFloatAsState(
                    targetValue = if (supportsDynamic && useDynamicColor) 0.58f else 1f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "swatchesAlpha"
                )
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .graphicsLayer { alpha = swatchesAlpha },
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val paletteSelectionActive = !supportsDynamic || !useDynamicColor
                    OOBE_CURATED_PALETTES.forEach { palette ->
                        OobeColorDot(
                            palette = palette,
                            customSeedArgb = customThemeColor,
                            darkTheme = darkTheme,
                            selected = paletteSelectionActive && colorPalette == palette,
                            onClick = {
                                if (useDynamicColor) settings.setUseDynamicColor(false)
                                settings.setColorPalette(palette)
                            }
                        )
                    }
                    OobeCustomColorDot(
                        selected = paletteSelectionActive && colorPalette == AppColorPalette.CUSTOM,
                        customSeedArgb = customThemeColor,
                        onClick = { showCustomColorDialog = true }
                    )
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter
    ) {
        val isWide = maxWidth >= 680.dp
        Column(
            modifier = Modifier
                .widthIn(max = if (isWide) 880.dp else 560.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OobeStaggeredItem(index = 0, stepKey = GuidePage.Appearance.id) {
                Text(
                    text = stringResource(R.string.oobe_appearance_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(modifier = Modifier.weight(1f)) { previewAndStyleCards() }
                    Box(modifier = Modifier.weight(1f)) { controlsCard() }
                }
            } else {
                previewAndStyleCards()
                controlsCard()
            }

            Spacer(Modifier.height(8.dp))
        }
    }

    if (showCustomColorDialog) {
        CustomColorInputDialog(
            initialArgb = customThemeColor,
            darkTheme = darkTheme,
            onPreviewColor = { argb -> settings.setCustomThemeColorPreview(argb) },
            onDismiss = {
                showCustomColorDialog = false
                settings.setCustomThemeColorPreview(null)
            },
            onConfirm = { argb ->
                showCustomColorDialog = false
                settings.setCustomThemeColorPreview(null)
                settings.setUseDynamicColor(false)
                settings.setCustomThemeColor(argb)
                settings.setColorPalette(AppColorPalette.CUSTOM)
            }
        )
    }
}

@Composable
fun OobeFeaturesPage(
    settings: AppSettings,
    modifier: Modifier = Modifier
) {
    val selectedDestinations by settings.navBarDestinations.collectAsStateWithLifecycle()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OobeStaggeredItem(index = 0, stepKey = GuidePage.WorkspaceModules.id) {
                Column(modifier = Modifier.padding(horizontal = 4.dp)) {
                    Text(
                        text = stringResource(R.string.oobe_features_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Live mini bottom bar preview that adds/removes tabs elastically as the user toggles modules
            OobeStaggeredItem(index = 1, stepKey = GuidePage.WorkspaceModules.id) {
                LiveNavBarPreviewStrip(selectedDestinations = selectedDestinations + AppDestination.Photos)
            }

            // Interactive feature + navigation workspace cards with plain, user-friendly descriptions
            OobeStaggeredItem(index = 2, stepKey = GuidePage.WorkspaceModules.id) {
                AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
                    val destinations = AppDestination.entries
                    destinations.forEachIndexed { idx, dest ->
                        if (idx > 0) AppGroupDivider()
                        val isPhotos = dest == AppDestination.Photos
                        val isSelected = isPhotos || dest in selectedDestinations
                        OobeFeatureToggleRow(
                            destination = dest,
                            selected = isSelected,
                            locked = isPhotos,
                            onToggle = {
                                settings.setNavBarDestinations(
                                    OobePolicy.toggleDestination(selectedDestinations, dest)
                                )
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * Interactive onboarding page for Android System Calendar & Contacts bidirectional sync under a
 * unified native iCloud system account (no Shizuku required).
 *
 * Dual-path behavior:
 * - When [isLoggedIn] is true, enabling a switch requests runtime permissions (if missing) and
 *   immediately creates/configures the unified system account + triggers an initial full sync on
 *   `app.appScope` so moving to the next step never cancels the sync.
 * - When [isLoggedIn] is false, enabling a switch requests runtime permissions and persists the
 *   preference cleanly without network errors; `AppShell` automatically initializes the unified
 *   account and starts the first sync as soon as login completes.
 */
@Composable
fun OobeSystemAccountSyncPage(
    settings: AppSettings,
    isLoggedIn: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as IClouDroidApp }
    val calRepo = app.container.calendarSyncRepository
    val contactsRepo = app.container.contactsSyncRepository

    val calEnabled by settings.calendarSyncEnabled.collectAsStateWithLifecycle()
    val contactsEnabled by settings.contactsSyncEnabled.collectAsStateWithLifecycle()
    val calState by calRepo.uiState.collectAsStateWithLifecycle()
    val contactsState by contactsRepo.uiState.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()

    var calPermGranted by remember {
        mutableStateOf(ICloudCalendarAccountManager.hasCalendarPermissions(context))
    }
    var contactsPermGranted by remember {
        mutableStateOf(ICloudContactsAccountManager.hasContactsPermissions(context))
    }
    var calPermLaunchMs by remember { mutableStateOf(0L) }
    var contactsPermLaunchMs by remember { mutableStateOf(0L) }

    LaunchedEffect(lifecycleState, isLoggedIn) {
        if (lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) {
            calPermGranted = ICloudCalendarAccountManager.hasCalendarPermissions(context)
            contactsPermGranted = ICloudContactsAccountManager.hasContactsPermissions(context)
            if (isLoggedIn) {
                calRepo.refreshAccountStatusFromSystem()
                contactsRepo.refreshAccountStatusFromSystem()
            }
        }
    }

    fun applyCalendarToggle(enable: Boolean) {
        if (!enable) {
            if (isLoggedIn) {
                app.appScope.launch { calRepo.setEnabled(false) }
            } else {
                settings.setCalendarSyncEnabled(false)
            }
            return
        }
        if (isLoggedIn) {
            app.appScope.launch { calRepo.setEnabled(true) }
        } else {
            settings.setCalendarSyncEnabled(true)
        }
    }

    fun applyContactsToggle(enable: Boolean) {
        if (!enable) {
            if (isLoggedIn) {
                app.appScope.launch { contactsRepo.setEnabled(false) }
            } else {
                settings.setContactsSyncEnabled(false)
            }
            return
        }
        if (isLoggedIn) {
            app.appScope.launch { contactsRepo.setEnabled(true) }
        } else {
            settings.setContactsSyncEnabled(true)
        }
    }

    val calPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val allGranted = (grants.isNotEmpty() && grants.values.all { it }) ||
            ICloudCalendarAccountManager.hasCalendarPermissions(context)
        calPermGranted = allGranted
        if (allGranted) {
            applyCalendarToggle(true)
        } else {
            android.widget.Toast.makeText(
                context,
                context.getString(R.string.settings_calendar_permission_missing),
                android.widget.Toast.LENGTH_LONG
            ).show()
            if (System.currentTimeMillis() - calPermLaunchMs < 400L) {
                ICloudCalendarAccountManager.openAppPermissionSettings(context)
            }
        }
    }

    val contactsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val allGranted = (grants.isNotEmpty() && grants.values.all { it }) ||
            ICloudContactsAccountManager.hasContactsPermissions(context)
        contactsPermGranted = allGranted
        if (allGranted) {
            applyContactsToggle(true)
        } else {
            android.widget.Toast.makeText(
                context,
                context.getString(R.string.settings_contacts_permission_missing),
                android.widget.Toast.LENGTH_LONG
            ).show()
            if (System.currentTimeMillis() - contactsPermLaunchMs < 400L) {
                ICloudContactsAccountManager.openAppPermissionSettings(context)
            }
        }
    }

    val onCalendarCheckedChange: (Boolean) -> Unit = { wantEnable ->
        if (!wantEnable) {
            applyCalendarToggle(false)
        } else if (!ICloudCalendarAccountManager.hasCalendarPermissions(context)) {
            calPermGranted = false
            calPermLaunchMs = System.currentTimeMillis()
            calPermLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_CALENDAR,
                    Manifest.permission.WRITE_CALENDAR
                )
            )
        } else {
            calPermGranted = true
            applyCalendarToggle(true)
        }
    }

    val onContactsCheckedChange: (Boolean) -> Unit = { wantEnable ->
        if (!wantEnable) {
            applyContactsToggle(false)
        } else if (!ICloudContactsAccountManager.hasContactsPermissions(context)) {
            contactsPermGranted = false
            contactsPermLaunchMs = System.currentTimeMillis()
            contactsPermLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.WRITE_CONTACTS
                )
            )
        } else {
            contactsPermGranted = true
            applyContactsToggle(true)
        }
    }

    val calEffectiveChecked = calEnabled && calPermGranted
    val contactsEffectiveChecked = contactsEnabled && contactsPermGranted

    val calStatusText = when {
        !calEffectiveChecked -> null
        !isLoggedIn -> stringResource(R.string.oobe_sync_status_after_login)
        calState.isSyncing -> stringResource(R.string.oobe_sync_status_syncing)
        else -> stringResource(R.string.oobe_sync_status_active)
    }
    val contactsStatusText = when {
        !contactsEffectiveChecked -> null
        !isLoggedIn -> stringResource(R.string.oobe_sync_status_after_login)
        contactsState.isSyncing -> stringResource(R.string.oobe_sync_status_syncing)
        else -> stringResource(R.string.oobe_sync_status_active)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter
    ) {
        val isTwoCol = maxWidth >= 680.dp
        Column(
            modifier = Modifier
                .widthIn(max = if (isTwoCol) 880.dp else 520.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OobeStaggeredItem(index = 0, stepKey = GuidePage.SystemAccountSync.id) {
                Column(
                    modifier = Modifier.padding(horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.oobe_account_sync_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    OobeHighlightPill(
                        icon = Icons.Rounded.CloudQueue,
                        label = stringResource(R.string.oobe_account_sync_badge)
                    )
                }
            }

            if (isTwoCol) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    OobeStaggeredItem(
                        index = 1,
                        stepKey = GuidePage.SystemAccountSync.id,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        SystemAccountSyncCard(
                            title = stringResource(R.string.oobe_sync_calendar_title),
                            summary = stringResource(R.string.oobe_sync_calendar_desc),
                            checked = calEffectiveChecked,
                            isSyncing = isLoggedIn && calState.isSyncing,
                            statusText = calStatusText,
                            onCheckedChange = onCalendarCheckedChange,
                            demo = { CalendarSyncDemoGraphic(enabled = calEffectiveChecked) },
                            modifier = Modifier.fillMaxHeight()
                        )
                    }
                    OobeStaggeredItem(
                        index = 2,
                        stepKey = GuidePage.SystemAccountSync.id,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        SystemAccountSyncCard(
                            title = stringResource(R.string.oobe_sync_contacts_title),
                            summary = stringResource(R.string.oobe_sync_contacts_desc),
                            checked = contactsEffectiveChecked,
                            isSyncing = isLoggedIn && contactsState.isSyncing,
                            statusText = contactsStatusText,
                            onCheckedChange = onContactsCheckedChange,
                            demo = { ContactsSyncDemoGraphic(enabled = contactsEffectiveChecked) },
                            modifier = Modifier.fillMaxHeight()
                        )
                    }
                }
            } else {
                OobeStaggeredItem(index = 1, stepKey = GuidePage.SystemAccountSync.id) {
                    SystemAccountSyncCard(
                        title = stringResource(R.string.oobe_sync_calendar_title),
                        summary = stringResource(R.string.oobe_sync_calendar_desc),
                        checked = calEffectiveChecked,
                        isSyncing = isLoggedIn && calState.isSyncing,
                        statusText = calStatusText,
                        onCheckedChange = onCalendarCheckedChange,
                        demo = { CalendarSyncDemoGraphic(enabled = calEffectiveChecked) }
                    )
                }
                OobeStaggeredItem(index = 2, stepKey = GuidePage.SystemAccountSync.id) {
                    SystemAccountSyncCard(
                        title = stringResource(R.string.oobe_sync_contacts_title),
                        summary = stringResource(R.string.oobe_sync_contacts_desc),
                        checked = contactsEffectiveChecked,
                        isSyncing = isLoggedIn && contactsState.isSyncing,
                        statusText = contactsStatusText,
                        onCheckedChange = onContactsCheckedChange,
                        demo = { ContactsSyncDemoGraphic(enabled = contactsEffectiveChecked) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SystemAccountSyncCard(
    title: String,
    summary: String,
    checked: Boolean,
    isSyncing: Boolean,
    statusText: String?,
    onCheckedChange: (Boolean) -> Unit,
    demo: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    AppGroupedCard(
        modifier = modifier.fillMaxWidth(),
        insideMargin = PaddingValues(14.dp)
    ) {
        demo()
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onCheckedChange(!checked) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
            AppSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }

        AnimatedVisibility(
            visible = !statusText.isNullOrBlank(),
            enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .padding(top = 10.dp)
                    .clip(CircleShape)
                    .background(scheme.primaryContainer.copy(alpha = 0.65f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isSyncing) {
                    AppCircularProgressIndicator(size = 13.dp)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = statusText.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onPrimaryContainer
                )
            }
        }
    }
}

/**
 * Dedicated page showcasing AClouDroid's four system-level integrations, each paired with a live
 * animated color-block visual mockup. Arranges in a balanced 2x2 grid on wide foldables/tablets
 * so mockups stay at crisp phone-like aspect ratios without horizontal stretching.
 */
@Composable
fun OobeSystemIntegrationPage(
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter
    ) {
        val isTwoByTwo = maxWidth >= 680.dp
        Column(
            modifier = Modifier
                .widthIn(max = if (isTwoByTwo) 880.dp else 520.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OobeStaggeredItem(index = 0, stepKey = GuidePage.SystemIntegration.id) {
                Text(
                    text = stringResource(R.string.oobe_system_integration_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            if (isTwoByTwo) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    OobeStaggeredItem(
                        index = 1,
                        stepKey = GuidePage.SystemIntegration.id,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        IntegrationDemoCard(
                            title = stringResource(R.string.oobe_integration_saf),
                            summary = stringResource(R.string.oobe_integration_saf_desc),
                            demo = { SafPickerDemoGraphic() },
                            modifier = Modifier.fillMaxHeight()
                        )
                    }
                    OobeStaggeredItem(
                        index = 2,
                        stepKey = GuidePage.SystemIntegration.id,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        IntegrationDemoCard(
                            title = stringResource(R.string.oobe_integration_share),
                            summary = stringResource(R.string.oobe_integration_share_desc),
                            demo = { ShareSheetDemoGraphic() },
                            modifier = Modifier.fillMaxHeight()
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    OobeStaggeredItem(
                        index = 3,
                        stepKey = GuidePage.SystemIntegration.id,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        IntegrationDemoCard(
                            title = stringResource(R.string.oobe_integration_photopicker),
                            summary = stringResource(R.string.oobe_integration_photopicker_desc),
                            badge = stringResource(R.string.oobe_integration_photopicker_badge),
                            demo = { PhotoPickerDemoGraphic() },
                            modifier = Modifier.fillMaxHeight()
                        )
                    }
                    OobeStaggeredItem(
                        index = 4,
                        stepKey = GuidePage.SystemIntegration.id,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        IntegrationDemoCard(
                            title = stringResource(R.string.oobe_integration_widget),
                            summary = stringResource(R.string.oobe_integration_widget_desc),
                            demo = { HomeWidgetDemoGraphic() },
                            modifier = Modifier.fillMaxHeight()
                        )
                    }
                }
            } else {
                OobeStaggeredItem(index = 1, stepKey = GuidePage.SystemIntegration.id) {
                    IntegrationDemoCard(
                        title = stringResource(R.string.oobe_integration_saf),
                        summary = stringResource(R.string.oobe_integration_saf_desc),
                        demo = { SafPickerDemoGraphic() }
                    )
                }
                OobeStaggeredItem(index = 2, stepKey = GuidePage.SystemIntegration.id) {
                    IntegrationDemoCard(
                        title = stringResource(R.string.oobe_integration_share),
                        summary = stringResource(R.string.oobe_integration_share_desc),
                        demo = { ShareSheetDemoGraphic() }
                    )
                }
                OobeStaggeredItem(index = 3, stepKey = GuidePage.SystemIntegration.id) {
                    IntegrationDemoCard(
                        title = stringResource(R.string.oobe_integration_photopicker),
                        summary = stringResource(R.string.oobe_integration_photopicker_desc),
                        badge = stringResource(R.string.oobe_integration_photopicker_badge),
                        demo = { PhotoPickerDemoGraphic() }
                    )
                }
                OobeStaggeredItem(index = 4, stepKey = GuidePage.SystemIntegration.id) {
                    IntegrationDemoCard(
                        title = stringResource(R.string.oobe_integration_widget),
                        summary = stringResource(R.string.oobe_integration_widget_desc),
                        demo = { HomeWidgetDemoGraphic() }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun IntegrationDemoCard(
    title: String,
    summary: String,
    badge: String? = null,
    modifier: Modifier = Modifier,
    demo: @Composable () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    AppGroupedCard(
        modifier = modifier.fillMaxWidth(),
        insideMargin = PaddingValues(14.dp)
    ) {
        demo()
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface
            )
            if (!badge.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(scheme.secondaryContainer)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSecondaryContainer
                    )
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = summary,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
    }
}

private data class ReadyPermissionItem(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val granted: Boolean,
    val onRequest: () -> Unit
)

@Composable
fun OobeReadyPage(
    isLoggedIn: Boolean,
    isChinaMainland: Boolean,
    onRegionSelected: (Boolean) -> Unit,
    onRequestEnterDemoMode: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()

    val needsNotificationPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val needsExactAlarmPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val needsFullScreenPerm =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            ReminderAlarmScheduler.isMiuiOrHyperOs()

    var notificationGranted by remember {
        mutableStateOf(isNotificationPermissionGranted(context))
    }
    var mediaGranted by remember {
        mutableStateOf(isMediaPermissionGranted(context))
    }
    var calendarGranted by remember {
        mutableStateOf(ICloudCalendarAccountManager.hasCalendarPermissions(context))
    }
    var contactsGranted by remember {
        mutableStateOf(ICloudContactsAccountManager.hasContactsPermissions(context))
    }
    var exactAlarmGranted by remember {
        mutableStateOf(ReminderAlarmScheduler.canScheduleExactAlarms(context))
    }
    var fullScreenGranted by remember {
        mutableStateOf(ReminderAlarmScheduler.canUseFullScreenIntent(context))
    }
    var batteryOptIgnored by remember {
        mutableStateOf(isIgnoringBatteryOptimization(context))
    }

    var notifPermLaunchMs by remember { mutableStateOf(0L) }
    var mediaPermLaunchMs by remember { mutableStateOf(0L) }
    var calPermLaunchMs by remember { mutableStateOf(0L) }
    var contactsPermLaunchMs by remember { mutableStateOf(0L) }

    // Refresh permission badges automatically when returning from system dialogs/settings
    LaunchedEffect(lifecycleState) {
        if (lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) {
            notificationGranted = isNotificationPermissionGranted(context)
            mediaGranted = isMediaPermissionGranted(context)
            calendarGranted = ICloudCalendarAccountManager.hasCalendarPermissions(context)
            contactsGranted = ICloudContactsAccountManager.hasContactsPermissions(context)
            exactAlarmGranted = ReminderAlarmScheduler.canScheduleExactAlarms(context)
            fullScreenGranted = ReminderAlarmScheduler.canUseFullScreenIntent(context)
            batteryOptIgnored = isIgnoringBatteryOptimization(context)
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationGranted = granted || isNotificationPermissionGranted(context)
        if (!notificationGranted && System.currentTimeMillis() - notifPermLaunchMs < 400L) {
            ICloudCalendarAccountManager.openAppPermissionSettings(context)
        }
    }

    val mediaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        mediaGranted = isMediaPermissionGranted(context)
        if (!mediaGranted && System.currentTimeMillis() - mediaPermLaunchMs < 400L) {
            ICloudCalendarAccountManager.openAppPermissionSettings(context)
        }
    }

    val calendarLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        calendarGranted = ICloudCalendarAccountManager.hasCalendarPermissions(context)
        if (!calendarGranted && System.currentTimeMillis() - calPermLaunchMs < 400L) {
            ICloudCalendarAccountManager.openAppPermissionSettings(context)
        }
    }

    val contactsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        contactsGranted = ICloudContactsAccountManager.hasContactsPermissions(context)
        if (!contactsGranted && System.currentTimeMillis() - contactsPermLaunchMs < 400L) {
            ICloudCalendarAccountManager.openAppPermissionSettings(context)
        }
    }

    val leftColumnContent: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!isLoggedIn) {
                OobeStaggeredItem(index = 1, stepKey = GuidePage.ReadyAndPermissions.id) {
                    AppGroupedCard(
                        modifier = Modifier.fillMaxWidth(),
                        insideMargin = PaddingValues(16.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.oobe_region_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(10.dp))
                        AppSegmentedTabs(
                            tabs = listOf(
                                stringResource(R.string.oobe_region_cn),
                                stringResource(R.string.oobe_region_global)
                            ),
                            selectedIndex = if (isChinaMainland) 0 else 1,
                            onSelect = { idx -> onRegionSelected(idx == 0) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(12.dp))
                        OobeTipRow(
                            icon = Icons.Rounded.VerifiedUser,
                            text = stringResource(R.string.oobe_tip_trust_browser)
                        )
                        if (onRequestEnterDemoMode != null) {
                            Spacer(Modifier.height(12.dp))
                            AppGroupDivider()
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(onClick = onRequestEnterDemoMode)
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.secondaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Explore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.demo_entry_oobe_title),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(R.string.demo_entry_oobe_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            OobeStaggeredItem(index = 2, stepKey = GuidePage.ReadyAndPermissions.id) {
                AppGroupedCard(
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(14.dp)
                ) {
                    SettingsEntryDemoGraphic()
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.oobe_tip_settings_entry),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    val permissionsCard: @Composable () -> Unit = {
        val permissionItems = buildList {
            if (needsNotificationPerm) {
                add(
                    ReadyPermissionItem(
                        icon = Icons.Rounded.NotificationsActive,
                        title = stringResource(R.string.oobe_perm_notification_title),
                        subtitle = stringResource(R.string.oobe_perm_notification_sub),
                        granted = notificationGranted,
                        onRequest = {
                            notifPermLaunchMs = System.currentTimeMillis()
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    )
                )
            }
            add(
                ReadyPermissionItem(
                    icon = Icons.Rounded.PhotoLibrary,
                    title = stringResource(R.string.oobe_perm_media_title),
                    subtitle = stringResource(R.string.oobe_perm_media_sub),
                    granted = mediaGranted,
                    onRequest = {
                        mediaPermLaunchMs = System.currentTimeMillis()
                        mediaLauncher.launch(requiredMediaPermissions())
                    }
                )
            )
            add(
                ReadyPermissionItem(
                    icon = Icons.Rounded.CalendarMonth,
                    title = stringResource(R.string.oobe_perm_calendar_title),
                    subtitle = stringResource(R.string.oobe_perm_calendar_sub),
                    granted = calendarGranted,
                    onRequest = {
                        calPermLaunchMs = System.currentTimeMillis()
                        calendarLauncher.launch(
                            arrayOf(
                                Manifest.permission.READ_CALENDAR,
                                Manifest.permission.WRITE_CALENDAR
                            )
                        )
                    }
                )
            )
            add(
                ReadyPermissionItem(
                    icon = Icons.Rounded.Contacts,
                    title = stringResource(R.string.oobe_perm_contacts_title),
                    subtitle = stringResource(R.string.oobe_perm_contacts_sub),
                    granted = contactsGranted,
                    onRequest = {
                        contactsPermLaunchMs = System.currentTimeMillis()
                        contactsLauncher.launch(
                            arrayOf(
                                Manifest.permission.READ_CONTACTS,
                                Manifest.permission.WRITE_CONTACTS
                            )
                        )
                    }
                )
            )
            if (needsExactAlarmPerm) {
                add(
                    ReadyPermissionItem(
                        icon = Icons.Rounded.Alarm,
                        title = stringResource(R.string.oobe_perm_exact_alarm_title),
                        subtitle = stringResource(R.string.oobe_perm_exact_alarm_sub),
                        granted = exactAlarmGranted,
                        onRequest = { ReminderAlarmScheduler.openExactAlarmSettings(context) }
                    )
                )
            }
            if (needsFullScreenPerm) {
                add(
                    ReadyPermissionItem(
                        icon = Icons.Rounded.AlarmOn,
                        title = stringResource(R.string.oobe_perm_fullscreen_title),
                        subtitle = stringResource(R.string.oobe_perm_fullscreen_sub),
                        granted = fullScreenGranted,
                        onRequest = { ReminderAlarmScheduler.openFullScreenIntentSettings(context) }
                    )
                )
            }
            add(
                ReadyPermissionItem(
                    icon = Icons.Rounded.BatteryChargingFull,
                    title = stringResource(R.string.oobe_perm_battery_title),
                    subtitle = stringResource(R.string.oobe_perm_battery_sub),
                    granted = batteryOptIgnored,
                    onRequest = { requestBatteryOptimizationExemption(context) }
                )
            )
        }

        OobeStaggeredItem(index = 3, stepKey = GuidePage.ReadyAndPermissions.id) {
            AppGroupedCard(
                modifier = Modifier.fillMaxWidth(),
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(
                    text = stringResource(R.string.oobe_permissions_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(10.dp))

                permissionItems.forEachIndexed { index, item ->
                    if (index > 0) {
                        Spacer(Modifier.height(8.dp))
                        AppGroupDivider()
                        Spacer(Modifier.height(8.dp))
                    }
                    OobePermissionRow(
                        icon = item.icon,
                        title = item.title,
                        subtitle = item.subtitle,
                        granted = item.granted,
                        onRequest = item.onRequest
                    )
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter
    ) {
        val isWide = maxWidth >= 680.dp
        Column(
            modifier = Modifier
                .widthIn(max = if (isWide) 880.dp else 540.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OobeStaggeredItem(index = 0, stepKey = GuidePage.ReadyAndPermissions.id) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    OobeFloatingHeroOrb(orbSize = 56.dp) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDone,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(
                                if (isLoggedIn) R.string.oobe_ready_title_logged_in else R.string.oobe_ready_title
                            ),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            val starCard: @Composable () -> Unit = {
                OobeStaggeredItem(index = 4, stepKey = GuidePage.ReadyAndPermissions.id) {
                    OobeGitHubStarCard(
                        onClick = {
                            runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(OOBE_REPOSITORY_URL))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            }
                        }
                    )
                }
            }

            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        leftColumnContent()
                        starCard()
                    }
                    Box(modifier = Modifier.weight(1f)) { permissionsCard() }
                }
            } else {
                leftColumnContent()
                permissionsCard()
                starCard()
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

private const val OOBE_REPOSITORY_URL = "https://github.com/CuteCatGYH/AClouDroid"

@Composable
private fun OobeGitHubStarCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val infinite = rememberInfiniteTransition(label = "githubStarPulse")
    val starScale by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1_800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "starScale"
    )

    AppGroupedCard(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(scheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier
                        .size(21.dp)
                        .graphicsLayer {
                            scaleX = starScale
                            scaleY = starScale
                        }
                )
            }
            Text(
                text = stringResource(R.string.oobe_star_prompt),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(scheme.primaryContainer)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.oobe_star_action),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onPrimaryContainer,
                    maxLines = 1,
                    softWrap = false
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = scheme.onPrimaryContainer,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

/**
 * Reusable generic highlight page for future major-update "What's New" flows.
 */
@Composable
fun OobeFeatureHighlightPage(
    page: GuidePage.FeatureHighlight,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Spacer(Modifier.height(16.dp))

        OobeStaggeredItem(index = 0, stepKey = page.id) {
            OobeFloatingHeroOrb(orbSize = 88.dp) {
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(38.dp)
                    )
                }
            }
        }

        if (!page.badgeText.isNullOrBlank()) {
            OobeStaggeredItem(index = 1, stepKey = page.id) {
                OobeHighlightPill(
                    icon = Icons.Rounded.AutoAwesome,
                    label = page.badgeText
                )
            }
        }

        OobeStaggeredItem(index = 2, stepKey = page.id) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(page.titleRes),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(page.summaryRes),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun OobePermissionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    onRequest: () -> Unit
) {
    val iconTint by animateColorAsState(
        targetValue = if (granted) Color(0xFF34A853) else MaterialTheme.colorScheme.primary,
        label = "permIconTint"
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(iconTint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (granted) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0xFF34A853).copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = stringResource(R.string.oobe_perm_granted),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF34A853)
                )
            }
        } else {
            AppSecondaryButton(onClick = onRequest) {
                Text(stringResource(R.string.oobe_perm_allow))
            }
        }
    }
}

@Composable
private fun LiveNavBarPreviewStrip(
    selectedDestinations: Set<AppDestination>
) {
    val scheme = MaterialTheme.colorScheme
    val ordered = AppDestination.entries

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.85f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ordered.forEach { dest ->
                val visible = dest in selectedDestinations
                AnimatedVisibility(
                    visible = visible,
                    enter = scaleIn(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        )
                    ) + fadeIn(),
                    exit = scaleOut() + fadeOut()
                ) {
                    val isFirst = dest == ordered.firstOrNull { it in selectedDestinations }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (isFirst) scheme.primaryContainer else Color.Transparent
                                )
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = AppIcons.forDestination(dest),
                                contentDescription = null,
                                tint = if (isFirst) scheme.primary else scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(dest.labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isFirst) scheme.primary else scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OobeFeatureToggleRow(
    destination: AppDestination,
    selected: Boolean,
    locked: Boolean,
    onToggle: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.06f else 0.94f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "featIconScale"
    )
    val iconBg by animateColorAsState(
        targetValue = if (selected) {
            scheme.primaryContainer
        } else {
            scheme.surfaceContainerHighest
        },
        label = "featIconBg"
    )
    val iconTint by animateColorAsState(
        targetValue = if (selected) scheme.primary else scheme.onSurfaceVariant,
        label = "featIconTint"
    )

    val subtitleRes = when (destination) {
        AppDestination.Photos -> R.string.oobe_feature_photos_sub
        AppDestination.Albums -> R.string.oobe_feature_albums_sub
        AppDestination.Drive -> R.string.oobe_feature_drive_sub
        AppDestination.Notes -> R.string.oobe_feature_notes_sub
        AppDestination.Reminders -> R.string.oobe_feature_reminders_sub
        AppDestination.FindMy -> R.string.oobe_feature_find_sub
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !locked, onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                }
                .clip(RoundedCornerShape(12.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = AppIcons.forDestination(destination),
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(destination.labelRes),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface
            )
            Text(
                text = stringResource(subtitleRes),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        AppSwitch(
            checked = selected,
            onCheckedChange = if (locked) null else { _ -> onToggle() },
            enabled = !locked
        )
    }
}

@Composable
private fun OobeHighlightPill(
    icon: ImageVector,
    label: String
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(scheme.secondaryContainer.copy(alpha = 0.72f))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = scheme.onSecondaryContainer,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = scheme.onSecondaryContainer
        )
    }
}

@Composable
private fun OobeChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.03f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "chipScale"
    )
    val bg by animateColorAsState(
        targetValue = if (selected) scheme.primaryContainer else scheme.surfaceContainerHighest.copy(alpha = 0.65f),
        label = "chipBg"
    )
    val border by animateColorAsState(
        targetValue = if (selected) scheme.primary else Color.Transparent,
        label = "chipBorder"
    )
    Row(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(bg)
            .border(1.5.dp, border, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        AnimatedVisibility(
            visible = selected,
            enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) + fadeIn(),
            exit = scaleOut() + fadeOut()
        ) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(15.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurface
        )
    }
}

@Composable
private fun OobeInlineSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .then(if (enabled) Modifier.clickable { onCheckedChange(!checked) } else Modifier)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        AppSwitch(
            checked = checked,
            onCheckedChange = if (enabled) onCheckedChange else null,
            enabled = enabled
        )
    }
}

@Composable
private fun OobeColorDot(
    palette: AppColorPalette,
    customSeedArgb: Int,
    darkTheme: Boolean,
    selected: Boolean,
    onClick: () -> Unit
) {
    val preview = remember(palette, darkTheme, customSeedArgb) {
        palette.resolveColorScheme(darkTheme, customSeedArgb)
    }
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.12f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "swatchScale"
    )
    Box(
        modifier = Modifier
            .size(38.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .then(
                if (selected) {
                    Modifier.border(2.dp, preview.primary, CircleShape)
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(3.dp),
        contentAlignment = Alignment.Center
    ) {
        ComposeCanvas(modifier = Modifier.size(30.dp)) {
            val d = size.minDimension
            val tl = Offset((size.width - d) / 2f, (size.height - d) / 2f)
            val s = Size(d, d)
            drawArc(preview.primary, 180f, 180f, true, tl, s)
            drawArc(preview.tertiary, 90f, 90f, true, tl, s)
            drawArc(preview.primaryContainer, 0f, 90f, true, tl, s)
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(preview.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = preview.onPrimary,
                    modifier = Modifier.size(11.dp)
                )
            }
        }
    }
}

@Composable
private fun OobeCustomColorDot(
    selected: Boolean,
    customSeedArgb: Int,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.12f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "customSwatchScale"
    )
    Box(
        modifier = Modifier
            .size(38.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(
                if (selected) Color(customSeedArgb).copy(alpha = 0.25f)
                else scheme.surfaceContainerHighest
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) scheme.primary else scheme.outlineVariant,
                shape = CircleShape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Palette,
            contentDescription = stringResource(R.string.palette_custom),
            tint = if (selected) scheme.primary else scheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun OobeTipRow(
    icon: ImageVector,
    text: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun isNotificationPermissionGranted(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED
}

private fun requiredMediaPermissions(): Array<String> {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}

private fun isMediaPermissionGranted(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val images = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_IMAGES
        ) == PackageManager.PERMISSION_GRANTED
        val video = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_VIDEO
        ) == PackageManager.PERMISSION_GRANTED
        images || video
    } else {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }
}

private fun isIgnoringBatteryOptimization(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

private fun requestBatteryOptimizationExemption(context: Context) {
    val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
        data = Uri.parse("package:${context.packageName}")
    }
    try {
        context.startActivity(direct)
    } catch (_: Exception) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }
}

private fun loadAppIconBitmap(context: Context): ImageBitmap? {
    return try {
        val drawable = context.packageManager.getApplicationIcon(context.packageName)
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            drawable.bitmap.asImageBitmap()
        } else {
            val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: 192
            val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: 192
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bmp.asImageBitmap()
        }
    } catch (_: Exception) {
        null
    }
}
