/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.screens.settings

import android.text.format.DateUtils
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.google.common.collect.ImmutableList
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ai.AiModelOption
import moe.rukamori.archivetune.ai.AiProviderFailure
import moe.rukamori.archivetune.constants.AiApiValidationStatus
import moe.rukamori.archivetune.constants.AiProvider
import moe.rukamori.archivetune.ui.component.DefaultDialog
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.InfoLabel
import moe.rukamori.archivetune.ui.component.ListPreference
import moe.rukamori.archivetune.ui.component.PreferenceEntry
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.AppToast
import moe.rukamori.archivetune.viewmodels.AiIntegrationSettingsScreenState
import moe.rukamori.archivetune.viewmodels.AiIntegrationSettingsUiModel
import moe.rukamori.archivetune.viewmodels.AiIntegrationSettingsViewModel
import moe.rukamori.archivetune.viewmodels.AiSettingsEditorField
import moe.rukamori.archivetune.viewmodels.AiSettingsEditorUiModel

private enum class TestApiVisualState { Idle, Testing, Success, Failed }

// Providers that stay pinned to the end of the list, in this order, instead of being sorted by name.
private val PinnedAiProviders = listOf(AiProvider.CUSTOM, AiProvider.NONE)

private val AiProviderOptions =
    ImmutableList.of(
        AiProvider.GEMINI,
        AiProvider.CHATGPT,
        AiProvider.OPENROUTER,
        AiProvider.HUGGINGFACE,
        AiProvider.VERCEL,
        AiProvider.OPENCODE,
        AiProvider.OPENCODE_GO,
        AiProvider.ORCAROUTER,
        AiProvider.ANTHROPIC,
        AiProvider.MISTRAL,
        AiProvider.DEEPSEEK,
        AiProvider.ZAI,
        AiProvider.META,
        AiProvider.CUSTOM,
        AiProvider.NONE,
    )

/**
 * Providers ordered by their localized display name, with [PinnedAiProviders] (custom, none) kept
 * at the end. Resolving the labels through the current context keeps the ordering correct in every
 * locale, and it is recomputed only when the configuration changes.
 */
@Composable
private fun rememberSortedAiProviderOptions(): ImmutableList<AiProvider> {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) {
        val sortedNamed =
            AiProviderOptions
                .filterNot { it in PinnedAiProviders }
                .sortedBy { context.getString(it.labelResId()).lowercase() }
        ImmutableList.copyOf(sortedNamed + PinnedAiProviders)
    }
}

@Composable
fun AiIntegrationSettings(
    navController: NavController,
    viewModel: AiIntegrationSettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val screenState by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel, context) {
        viewModel.events.collect { messageResId ->
            AppToast.show(context, context.getString(messageResId), Toast.LENGTH_SHORT)
        }
    }

    when (val state = screenState) {
        AiIntegrationSettingsScreenState.Loading -> AiIntegrationLoadingState()
        AiIntegrationSettingsScreenState.Empty -> Unit
        is AiIntegrationSettingsScreenState.Error -> AiIntegrationErrorState(state.messageResId)
        is AiIntegrationSettingsScreenState.Success -> {
            AiIntegrationSettingsContent(
                model = state.model,
                onProviderSelected = viewModel::selectProvider,
                onAutoSwitchChanged = viewModel::setAutoSwitchOnError,
                onOpenEditor = viewModel::openEditor,
                onEditorValueChange = viewModel::updateEditorValue,
                onDismissEditor = viewModel::dismissEditor,
                onSaveEditor = viewModel::saveEditor,
                onOpenModelPicker = viewModel::openModelPicker,
                onDismissModelPicker = viewModel::dismissModelPicker,
                onModelSearchQueryChange = viewModel::updateModelSearchQuery,
                onModelSelected = viewModel::selectModel,
                onFetchModels = viewModel::fetchModels,
                onTestApi = viewModel::testApi,
                onDismissApiTestError = viewModel::dismissApiTestError,
                onShowProviderError = viewModel::showProviderError,
                onDismissProviderError = viewModel::dismissProviderError,
                onClearProviderError = viewModel::clearProviderError,
            )
        }
    }

    AiIntegrationTopAppBar(navController)
}

