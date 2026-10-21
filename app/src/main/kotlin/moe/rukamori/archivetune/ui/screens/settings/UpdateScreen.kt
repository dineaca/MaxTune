/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.screens.settings

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import androidx.window.core.layout.WindowSizeClass
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.BuildConfig
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.channelTitle
import moe.rukamori.archivetune.constants.AutoCheckUpdatesKey
import moe.rukamori.archivetune.constants.AvailableUpdateVersionKey
import moe.rukamori.archivetune.constants.UpdateCheckFrequency
import moe.rukamori.archivetune.constants.UpdateCheckFrequencyKey
import moe.rukamori.archivetune.ui.component.BottomSheetPage
import moe.rukamori.archivetune.ui.component.BottomSheetPageState
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.MarkdownText
import moe.rukamori.archivetune.ui.utils.appBarScrollBehavior
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.AppUpdateInstaller
import moe.rukamori.archivetune.utils.UpdateNotificationManager
import moe.rukamori.archivetune.utils.Updater
import moe.rukamori.archivetune.utils.rememberEnumPreference
import moe.rukamori.archivetune.utils.rememberPreference
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateScreen(
    navController: NavController,
    onUpToDate: () -> Unit = {},
    autoInstall: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scrollBehavior = appBarScrollBehavior()
    val coroutineScope = rememberCoroutineScope()
    val windowSizeClass = currentWindowAdaptiveInfo().windowSizeClass
    val useWideLayout =
        windowSizeClass.isWidthAtLeastBreakpoint(
            WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND,
        )
    val maximumContentWidth = if (useWideLayout) 1_040.dp else 680.dp
    val (autoCheckUpdates, onAutoCheckUpdatesChange) =
        rememberPreference(
            AutoCheckUpdatesKey,
            defaultValue = false,
        )
    val (updateCheckFrequency, onUpdateCheckFrequencyChange) =
        rememberEnumPreference(
            UpdateCheckFrequencyKey,
            defaultValue = UpdateCheckFrequency.Default,
        )
    // Newer stable version found by an earlier manual or automatic check; blank when none.
    val storedAvailableVersion by rememberPreference(AvailableUpdateVersionKey, defaultValue = "")

    var latestVersion by remember { mutableStateOf<String?>(null) }
    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            },
        )
    }
    var canInstallPackages by remember { mutableStateOf(AppUpdateInstaller.canInstallPackages(context)) }
    var pendingInstallAfterPermission by rememberSaveable { mutableStateOf(false) }
    var autoInstallHandled by rememberSaveable { mutableStateOf(false) }

    val effectiveLatestVersion = latestVersion ?: storedAvailableVersion.takeIf { it.isNotBlank() }
    val isUpdateAvailable by remember(effectiveLatestVersion) {
        derivedStateOf {
            BuildConfig.UPDATER_AVAILABLE &&
                (effectiveLatestVersion?.let { Updater.isUpdateAvailable(it, BuildConfig.VERSION_NAME) } ?: false)
        }
    }
    val updateSheetState = remember { BottomSheetPageState() }
    var updateSheetLoading by remember { mutableStateOf(false) }
    var updateSheetVersion by remember { mutableStateOf<String?>(null) }
    var updateSheetNotes by remember { mutableStateOf<String?>(null) }
    var updateSheetError by remember { mutableStateOf<String?>(null) }
    var updateCheckJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var showUpdateUpToDateDialog by remember { mutableStateOf(false) }
    var showUpdateErrorDialog by remember { mutableStateOf(false) }
    var updateDownloadProgress by remember { mutableStateOf<Float?>(null) }
    var updateDownloadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var showUpdateDownloadDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Permissions can change while the user is in the system settings; re-read them on return.
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    canInstallPackages = AppUpdateInstaller.canInstallPackages(context)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        hasNotificationPermission =
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS,
                            ) == PackageManager.PERMISSION_GRANTED
                    }
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val openInstallPermissionSettings: () -> Unit = {
        try {
            context.startActivity(AppUpdateInstaller.installPermissionSettingsIntent(context))
        } catch (_: ActivityNotFoundException) {
        }
    }

    val requestInstallPermission: () -> Unit = {
        pendingInstallAfterPermission = true
        coroutineScope.launch {
            snackbarHostState.showSnackbar(context.getString(R.string.install_updates_permission_required))
        }
        openInstallPermissionSettings()
    }

    // Downloads the latest stable release APK from GitHub and opens the system installer.
    val startUpdate: () -> Unit = {
        if (updateDownloadJob?.isActive != true) {
            if (!AppUpdateInstaller.canInstallPackages(context)) {
                requestInstallPermission()
            } else {
                pendingInstallAfterPermission = false
                updateDownloadProgress = null
                updateSheetError = null
                showUpdateErrorDialog = false
                showUpdateDownloadDialog = true
                UpdateNotificationManager.cancelUpdateNotification(context)
                updateDownloadJob =
                    coroutineScope.launch {
                        // Resolve the exact release asset that matches this build before downloading.
                        Updater.getLatestReleaseInfo().onSuccess { release ->
                            updateSheetVersion = Updater.getReleaseVersionName(release)
                        }
                        AppUpdateInstaller
                            .downloadAndInstall(context, Updater.getLatestDownloadUrl()) { progress ->
                                updateDownloadProgress = progress.fraction
                            }.onSuccess {
                                showUpdateDownloadDialog = false
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.download_complete),
                                )
                            }.onFailure { error ->
                                showUpdateDownloadDialog = false
                                if (error is AppUpdateInstaller.InstallPermissionRequiredException) {
                                    requestInstallPermission()
                                } else {
                                    updateSheetError = error.message ?: context.getString(R.string.error_unknown)
                                    showUpdateErrorDialog = true
                                }
                            }
                    }
            }
        }
    }

    // Continue an update that was waiting for the install permission once it is granted.
    LaunchedEffect(canInstallPackages, pendingInstallAfterPermission) {
        if (canInstallPackages && pendingInstallAfterPermission) {
            startUpdate()
        }
    }

    val updateSheetContent: @Composable ColumnScope.() -> Unit = {
        Text(
            text = stringResource(R.string.new_update_available),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(top = 16.dp),
        )

        Spacer(Modifier.height(8.dp))

        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Text(
                text = updateSheetVersion ?: "",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }

        Spacer(Modifier.height(12.dp))

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
        ) {
            val notes = updateSheetNotes
            if (notes != null && notes.isNotBlank()) {
                MarkdownText(
                    markdown = notes,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            } else {
                Text(
                    text = stringResource(R.string.release_notes_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Button(
            onClick = {
                updateSheetState.dismiss()
                startUpdate()
            },
            modifier = Modifier.fillMaxWidth(),
            shapes = ButtonDefaults.shapes(),
        ) {
            Text(text = stringResource(R.string.update_now))
        }

        Spacer(Modifier.height(12.dp))
    }

    val onCheckForUpdate: () -> Unit = {
        if (updateCheckJob?.isActive != true) {
            updateSheetLoading = true
            updateSheetVersion = null
            updateSheetNotes = null
            updateSheetError = null
            showUpdateUpToDateDialog = false
            showUpdateErrorDialog = false

            updateCheckJob =
                coroutineScope.launch {
                    val releaseResult = Updater.getLatestReleaseInfo(forceRefresh = true)

                    updateSheetLoading = false

                    releaseResult
                        .onSuccess { release ->
                            val version = Updater.getReleaseVersionName(release)
                            latestVersion = version
                            updateSheetNotes = release.body
                            updateSheetVersion = version
                            UpdateNotificationManager.recordLatestVersion(context, version)

                            if (!Updater.isUpdateAvailable(version, BuildConfig.VERSION_NAME)) {
                                showUpdateUpToDateDialog = true
                                onUpToDate()
                            } else {
                                updateSheetState.show(updateSheetContent)
                            }
                        }.onFailure { error ->
                            updateSheetError = error.message ?: context.getString(R.string.error_unknown)
                            showUpdateErrorDialog = true
                        }
                }
        }
    }

    val enableAutoCheck: () -> Unit = {
        onAutoCheckUpdatesChange(true)
        UpdateNotificationManager.schedulePeriodicUpdateCheck(
            context,
            updateCheckFrequency,
            replaceExisting = true,
        )
    }

    val notificationPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { isGranted ->
            hasNotificationPermission = isGranted
            if (isGranted) {
                enableAutoCheck()
            }
        }

    LaunchedEffect(Unit) {
        if (!BuildConfig.UPDATER_AVAILABLE) return@LaunchedEffect

        Updater.getLatestReleaseInfo().onSuccess { release ->
            val version = Updater.getReleaseVersionName(release)
            latestVersion = version
            if (updateSheetVersion == null) {
                updateSheetVersion = version
                updateSheetNotes = release.body
            }
            UpdateNotificationManager.recordLatestVersion(context, version)
            if (!Updater.isUpdateAvailable(version, BuildConfig.VERSION_NAME)) {
                onUpToDate()
            } else if (autoInstall && !autoInstallHandled) {
                // Opened from the "Update now" action of the update notification.
                autoInstallHandled = true
                startUpdate()
            }
        }
    }

    Scaffold(
        modifier =
            Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            MediumFlexibleTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.updates),
                        fontWeight = FontWeight.Bold,
                    )
                },
                subtitle = {
                    Text(
                        text = channelTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = navController::navigateUp,
                        onLongClick = navController::backToMain,
                    ) {
                        Icon(
                            painterResource(R.drawable.arrow_back),
                            contentDescription = stringResource(R.string.back_button_desc),
                        )
                    }
                },
                actions = {},
                scrollBehavior = scrollBehavior,
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
            )
        },
    ) { paddingValues ->
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .windowInsetsPadding(
                        LocalPlayerAwareWindowInsets.current.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                        ),
                    ),
            contentPadding =
                PaddingValues(
                    start = 16.dp,
                    top = 12.dp,
                    end = 16.dp,
                    bottom = SettingsDimensions.ScreenBottomPadding,
                ),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "update_dashboard", contentType = "dashboard") {
                UpdateDashboard(
                    currentVersion = BuildConfig.VERSION_NAME,
                    latestVersion = effectiveLatestVersion,
                    isUpdateAvailable = isUpdateAvailable,
                    autoCheckUpdates = autoCheckUpdates,
                    updateCheckFrequency = updateCheckFrequency,
                    canInstallPackages = canInstallPackages,
                    useWideLayout = useWideLayout,
                    onPrimaryAction = {
                        if (isUpdateAvailable) startUpdate() else onCheckForUpdate()
                    },
                    onOpenChangelog = {
                        navController.navigate("settings/changelog")
                    },
                    onAutoCheckUpdatesChange = { enabled ->
                        if (enabled) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                enableAutoCheck()
                            }
                        } else {
                            onAutoCheckUpdatesChange(false)
                            UpdateNotificationManager.cancelPeriodicUpdateCheck(context)
                        }
                    },
                    onUpdateCheckFrequencyChange = { frequency ->
                        if (frequency != updateCheckFrequency) {
                            onUpdateCheckFrequencyChange(frequency)
                            if (autoCheckUpdates) {
                                UpdateNotificationManager.schedulePeriodicUpdateCheck(
                                    context,
                                    frequency,
                                    replaceExisting = true,
                                )
                            }
                        }
                    },
                    onInstallPermissionClick = openInstallPermissionSettings,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .widthIn(max = maximumContentWidth),
                )
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        BottomSheetPage(
            state = updateSheetState,
            modifier = Modifier.align(Alignment.BottomCenter),
            contentWindowInsets = LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom),
        )
    }

    if (updateSheetLoading) {
        AlertDialog(
            onDismissRequest = {},
            icon = {
                LoadingIndicator(
                    modifier = Modifier.size(24.dp),
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.updates_status_checking),
                    style = MaterialTheme.typography.headlineSmall,
                )
            },
            confirmButton = {},
        )
    }

    if (showUpdateDownloadDialog) {
        val progress = updateDownloadProgress
        val animatedProgress by animateFloatAsState(
            targetValue = progress ?: 0f,
            animationSpec = WavyProgressIndicatorDefaults.ProgressAnimationSpec,
            label = "updateDownloadProgress",
        )
        val centeredDialogContentModifier = remember { Modifier.fillMaxWidth() }
        val determinateProgressModifier = remember { Modifier.size(96.dp) }
        val determinateIndicatorModifier = remember { Modifier.fillMaxSize() }
        val indeterminateIndicatorModifier = remember { Modifier.size(72.dp) }

        val downloadTitle =
            buildString {
                append(context.getString(R.string.app_name))
                append(' ')
                append(updateSheetVersion ?: effectiveLatestVersion ?: "?")
            }

        AlertDialog(
            onDismissRequest = {},
            title = {
                Text(
                    text = downloadTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    modifier = centeredDialogContentModifier,
                )
            },
            text = {
                Column(
                    modifier = centeredDialogContentModifier,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (progress != null) {
                        Box(
                            modifier = determinateProgressModifier,
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularWavyProgressIndicator(
                                progress = { animatedProgress },
                                modifier = determinateIndicatorModifier,
                            )
                            Text(
                                text =
                                    stringResource(
                                        R.string.download_progress_percent,
                                        (animatedProgress * 100f).roundToInt().coerceIn(0, 100),
                                    ),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    } else {
                        CircularWavyProgressIndicator(
                            modifier = indeterminateIndicatorModifier,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        updateDownloadJob?.cancel()
                        updateDownloadJob = null
                        updateDownloadProgress = null
                        showUpdateDownloadDialog = false
                    },
                ) {
                    Text(text = stringResource(android.R.string.cancel))
                }
            },
        )
    }

    if (showUpdateUpToDateDialog) {
        AlertDialog(
            onDismissRequest = { showUpdateUpToDateDialog = false },
            icon = {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.check),
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            },
            title = {
                Text(
                    text = stringResource(R.string.updates_status_current),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            text = {
                Text(
                    text = updateSheetVersion ?: BuildConfig.VERSION_NAME,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            confirmButton = {
                TextButton(onClick = { showUpdateUpToDateDialog = false }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }

    if (showUpdateErrorDialog) {
        AlertDialog(
            onDismissRequest = { showUpdateErrorDialog = false },
            icon = {
                Icon(
                    painter = painterResource(R.drawable.error),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.error_loading_changelog),
                    style = MaterialTheme.typography.headlineSmall,
                )
            },
            text = {
                Text(
                    text = updateSheetError ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(onClick = { showUpdateErrorDialog = false }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }
}

@Composable
private fun UpdateDashboard(
    currentVersion: String,
    latestVersion: String?,
    isUpdateAvailable: Boolean,
    autoCheckUpdates: Boolean,
    updateCheckFrequency: UpdateCheckFrequency,
    canInstallPackages: Boolean,
    useWideLayout: Boolean,
    modifier: Modifier = Modifier,
    onPrimaryAction: () -> Unit,
    onOpenChangelog: () -> Unit,
    onAutoCheckUpdatesChange: (Boolean) -> Unit,
    onUpdateCheckFrequencyChange: (UpdateCheckFrequency) -> Unit,
    onInstallPermissionClick: () -> Unit,
) {
    if (useWideLayout) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.Top,
        ) {
            UpdateStatusPanel(
                currentVersion = currentVersion,
                latestVersion = latestVersion,
                isUpdateAvailable = isUpdateAvailable,
                onPrimaryAction = onPrimaryAction,
                onOpenChangelog = onOpenChangelog,
                modifier = Modifier.weight(1f),
            )
            UpdatePreferencesPanel(
                autoCheckUpdates = autoCheckUpdates,
                updateCheckFrequency = updateCheckFrequency,
                canInstallPackages = canInstallPackages,
                onAutoCheckUpdatesChange = onAutoCheckUpdatesChange,
                onUpdateCheckFrequencyChange = onUpdateCheckFrequencyChange,
                onInstallPermissionClick = onInstallPermissionClick,
                modifier = Modifier.weight(1f),
            )
        }
    } else {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            UpdateStatusPanel(
                currentVersion = currentVersion,
                latestVersion = latestVersion,
                isUpdateAvailable = isUpdateAvailable,
                onPrimaryAction = onPrimaryAction,
                onOpenChangelog = onOpenChangelog,
            )
            UpdatePreferencesPanel(
                autoCheckUpdates = autoCheckUpdates,
                updateCheckFrequency = updateCheckFrequency,
                canInstallPackages = canInstallPackages,
                onAutoCheckUpdatesChange = onAutoCheckUpdatesChange,
                onUpdateCheckFrequencyChange = onUpdateCheckFrequencyChange,
                onInstallPermissionClick = onInstallPermissionClick,
            )
        }
    }
}

@Composable
private fun UpdateStatusPanel(
    currentVersion: String,
    latestVersion: String?,
    isUpdateAvailable: Boolean,
    modifier: Modifier = Modifier,
    onPrimaryAction: () -> Unit,
    onOpenChangelog: () -> Unit,
) {
    val supportingText =
        when {
            latestVersion == null -> stringResource(R.string.updates_status_checking)
            isUpdateAvailable -> stringResource(R.string.latest_version_format, latestVersion)
            else -> stringResource(R.string.updates_status_current)
        }
    val statusContainerColor =
        if (isUpdateAvailable) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        }
    val statusContentColor =
        if (isUpdateAvailable) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        }
    val statusShape = MaterialShapes.SoftBurst.toShape()

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Surface(
                    modifier = Modifier.size(56.dp),
                    shape = statusShape,
                    color = statusContainerColor,
                    contentColor = statusContentColor,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.update),
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.current_version),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Text(
                                text = channelTitle,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                    Text(
                        text = currentVersion,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = supportingText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Button(
                    onClick = onPrimaryAction,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Icon(
                        painter = painterResource(if (isUpdateAvailable) R.drawable.download else R.drawable.sync),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text =
                            stringResource(
                                if (isUpdateAvailable) R.string.update_now else R.string.check_for_update,
                            ),
                    )
                }

                TextButton(
                    onClick = onOpenChangelog,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.update),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.view_changelog))
                }
            }
        }
    }
}

@Composable
private fun UpdatePreferencesPanel(
    autoCheckUpdates: Boolean,
    updateCheckFrequency: UpdateCheckFrequency,
    canInstallPackages: Boolean,
    modifier: Modifier = Modifier,
    onAutoCheckUpdatesChange: (Boolean) -> Unit,
    onUpdateCheckFrequencyChange: (UpdateCheckFrequency) -> Unit,
    onInstallPermissionClick: () -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SegmentedListItem(
            onClick = { onAutoCheckUpdatesChange(!autoCheckUpdates) },
            shapes =
                ListItemDefaults.shapes(
                    shape = MaterialTheme.shapes.extraLarge,
                ),
            modifier = Modifier.fillMaxWidth(),
            colors =
                ListItemDefaults.segmentedColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            leadingContent = {
                FeatureIcon(
                    iconRes = R.drawable.new_release,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            },
            trailingContent = {
                Switch(
                    checked = autoCheckUpdates,
                    onCheckedChange = null,
                )
            },
            supportingContent = {
                Text(text = stringResource(R.string.auto_check_updates_desc))
            },
            content = {
                Text(text = stringResource(R.string.auto_check_updates))
            },
        )

        AnimatedVisibility(visible = autoCheckUpdates) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors =
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FeatureIcon(
                            iconRes = R.drawable.history,
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Text(
                            text = stringResource(R.string.auto_check_updates_frequency),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    val frequencies = UpdateCheckFrequency.entries
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        frequencies.forEachIndexed { index, frequency ->
                            SegmentedButton(
                                selected = updateCheckFrequency == frequency,
                                onClick = { onUpdateCheckFrequencyChange(frequency) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = frequencies.size),
                                icon = {},
                            ) {
                                Text(
                                    text = stringResource(frequency.labelRes),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // "Install unknown apps" special access exists from Android 8.0; older versions always allow it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            SegmentedListItem(
                onClick = onInstallPermissionClick,
                shapes =
                    ListItemDefaults.shapes(
                        shape = MaterialTheme.shapes.extraLarge,
                    ),
                modifier = Modifier.fillMaxWidth(),
                colors =
                    ListItemDefaults.segmentedColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                leadingContent = {
                    FeatureIcon(
                        iconRes = R.drawable.download,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                },
                trailingContent = {
                    Switch(
                        checked = canInstallPackages,
                        onCheckedChange = null,
                    )
                },
                supportingContent = {
                    Text(text = stringResource(R.string.install_updates_permission_desc))
                },
                content = {
                    Text(text = stringResource(R.string.install_updates_permission))
                },
            )
        }
    }
}

private val UpdateCheckFrequency.labelRes: Int
    get() =
        when (this) {
            UpdateCheckFrequency.DAILY -> R.string.update_frequency_daily
            UpdateCheckFrequency.WEEKLY -> R.string.update_frequency_weekly
            UpdateCheckFrequency.MONTHLY -> R.string.update_frequency_monthly
        }

@Composable
private fun FeatureIcon(
    @DrawableRes iconRes: Int,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = containerColor,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = contentColor,
            modifier =
                Modifier
                    .padding(12.dp)
                    .size(22.dp),
        )
    }
}
