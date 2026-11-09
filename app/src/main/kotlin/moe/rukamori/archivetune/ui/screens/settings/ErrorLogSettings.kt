/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package moe.rukamori.archivetune.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.flow.collectLatest
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.errorlog.ErrorType
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.PlayerAwareSnackbarHost
import moe.rukamori.archivetune.ui.component.PreferenceEntry
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.component.PreferenceGroupTitle
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.readableTreePath
import moe.rukamori.archivetune.viewmodels.ErrorLogArchiveViewModel

/**
 * Error log archive settings, reached from Experimental Settings → Debug Logs. Controls which
 * failures are stored in the database and how they are written to files.
 */
@Composable
fun ErrorLogSettings(
    navController: NavController,
    viewModel: ErrorLogArchiveViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val folderLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            uri?.let(viewModel::selectDirectory)
        }

    // The archive folder is not observable, so its file count would otherwise keep showing whatever
    // was true when the screen was first opened, even after the folder was emptied elsewhere.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshArchivedFiles()
    }

    LaunchedEffect(viewModel, context, snackbarHostState) {
        viewModel.messages.collectLatest { message ->
            snackbarHostState.showSnackbar(
                context.getString(message.messageResId, *message.formatArgs.toTypedArray()),
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.error_log_settings)) },
                navigationIcon = {
                    IconButton(
                        onClick = navController::navigateUp,
                        onLongClick = navController::backToMain,
                    ) {
                        Icon(painterResource(R.drawable.arrow_back), contentDescription = null)
                    }
                },
            )
        },
        snackbarHost = {
            PlayerAwareSnackbarHost(
                hostState = snackbarHostState,
                alreadyAppliedInsets = ScaffoldDefaults.contentWindowInsets,
            )
        },
    ) { innerPadding: PaddingValues ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .windowInsetsPadding(
                        LocalPlayerAwareWindowInsets.current.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                        ),
                    ).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PreferenceGroup(title = stringResource(R.string.error_log_storage)) {
                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.error_log_stored_errors)) },
                        description =
                            stringResource(
                                R.string.error_log_stored_errors_description,
                                settings.storedCount,
                            ),
                        icon = { Icon(painterResource(R.drawable.storage), null) },
                    )
                }

                item {
                    val description =
                        when {
                            !settings.permissionValid ->
                                stringResource(R.string.error_log_archive_permission_lost)

                            settings.hasDirectory ->
                                stringResource(
                                    R.string.error_log_archive_folder_selected,
                                    settings.archivedFileCount,
                                    settings.directoryUri?.readableTreePath(settings.directoryName).orEmpty(),
                                )

                            else -> stringResource(R.string.error_log_archive_folder_unselected)
                        }
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.error_log_archive_folder)) },
                        description = description,
                        icon = { Icon(painterResource(R.drawable.snippet_folder), null) },
                        trailingContent = {
                            Icon(painterResource(R.drawable.navigate_next), contentDescription = null)
                        },
                        onClick = { folderLauncher.launch(settings.directoryUri) },
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.error_log_auto_export)) },
                        description = stringResource(R.string.error_log_auto_export_description),
                        icon = { Icon(painterResource(R.drawable.download), null) },
                        checked = settings.autoExportEnabled,
                        onCheckedChange = viewModel::setAutoExportEnabled,
                        isEnabled = settings.hasDirectory,
                    )
                }

                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.error_log_export_now)) },
                        description = stringResource(R.string.error_log_export_now_description),
                        icon = { Icon(painterResource(R.drawable.backup), null) },
                        onClick = viewModel::exportNow,
                        // Kept enabled without a usable folder so the tap explains what is missing
                        // (no folder chosen, or its access revoked) instead of doing nothing.
                        isEnabled = settings.storedCount > 0,
                    )
                }

                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.error_log_clear_stored)) },
                        description = stringResource(R.string.error_log_clear_stored_description),
                        icon = { Icon(painterResource(R.drawable.delete), null) },
                        onClick = viewModel::clearStoredErrors,
                        isEnabled = settings.storedCount > 0,
                    )
                }
            }

            PreferenceGroupTitle(
                title = stringResource(R.string.error_log_types),
                modifier = Modifier.padding(horizontal = 26.dp),
            )
            Text(
                text = stringResource(R.string.error_log_types_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 46.dp),
            )

            PreferenceGroup {
                ErrorType.entries.forEach { type ->
                    item {
                        SwitchPreference(
                            title = { Text(stringResource(type.titleRes)) },
                            description = stringResource(type.descriptionRes),
                            icon = { Icon(painterResource(R.drawable.error), null) },
                            checked = type in settings.enabledTypes,
                            onCheckedChange = { enabled -> viewModel.setTypeEnabled(type, enabled) },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(SettingsDimensions.ScreenBottomPadding))
        }
    }
}