@Composable
private fun AiIntegrationSettingsContent(
    model: AiIntegrationSettingsUiModel,
    onProviderSelected: (AiProvider) -> Unit,
    onAutoSwitchChanged: (Boolean) -> Unit,
    onOpenEditor: (AiSettingsEditorField) -> Unit,
    onEditorValueChange: (String) -> Unit,
    onDismissEditor: () -> Unit,
    onSaveEditor: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onDismissModelPicker: () -> Unit,
    onModelSearchQueryChange: (String) -> Unit,
    onModelSelected: (String) -> Unit,
    onFetchModels: () -> Unit,
    onTestApi: () -> Unit,
    onDismissApiTestError: () -> Unit,
    onShowProviderError: (AiProvider) -> Unit,
    onDismissProviderError: () -> Unit,
    onClearProviderError: (AiProvider) -> Unit,
) {
    model.apiTestError?.let { details ->
        AiApiTestErrorDialog(
            details = details,
            onClose = onDismissApiTestError,
        )
    }

    model.shownProviderError?.let { provider ->
        model.failedProviders[provider]?.let { failure ->
            AiApiTestErrorDialog(
                title = stringResource(R.string.ai_provider_last_error),
                details = failure.detailsText(provider.label()),
                onClose = onDismissProviderError,
                onClear = { onClearProviderError(provider) },
            )
        }
    }

    if (model.editor.visible) {
        AiSettingsEditorDialog(
            editor = model.editor,
            onValueChange = onEditorValueChange,
            onDismiss = onDismissEditor,
            onSave = onSaveEditor,
        )
    }

    Column(
        Modifier
            .windowInsetsPadding(LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .verticalScroll(rememberScrollState())
            .padding(bottom = SettingsDimensions.ScreenBottomPadding),
    ) {
        Spacer(
            Modifier.windowInsetsPadding(
                LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Top),
            ),
        )

        PreferenceGroup(title = stringResource(R.string.ai_provider_settings)) {
            item {
                ListPreference(
                    title = { Text(stringResource(R.string.ai_provider)) },
                    description = stringResource(R.string.ai_provider_desc),
                    icon = { Icon(painterResource(R.drawable.auto_awesome), null) },
                    selectedValue = model.provider,
                    values = rememberSortedAiProviderOptions(),
                    valueText = { it.label() },
                    onValueSelected = onProviderSelected,
                    // Providers already set up (API key and model, plus endpoint for custom) are
                    // marked, so it is clear which ones can be switched to right away.
                    // An error icon is shown when the last request to a provider failed.
                    valueTrailingContent = { provider, selected ->
                        val hasFailed = provider in model.failedProviders
                        val isConfigured = provider in model.configuredProviders
                        if (hasFailed || isConfigured) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (hasFailed) {
                                    Icon(
                                        painter = painterResource(R.drawable.error),
                                        contentDescription = stringResource(R.string.ai_provider_last_error),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                                if (isConfigured) {
                                    Icon(
                                        painter = painterResource(R.drawable.check_circle),
                                        contentDescription = stringResource(R.string.ai_provider_configured),
                                        tint = if (selected) LocalContentColor.current else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            }
                        }
                    },
                    // The selected provider is already highlighted; a selection check next to the
                    // "configured" marker would be ambiguous.
                    showSelectionCheck = false,
                )
            }

            item(visible = model.provider == AiProvider.CUSTOM) {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.ai_custom_endpoint)) },
                    description =
                        model.customEndpoint.ifBlank { stringResource(R.string.ai_custom_endpoint_desc) },
                    icon = { Icon(painterResource(R.drawable.website), null) },
                    onClick = { onOpenEditor(AiSettingsEditorField.CUSTOM_ENDPOINT) },
                )
            }

            item {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.ai_api_key)) },
                    description =
                        if (model.apiKey.isBlank()) {
                            stringResource(R.string.ai_api_key_missing)
                        } else {
                            stringResource(R.string.ai_api_key_configured)
                        },
                    icon = { Icon(painterResource(R.drawable.token), null) },
                    onClick = { onOpenEditor(AiSettingsEditorField.API_KEY) },
                    isEnabled = model.provider != AiProvider.NONE,
                )
            }

            item(visible = model.provider != AiProvider.NONE) {
                ModelPickerPreference(
                    selectedModel = model.activeModel,
                    availableModels = model.availableModels,
                    filteredModels = model.modelPicker.filteredModels,
                    searchQuery = model.modelPicker.searchQuery,
                    showSheet = model.modelPicker.visible,
                    isFetching = model.isFetchingModels,
                    isEnabled = model.canUseModelPicker,
                    canFetch = model.canFetchModels,
                    needsCustomEndpoint =
                        model.provider == AiProvider.CUSTOM && model.customEndpoint.isBlank(),
                    onShowSheet = onOpenModelPicker,
                    onDismissSheet = onDismissModelPicker,
                    onSearchQueryChange = onModelSearchQueryChange,
                    onModelSelected = onModelSelected,
                    onFetch = onFetchModels,
                )
            }

            // Endpoints that do not expose `/models` still need a way to name the model.
            item(visible = model.provider == AiProvider.CUSTOM) {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.ai_model_manual)) },
                    description =
                        model.customModel.ifBlank { stringResource(R.string.ai_model_not_selected) },
                    icon = { Icon(painterResource(R.drawable.edit), null) },
                    onClick = { onOpenEditor(AiSettingsEditorField.CUSTOM_MODEL) },
                )
            }

            item {
                val testVisualState =
                    when {
                        model.isTesting -> TestApiVisualState.Testing
                        model.validationStatus == AiApiValidationStatus.SUCCESS -> TestApiVisualState.Success
                        model.validationStatus == AiApiValidationStatus.FAILED -> TestApiVisualState.Failed
                        else -> TestApiVisualState.Idle
                    }
                PreferenceEntry(
                    title = { Text(stringResource(R.string.ai_test_api)) },
                    icon = {
                        AnimatedContent(
                            targetState = testVisualState,
                            transitionSpec = {
                                (
                                    scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)) +
                                        fadeIn(tween(200))
                                ) togetherWith
                                    (scaleOut(tween(100)) + fadeOut(tween(100)))
                            },
                            label = "testApiIcon",
                        ) { state ->
                            when (state) {
                                TestApiVisualState.Success -> {
                                    Icon(painterResource(R.drawable.done), null)
                                }

                                TestApiVisualState.Failed -> {
                                    Icon(painterResource(R.drawable.error), null, tint = MaterialTheme.colorScheme.error)
                                }

                                else -> {
                                    Icon(painterResource(R.drawable.sync), null)
                                }
                            }
                        }
                    },
                    content = {
                        Spacer(Modifier.height(2.dp))
                        AnimatedContent(
                            targetState = testVisualState,
                            transitionSpec = {
                                (slideInVertically { -it } + fadeIn(tween(250))) togetherWith
                                    (slideOutVertically { it } + fadeOut(tween(150)))
                            },
                            label = "testApiDesc",
                        ) { state ->
                            Text(
                                text =
                                    when (state) {
                                        TestApiVisualState.Testing -> stringResource(R.string.ai_api_testing)
                                        else -> model.validationStatus.label()
                                    },
                                style = MaterialTheme.typography.bodyMedium,
                                color =
                                    when (state) {
                                        TestApiVisualState.Success -> MaterialTheme.colorScheme.primary
                                        TestApiVisualState.Failed -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                            )
                        }
                        model.errorMessage?.let { message ->
                            Spacer(Modifier.height(10.dp))
                            AiErrorHintRow(message = message)
                        }
                    },
                    trailingContent = {
                        AnimatedContent(
                            targetState = model.isTesting,
                            transitionSpec = {
                                (scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) + fadeIn(tween(200))) togetherWith
                                    (scaleOut(tween(150)) + fadeOut(tween(150)))
                            },
                            label = "testApiTrailing",
                        ) { isTesting ->
                            if (isTesting) {
                                CircularWavyProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                        }
                    },
                    onClick = onTestApi,
                    isEnabled = model.canTestApi,
                )
            }

            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.ai_auto_switch)) },
                    description = stringResource(R.string.ai_auto_switch_desc),
                    icon = { Icon(painterResource(R.drawable.sync), null) },
                    // With "none (disabled)" AI is off, so there is nothing to switch between: the
                    // option is shown unchecked and cannot be turned on.
                    checked = model.autoSwitchOnError && model.canAutoSwitch,
                    onCheckedChange = onAutoSwitchChanged,
                    isEnabled = model.canAutoSwitch,
                )
            }
        }

        // What the error icons in the provider list stand for: one entry per provider whose last
        // request failed, with a summary and the time; tapping it opens the full error.
        PreferenceGroup(title = stringResource(R.string.ai_provider_last_error)) {
            model.failedProviders.forEach { (provider, failure) ->
                item {
                    PreferenceEntry(
                        title = { Text(provider.label()) },
                        description = failure.summaryText(),
                        icon = {
                            Icon(
                                painter = painterResource(R.drawable.error),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                        onClick = { onShowProviderError(provider) },
                    )
                }
            }
        }

        PreferenceGroup(title = stringResource(R.string.ai_translation_settings)) {
            item {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.ai_custom_prompt)) },
                    description =
                        if (model.customPrompt.isBlank()) {
                            stringResource(R.string.ai_custom_prompt_desc)
                        } else {
                            stringResource(R.string.ai_api_key_configured)
                        },
                    icon = { Icon(painterResource(R.drawable.edit), null) },
                    onClick = { onOpenEditor(AiSettingsEditorField.CUSTOM_PROMPT) },
                )
            }
        }

        PreferenceGroup(title = stringResource(R.string.ai_usage_title)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    InfoLabel(text = stringResource(R.string.ai_usage_lyrics))
                    InfoLabel(text = stringResource(R.string.ai_usage_mixes))
                }
            }
        }
    }
}

