/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.screens.settings

import android.content.ActivityNotFoundException
import android.text.format.Formatter
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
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
import moe.rukamori.archivetune.constants.SkippedUpdateVersionKey
import moe.rukamori.archivetune.constants.UpdateCheckFrequency
import moe.rukamori.archivetune.constants.UpdateCheckFrequencyKey
import moe.rukamori.archivetune.constants.UpdateWifiOnlyKey
import moe.rukamori.archivetune.ui.component.BottomSheetPage
import moe.rukamori.archivetune.ui.component.BottomSheetPageState
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.MarkdownText
import moe.rukamori.archivetune.ui.component.PlayerAwareSnackbarHost
import moe.rukamori.archivetune.ui.utils.appBarScrollBehavior
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.AppUpdateInstaller
import moe.rukamori.archivetune.utils.ReleaseInfo
import moe.rukamori.archivetune.utils.UpdateNotificationManager
import moe.rukamori.archivetune.utils.Updater
import moe.rukamori.archivetune.utils.rememberEnumPreference
import moe.rukamori.archivetune.utils.rememberPreference
import java.io.File
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateScreen(
    navController: NavController,
    onUpToDate: () -> Unit = {},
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
    val (updateWifiOnly, onUpdateWifiOnlyChange) =
        rememberPreference(
            UpdateWifiOnlyKey,
            defaultValue = false,
        )
    // Newer stable version found by an earlier manual or automatic check; blank when none.
    val storedAvailableVersion by rememberPreference(AvailableUpdateVersionKey, defaultValue = "")
    val (skippedVersion, onSkippedVersionChange) = rememberPreference(SkippedUpdateVersionKey, defaultValue = "")

    var latestVersion by remember { mutableStateOf<String?>(null) }
    // Release date (ISO-8601) of the installed version, once found among the GitHub releases.
    var currentReleasePublishedAt by remember { mutableStateOf<String?>(null) }
    // APK size of the latest release, once its details are loaded.
    var latestDownloadSize by remember { mutableStateOf<Long?>(null) }
    var canInstallPackages by remember { mutableStateOf(AppUpdateInstaller.canInstallPackages(context)) }
    var pendingInstallAfterPermission by rememberSaveable { mutableStateOf(false) }
    var showInstallPermissionDialog by rememberSaveable { mutableStateOf(false) }
    var showMeteredDownloadDialog by rememberSaveable { mutableStateOf(false) }
    // Update APK that is already downloaded and verified, waiting to be installed.
    var downloadedApkPath by rememberSaveable { mutableStateOf<String?>(null) }

    val effectiveLatestVersion = latestVersion ?: storedAvailableVersion.takeIf { it.isNotBlank() }
    val isUpdateAvailable by remember(effectiveLatestVersion) {
        derivedStateOf {
            BuildConfig.UPDATER_AVAILABLE &&
                (effectiveLatestVersion?.let { Updater.isUpdateAvailable(it, BuildConfig.VERSION_NAME) } ?: false)
        }
    }
    val isLatestVersionSkipped =
        isUpdateAvailable &&
            skippedVersion.isNotBlank() &&
            effectiveLatestVersion?.let { Updater.isSameVersion(it, skippedVersion) } == true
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

    // The install permission can change while the user is in the system settings; re-read it on return.
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    canInstallPackages = AppUpdateInstaller.canInstallPackages(context)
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

    // The install permission is only requested once an update is downloaded and about to be installed.
    val requestInstallPermission: () -> Unit = {
        canInstallPackages = AppUpdateInstaller.canInstallPackages(context)
        pendingInstallAfterPermission = true
        showInstallPermissionDialog = true
    }

    // Hands a downloaded update to the system installer; returns true when the installer was opened.
    val installDownloadedUpdate: (File) -> Boolean = { apkFile ->
        pendingInstallAfterPermission = false
        val error = AppUpdateInstaller.install(context, apkFile).exceptionOrNull()
        if (error == null) {
            true
        } else if (error is AppUpdateInstaller.InstallPermissionRequiredException) {
            requestInstallPermission()
            false
        } else {
            downloadedApkPath = null
            updateSheetError = error.message ?: context.getString(R.string.error_unknown)
            showUpdateErrorDialog = true
            false
        }
    }

    // Keeps the release details shown on the dashboard in sync with the latest fetched release.
    val applyLatestRelease: (ReleaseInfo) -> Unit = { release ->
        latestDownloadSize = release.downloadSize
    }

    // Looks up the release date of the installed version in the (cached) release list.
    val loadCurrentReleaseDate: suspend () -> Unit = {
        Updater.getReleaseInfoForVersion(BuildConfig.VERSION_NAME).onSuccess { release ->
            release?.publishedAt?.takeIf { it.isNotBlank() }?.let { currentReleasePublishedAt = it }
        }
    }

    // Downloads the latest stable release APK from GitHub, then opens the system installer.
    val downloadUpdate: () -> Unit = {
        if (updateDownloadJob?.isActive != true) {
            downloadedApkPath = null
            pendingInstallAfterPermission = false
            updateDownloadProgress = null
            updateSheetError = null
            showUpdateErrorDialog = false
            showUpdateDownloadDialog = true
            updateDownloadJob =
                coroutineScope.launch {
                    // Resolve the exact release asset that matches this build before downloading.
                    Updater.getLatestReleaseInfo().onSuccess { release ->
                        updateSheetVersion = Updater.getReleaseVersionName(release)
                        applyLatestRelease(release)
                    }
                    AppUpdateInstaller
                        .download(context, Updater.getLatestDownloadUrl()) { progress ->
                            updateDownloadProgress = progress.fraction
                        }.onSuccess { apkFile ->
                            showUpdateDownloadDialog = false
                            downloadedApkPath = apkFile.absolutePath
                            if (installDownloadedUpdate(apkFile)) {
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.download_complete),
                                )
                            }
                        }.onFailure { error ->
                            showUpdateDownloadDialog = false
                            updateSheetError = error.message ?: context.getString(R.string.error_unknown)
                            showUpdateErrorDialog = true
                        }
                }
        }
    }

    // Installs an already downloaded update, or downloads it first. With "Wi-Fi only" enabled, a
    // download over a metered connection needs the user's confirmation.
    val startUpdate: () -> Unit = {
        if (updateDownloadJob?.isActive != true) {
            val downloadedApk = downloadedApkPath?.let(::File)?.takeIf { it.isFile }
            if (downloadedApk != null) {
                installDownloadedUpdate(downloadedApk)
            } else if (updateWifiOnly && UpdateNotificationManager.isOnMeteredNetwork(context)) {
                showMeteredDownloadDialog = true
            } else {
                downloadUpdate()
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
                            applyLatestRelease(release)
                            updateSheetNotes = release.body
                            updateSheetVersion = version
                            UpdateNotificationManager.recordLatestVersion(context, version)
                            if (currentReleasePublishedAt == null) loadCurrentReleaseDate()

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

    LaunchedEffect(Unit) {
        if (!BuildConfig.UPDATER_AVAILABLE) return@LaunchedEffect

        Updater.getLatestReleaseInfo().onSuccess { release ->
            val version = Updater.getReleaseVersionName(release)
            latestVersion = version
            applyLatestRelease(release)
            if (updateSheetVersion == null) {
                updateSheetVersion = version
                updateSheetNotes = release.body
            }
            UpdateNotificationManager.recordLatestVersion(context, version)
            if (!Updater.isUpdateAvailable(version, BuildConfig.VERSION_NAME)) {
                onUpToDate()
            }
        }
        loadCurrentReleaseDate()
    }

    Scaffold(
        modifier =
            Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { PlayerAwareSnackbarHost(hostState = snackbarHostState) },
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
                    isLatestVersionSkipped = isLatestVersionSkipped,
                    currentReleasePublishedAt = currentReleasePublishedAt,
                    downloadSize = latestDownloadSize,
                    autoCheckUpdates = autoCheckUpdates,
                    updateCheckFrequency = updateCheckFrequency,
                    updateWifiOnly = updateWifiOnly,
                    useWideLayout = useWideLayout,
                    onPrimaryAction = {
                        if (isUpdateAvailable) startUpdate() else onCheckForUpdate()
                    },
                    onOpenChangelog = {
                        navController.navigate("settings/changelog")
                    },
                    onSkipVersionChange = { skip ->
                        if (skip) {
                            effectiveLatestVersion?.let(onSkippedVersionChange)
                        } else {
                            onSkippedVersionChange("")
                        }
                    },
                    onAutoCheckUpdatesChange = { enabled ->
                        onAutoCheckUpdatesChange(enabled)
                        if (enabled) {
                            UpdateNotificationManager.schedulePeriodicUpdateCheck(
                                context,
                                updateCheckFrequency,
                                wifiOnly = updateWifiOnly,
                                replaceExisting = true,
                            )
                        } else {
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
                                    wifiOnly = updateWifiOnly,
                                    replaceExisting = true,
                                )
                            }
                        }
                    },
                    onUpdateWifiOnlyChange = { wifiOnly ->
                        onUpdateWifiOnlyChange(wifiOnly)
                        if (autoCheckUpdates) {
                            UpdateNotificationManager.schedulePeriodicUpdateCheck(
                                context,
                                updateCheckFrequency,
                                wifiOnly = wifiOnly,
                                replaceExisting = true,
                            )
                        }
                    },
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

    if (showMeteredDownloadDialog) {
        AlertDialog(
            onDismissRequest = { showMeteredDownloadDialog = false },
            icon = {
                Icon(
                    painter = painterResource(R.drawable.download),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.update_metered_download_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.update_metered_download_text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    latestDownloadSize?.let { size ->
                        Text(
                            text =
                                stringResource(
                                    R.string.update_download_size,
                                    Formatter.formatShortFileSize(context, size),
                                ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showMeteredDownloadDialog = false
                        downloadUpdate()
                    },
                ) {
                    Text(stringResource(R.string.update_download_anyway))
                }
            },
            dismissButton = {
                TextButton(onClick = { showMeteredDownloadDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    if (showInstallPermissionDialog) {
        AlertDialog(
            onDismissRequest = {
                showInstallPermissionDialog = false
                pendingInstallAfterPermission = false
            },
            icon = {
                Icon(
                    painter = painterResource(R.drawable.download),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.install_updates_permission),
                    style = MaterialTheme.typography.headlineSmall,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.install_updates_permission_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.install_updates_permission_required),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showInstallPermissionDialog = false
                        openInstallPermissionSettings()
                    },
                ) {
                    Text(stringResource(R.string.allow))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showInstallPermissionDialog = false
                        pendingInstallAfterPermission = false
                    },
                ) {
                    Text(stringResource(android.R.string.cancel))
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
                    text = stringResource(R.string.update_failed),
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
    isLatestVersionSkipped: Boolean,
    currentReleasePublishedAt: String?,
    downloadSize: Long?,
    autoCheckUpdates: Boolean,
    updateCheckFrequency: UpdateCheckFrequency,
    updateWifiOnly: Boolean,
    useWideLayout: Boolean,
    modifier: Modifier = Modifier,
    onPrimaryAction: () -> Unit,
    onOpenChangelog: () -> Unit,
    onSkipVersionChange: (Boolean) -> Unit,
    onAutoCheckUpdatesChange: (Boolean) -> Unit,
    onUpdateCheckFrequencyChange: (UpdateCheckFrequency) -> Unit,
    onUpdateWifiOnlyChange: (Boolean) -> Unit,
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
                isLatestVersionSkipped = isLatestVersionSkipped,
                currentReleasePublishedAt = currentReleasePublishedAt,
                downloadSize = downloadSize,
                onPrimaryAction = onPrimaryAction,
                onOpenChangelog = onOpenChangelog,
                onSkipVersionChange = onSkipVersionChange,
                modifier = Modifier.weight(1f),
            )
            UpdatePreferencesPanel(
                autoCheckUpdates = autoCheckUpdates,
                updateCheckFrequency = updateCheckFrequency,
                updateWifiOnly = updateWifiOnly,
                onAutoCheckUpdatesChange = onAutoCheckUpdatesChange,
                onUpdateCheckFrequencyChange = onUpdateCheckFrequencyChange,
                onUpdateWifiOnlyChange = onUpdateWifiOnlyChange,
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
                isLatestVersionSkipped = isLatestVersionSkipped,
                currentReleasePublishedAt = currentReleasePublishedAt,
                downloadSize = downloadSize,
                onPrimaryAction = onPrimaryAction,
                onOpenChangelog = onOpenChangelog,
                onSkipVersionChange = onSkipVersionChange,
            )
            UpdatePreferencesPanel(
                autoCheckUpdates = autoCheckUpdates,
                updateCheckFrequency = updateCheckFrequency,
                updateWifiOnly = updateWifiOnly,
                onAutoCheckUpdatesChange = onAutoCheckUpdatesChange,
                onUpdateCheckFrequencyChange = onUpdateCheckFrequencyChange,
                onUpdateWifiOnlyChange = onUpdateWifiOnlyChange,
            )
        }
    }
}

@Composable
private fun UpdateStatusPanel(
    currentVersion: String,
    latestVersion: String?,
    isUpdateAvailable: Boolean,
    isLatestVersionSkipped: Boolean,
    currentReleasePublishedAt: String?,
    downloadSize: Long?,
    modifier: Modifier = Modifier,
    onPrimaryAction: () -> Unit,
    onOpenChangelog: () -> Unit,
    onSkipVersionChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val supportingText =
        when {
            latestVersion == null -> stringResource(R.string.updates_status_checking)
            // The latest version, and whether it is skipped, is shown in the release detail chip below.
            isUpdateAvailable -> null
            else -> stringResource(R.string.updates_status_current)
        }
    val formattedCurrentReleaseDate =
        remember(currentReleasePublishedAt) { currentReleasePublishedAt?.let(::formatReleaseDate) }
    val formattedDownloadSize =
        remember(downloadSize) { downloadSize?.let { Formatter.formatShortFileSize(context, it) } }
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
                    formattedCurrentReleaseDate?.let { date ->
                        Text(
                            text = stringResource(R.string.update_release_date, date),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    supportingText?.let { text ->
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Details of the latest release: shown while an update is available.
            if (isUpdateAvailable && (latestVersion != null || formattedDownloadSize != null)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    latestVersion?.let { version ->
                        ReleaseDetailChip(
                            iconRes = R.drawable.new_release,
                            text =
                                stringResource(
                                    if (isLatestVersionSkipped) R.string.update_version_skipped else R.string.update_new_version,
                                    version,
                                ),
                        )
                    }
                    formattedDownloadSize?.let { size ->
                        ReleaseDetailChip(
                            iconRes = R.drawable.storage,
                            text = stringResource(R.string.update_download_size, size),
                        )
                    }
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

                if (isUpdateAvailable) {
                    TextButton(
                        onClick = { onSkipVersionChange(!isLatestVersionSkipped) },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = painterResource(if (isLatestVersionSkipped) R.drawable.replay else R.drawable.skip_next),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text =
                                stringResource(
                                    if (isLatestVersionSkipped) R.string.undo else R.string.update_skip_version,
                                ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReleaseDetailChip(
    @DrawableRes iconRes: Int,
    text: String,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

// Formats the date part of a GitHub ISO-8601 timestamp ("2026-10-21T16:15:55Z") in the user's locale.
private fun formatReleaseDate(publishedAt: String): String =
    runCatching {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(publishedAt.take(10))
        parsed?.let { DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(it) }
    }.getOrNull() ?: publishedAt.take(10)

@Composable
private fun UpdatePreferencesPanel(
    autoCheckUpdates: Boolean,
    updateCheckFrequency: UpdateCheckFrequency,
    updateWifiOnly: Boolean,
    modifier: Modifier = Modifier,
    onAutoCheckUpdatesChange: (Boolean) -> Unit,
    onUpdateCheckFrequencyChange: (UpdateCheckFrequency) -> Unit,
    onUpdateWifiOnlyChange: (Boolean) -> Unit,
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

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        UpdateCheckFrequency.entries.forEach { frequency ->
                            val selected = updateCheckFrequency == frequency
                            FilterChip(
                                selected = selected,
                                onClick = { onUpdateCheckFrequencyChange(frequency) },
                                label = {
                                    Text(
                                        text = stringResource(frequency.labelRes),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                leadingIcon =
                                    if (selected) {
                                        {
                                            Icon(
                                                painter = painterResource(R.drawable.check),
                                                contentDescription = null,
                                                modifier = Modifier.size(FilterChipDefaults.IconSize),
                                            )
                                        }
                                    } else {
                                        null
                                    },
                            )
                        }
                    }
                }
            }
        }

        SegmentedListItem(
            onClick = { onUpdateWifiOnlyChange(!updateWifiOnly) },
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
                    iconRes = R.drawable.wifi,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            },
            trailingContent = {
                Switch(
                    checked = updateWifiOnly,
                    onCheckedChange = null,
                )
            },
            supportingContent = {
                Text(text = stringResource(R.string.update_wifi_only_desc))
            },
            content = {
                Text(text = stringResource(R.string.update_wifi_only))
            },
        )
    }
}

private val UpdateCheckFrequency.labelRes: Int
    get() =
        when (this) {
            UpdateCheckFrequency.DAILY -> R.string.update_frequency_daily
            UpdateCheckFrequency.EVERY_3_DAYS -> R.string.update_frequency_every_3_days
            UpdateCheckFrequency.WEEKLY -> R.string.update_frequency_weekly
            UpdateCheckFrequency.EVERY_2_WEEKS -> R.string.update_frequency_every_2_weeks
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