@Composable
private fun AiIntegrationTopAppBar(navController: NavController) {
    TopAppBar(
        title = { Text(stringResource(R.string.settings_ai_features_title)) },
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
    )
}

@Composable
private fun AiApiTestErrorDialog(
    details: String,
    onClose: () -> Unit,
    title: String = stringResource(R.string.ai_api_test_failed),
    onClear: (() -> Unit)? = null,
) {
    val scrollState = rememberScrollState()
    val dialogModifier = remember { Modifier.widthIn(max = 760.dp).fillMaxWidth() }
    val detailsModifier = remember { Modifier.fillMaxWidth() }
    val textModifier =
        remember(scrollState) {
            Modifier.verticalScroll(scrollState).padding(16.dp)
        }

    DefaultDialog(
        onDismiss = onClose,
        modifier = dialogModifier,
        constrainContentHeight = true,
        icon = {
            Icon(
                painter = painterResource(R.drawable.error),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(24.dp),
            )
        },
        title = { Text(title) },
        buttons = {
            if (onClear != null) {
                TextButton(onClick = onClear, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.clear))
                }
            }
            TextButton(onClick = onClose, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(android.R.string.ok))
            }
        },
    ) {
        Surface(
            modifier = detailsModifier.weight(1f, fill = false),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            SelectionContainer(modifier = textModifier) {
                Text(
                    text = details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

@Composable
private fun AiSettingsEditorDialog(
    editor: AiSettingsEditorUiModel,
    onValueChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    val field = editor.field ?: return
    val isCustomPrompt = field == AiSettingsEditorField.CUSTOM_PROMPT
    val titleResId =
        when (field) {
            AiSettingsEditorField.API_KEY -> R.string.ai_api_key
            AiSettingsEditorField.CUSTOM_ENDPOINT -> R.string.ai_custom_endpoint
            AiSettingsEditorField.CUSTOM_MODEL -> R.string.ai_model
            AiSettingsEditorField.CUSTOM_PROMPT -> R.string.ai_custom_prompt
        }
    val iconResId =
        when (field) {
            AiSettingsEditorField.API_KEY -> R.drawable.token
            AiSettingsEditorField.CUSTOM_ENDPOINT -> R.drawable.website
            AiSettingsEditorField.CUSTOM_MODEL -> R.drawable.auto_awesome
            AiSettingsEditorField.CUSTOM_PROMPT -> R.drawable.edit
        }
    val visualTransformation =
        remember(field) {
            if (field == AiSettingsEditorField.API_KEY) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            }
        }
    val keyboardOptions =
        remember(field) {
            KeyboardOptions(
                capitalization =
                    if (isCustomPrompt) {
                        KeyboardCapitalization.Sentences
                    } else {
                        KeyboardCapitalization.None
                    },
                imeAction = if (isCustomPrompt) ImeAction.Default else ImeAction.Done,
            )
        }

    DefaultDialog(
        onDismiss = onDismiss,
        icon = { Icon(painterResource(iconResId), contentDescription = null) },
        title = { Text(stringResource(titleResId)) },
        buttons = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(android.R.string.cancel))
            }
            TextButton(
                enabled = editor.canSave,
                onClick = onSave,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.save))
            }
        },
    ) {
        OutlinedTextField(
            value = editor.value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = !isCustomPrompt,
            minLines = if (isCustomPrompt) 4 else 1,
            maxLines = if (isCustomPrompt) 8 else 1,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            label = { Text(stringResource(titleResId)) },
            supportingText =
                when (field) {
                    AiSettingsEditorField.CUSTOM_PROMPT -> {
                        { Text(stringResource(R.string.ai_custom_prompt_desc)) }
                    }

                    AiSettingsEditorField.CUSTOM_ENDPOINT -> {
                        { Text(stringResource(R.string.ai_custom_endpoint_desc)) }
                    }

                    else -> null
                },
        )
    }
}

@Composable
private fun AiIntegrationLoadingState() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(LocalPlayerAwareWindowInsets.current),
        contentAlignment = Alignment.Center,
    ) {
        CircularWavyProgressIndicator()
    }
}

@Composable
private fun AiIntegrationErrorState(messageResId: Int) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
                .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(messageResId),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun AiProvider.label(): String = stringResource(labelResId())

@StringRes
private fun AiProvider.labelResId(): Int =
    when (this) {
        AiProvider.CHATGPT -> R.string.ai_provider_openai
        AiProvider.GEMINI -> R.string.ai_provider_gemini
        AiProvider.OPENROUTER -> R.string.ai_provider_openrouter
        AiProvider.HUGGINGFACE -> R.string.ai_provider_huggingface
        AiProvider.VERCEL -> R.string.ai_provider_vercel
        AiProvider.OPENCODE -> R.string.ai_provider_opencode
        AiProvider.OPENCODE_GO -> R.string.ai_provider_opencode_go
        AiProvider.ORCAROUTER -> R.string.ai_provider_orcarouter
        AiProvider.ANTHROPIC -> R.string.ai_provider_anthropic
        AiProvider.MISTRAL -> R.string.ai_provider_mistral
        AiProvider.DEEPSEEK -> R.string.ai_provider_deepseek
        AiProvider.ZAI -> R.string.ai_provider_zai
        AiProvider.META -> R.string.ai_provider_meta
        AiProvider.CUSTOM -> R.string.ai_provider_custom
        AiProvider.NONE -> R.string.ai_provider_none
    }

@Composable
private fun AiApiValidationStatus.label(): String =
    when (this) {
        AiApiValidationStatus.UNKNOWN -> stringResource(R.string.ai_api_status_unknown)
        AiApiValidationStatus.SUCCESS -> stringResource(R.string.ai_api_status_success)
        AiApiValidationStatus.FAILED -> stringResource(R.string.ai_api_status_failed)
    }

private const val MaxFailureSummaryLength = 140

/** First line of the error, shortened, with how long ago it happened on a second line. */
@Composable
private fun AiProviderFailure.summaryText(): String {
    val summary =
        remember(message) {
            val firstLine =
                message
                    .lineSequence()
                    .firstOrNull { it.isNotBlank() }
                    ?.replace(Regex("\\s+"), " ")
                    ?.trim()
                    .orEmpty()
            if (firstLine.length <= MaxFailureSummaryLength) {
                firstLine
            } else {
                firstLine.take(MaxFailureSummaryLength).trimEnd() + "…"
            }
        }
    val relativeTime =
        remember(timestampMillis) {
            timestampMillis?.let {
                DateUtils
                    .getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                    .toString()
            }
        }
    return if (relativeTime == null) summary else "$summary\n$relativeTime"
}

/** Provider, model and time of the failure, followed by the full recorded error. */
@Composable
private fun AiProviderFailure.detailsText(providerLabel: String): String {
    val context = LocalContext.current
    return remember(this, providerLabel, context) {
        val time =
            timestampMillis?.let {
                DateUtils.formatDateTime(
                    context,
                    it,
                    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
                )
            }
        val header =
            listOfNotNull(providerLabel, model.takeIf(String::isNotBlank), time)
                .joinToString(separator = "\n")
        "$header\n\n$message"
    }
}

@Composable
private fun AiErrorHintRow(message: String) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.errorContainer)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            painter = painterResource(R.drawable.error),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ModelPickerPreference(
    selectedModel: String,
    availableModels: ImmutableList<AiModelOption>,
    filteredModels: ImmutableList<AiModelOption>,
    searchQuery: String,
    showSheet: Boolean,
    isFetching: Boolean,
    isEnabled: Boolean,
    canFetch: Boolean,
    needsCustomEndpoint: Boolean = false,
    onShowSheet: () -> Unit,
    onDismissSheet: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onModelSelected: (String) -> Unit,
    onFetch: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val description =
        when {
            isFetching && availableModels.isEmpty() -> stringResource(R.string.ai_model_loading)
            // A remembered selection is shown even before the list is re-fetched, so switching
            // back to a provider surfaces its last used model instead of a generic hint.
            selectedModel.isNotBlank() ->
                availableModels.firstOrNull { it.id == selectedModel }?.displayName ?: selectedModel

            needsCustomEndpoint -> stringResource(R.string.ai_model_endpoint_required)
            !canFetch -> stringResource(R.string.ai_model_api_key_required)
            availableModels.isEmpty() -> stringResource(R.string.ai_model_fetch_hint)
            else -> stringResource(R.string.ai_model_not_selected)
        }

    if (showSheet) {
        ModalBottomSheet(
            onDismissRequest = onDismissSheet,
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Text(
                text = stringResource(R.string.ai_model),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                modifier =
                    Modifier
                        .padding(horizontal = 26.dp)
                        .padding(top = 18.dp, bottom = 22.dp),
            )
            SearchBar(
                inputField = {
                    SearchBarDefaults.InputField(
                        query = searchQuery,
                        onQueryChange = onSearchQueryChange,
                        onSearch = {},
                        expanded = false,
                        onExpandedChange = {},
                        placeholder = { Text(stringResource(R.string.ai_model_search)) },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(R.drawable.search),
                                contentDescription = null,
                            )
                        },
                        trailingIcon =
                            if (searchQuery.isNotBlank()) {
                                {
                                    androidx.compose.material3.IconButton(
                                        onClick = { onSearchQueryChange("") },
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.close),
                                            contentDescription = stringResource(R.string.clear),
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                    )
                },
                expanded = false,
                onExpandedChange = {},
                windowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 26.dp)
                        .padding(bottom = 18.dp),
            ) {}
            LazyColumn(
                contentPadding = PaddingValues(start = 26.dp, end = 26.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp),
            ) {
                if (filteredModels.isEmpty()) {
                    item(key = "empty", contentType = "empty") {
                        Text(
                            text = stringResource(R.string.ai_model_no_results),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 28.dp),
                        )
                    }
                }
                items(
                    items = filteredModels,
                    key = { it.id },
                    contentType = { "model" },
                ) { model ->
                    val id = model.id
                    val displayName = model.displayName
                    val selected = id == selectedModel
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.extraLarge)
                                .background(
                                    if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                ).selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = { onModelSelected(id) },
                                ).padding(horizontal = 24.dp, vertical = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color =
                                    if (selected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                            )
                            if (displayName != id) {
                                Text(
                                    text = id,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color =
                                        if (selected) {
                                            MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.78f)
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    PreferenceEntry(
        title = { Text(stringResource(R.string.ai_model)) },
        description = description,
        icon = { Icon(painterResource(R.drawable.auto_awesome), null) },
        trailingContent = {
            if (isFetching) {
                CircularWavyProgressIndicator(modifier = Modifier.size(24.dp))
            } else {
                FilledTonalIconButton(
                    onClick = onFetch,
                    enabled = canFetch,
                ) {
                    Icon(
                        painterResource(R.drawable.sync),
                        contentDescription = stringResource(R.string.ai_fetch_models),
                    )
                }
            }
        },
        onClick = if (isEnabled && availableModels.isNotEmpty()) onShowSheet else null,
        isEnabled = isEnabled,
    )
}
