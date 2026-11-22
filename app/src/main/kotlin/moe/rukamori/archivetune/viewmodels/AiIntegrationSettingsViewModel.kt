/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.common.collect.ImmutableList
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ai.AiIntegrationSettingsData
import moe.rukamori.archivetune.ai.AiModelOption
import moe.rukamori.archivetune.ai.AiProviderFailure
import moe.rukamori.archivetune.ai.AiServiceConfig
import moe.rukamori.archivetune.ai.FetchAiModelsUseCase
import moe.rukamori.archivetune.ai.ObserveAiIntegrationSettingsUseCase
import moe.rukamori.archivetune.ai.TestAiIntegrationUseCase
import moe.rukamori.archivetune.ai.UpdateAiIntegrationSettingsUseCase
import moe.rukamori.archivetune.ai.aiFailureMessage
import moe.rukamori.archivetune.ai.reportAiFailure
import moe.rukamori.archivetune.constants.AiApiValidationStatus
import moe.rukamori.archivetune.constants.AiProvider
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

sealed interface AiIntegrationSettingsScreenState {
    data object Loading : AiIntegrationSettingsScreenState

    data class Success(
        val model: AiIntegrationSettingsUiModel,
    ) : AiIntegrationSettingsScreenState

    data object Empty : AiIntegrationSettingsScreenState

    data class Error(
        @StringRes val messageResId: Int,
    ) : AiIntegrationSettingsScreenState
}

enum class AiSettingsEditorField {
    API_KEY,
    CUSTOM_ENDPOINT,
    CUSTOM_MODEL,
    CUSTOM_PROMPT,
}

@Immutable
data class AiSettingsEditorUiModel(
    val field: AiSettingsEditorField? = null,
    val value: String = "",
    val canSave: Boolean = false,
) {
    val visible: Boolean
        get() = this.field != null
}

@Immutable
data class AiModelPickerUiModel(
    val visible: Boolean = false,
    val searchQuery: String = "",
    val filteredModels: ImmutableList<AiModelOption> = ImmutableList.of(),
)

@Immutable
data class AiIntegrationSettingsUiModel(
    val provider: AiProvider,
    val apiKey: String,
    val customEndpoint: String,
    val validationStatus: AiApiValidationStatus,
    val selectedModel: String,
    val customModel: String,
    val customPrompt: String,
    val autoSwitchOnError: Boolean,
    val availableModels: ImmutableList<AiModelOption>,
    val isTesting: Boolean,
    val isFetchingModels: Boolean,
    val errorMessage: String?,
    val editor: AiSettingsEditorUiModel,
    val modelPicker: AiModelPickerUiModel,
    val apiTestError: String? = null,
    /** Providers already set up (key, model, endpoint where needed); marked in the provider list. */
    val configuredProviders: Set<AiProvider> = emptySet(),
    /**
     * Providers whose last AI request failed. The error icon is shown next to them in the provider
     * list, and the failure is listed on the screen, until a successful request or connection
     * test, a change to the provider's setup, or the user clears the record.
     */
    val failedProviders: Map<AiProvider, AiProviderFailure> = emptyMap(),
    /** Provider whose recorded failure is open in the details dialog, if any. */
    val shownProviderError: AiProvider? = null,
) {
    /** Auto-switching has nothing to switch from while AI is turned off with "none (disabled)". */
    val canAutoSwitch: Boolean
        get() = provider != AiProvider.NONE

    /** Custom providers keep their model in [customModel]; every other provider uses [selectedModel]. */
    val activeModel: String
        get() = if (provider == AiProvider.CUSTOM) customModel else selectedModel

    private val hasEndpoint: Boolean
        get() = provider != AiProvider.CUSTOM || customEndpoint.isNotBlank()

    val canUseModelPicker: Boolean
        get() =
            provider != AiProvider.NONE &&
                apiKey.isNotBlank() &&
                hasEndpoint

    val canFetchModels: Boolean
        get() = canUseModelPicker && !isFetchingModels

    val canTestApi: Boolean
        get() =
            provider != AiProvider.NONE &&
                apiKey.isNotBlank() &&
                hasEndpoint &&
                activeModel.isNotBlank() &&
                !isTesting
}

@Immutable
private data class AiIntegrationTransientState(
    val availableModels: ImmutableList<AiModelOption> = ImmutableList.of(),
    val isTesting: Boolean = false,
    val isFetchingModels: Boolean = false,
    val errorMessage: String? = null,
    val apiTestError: String? = null,
    val editor: AiSettingsEditorUiModel = AiSettingsEditorUiModel(),
    val modelPickerVisible: Boolean = false,
    val modelSearchQuery: String = "",
    val shownProviderError: AiProvider? = null,
)

private const val MaxInlineErrorLength = 140

@HiltViewModel
class AiIntegrationSettingsViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        observeSettings: ObserveAiIntegrationSettingsUseCase,
        private val updateSettings: UpdateAiIntegrationSettingsUseCase,
        private val fetchAiModels: FetchAiModelsUseCase,
        private val testAiIntegration: TestAiIntegrationUseCase,
    ) : ViewModel() {
        private val transientState = MutableStateFlow(AiIntegrationTransientState())
        private val _events = MutableSharedFlow<Int>()
        val events: SharedFlow<Int> = _events.asSharedFlow()
        private var fetchModelsJob: Job? = null
        private var testApiJob: Job? = null
        private val fetchModelsRequestId = AtomicInteger()

        val state: StateFlow<AiIntegrationSettingsScreenState> =
            combine(observeSettings(), transientState) { settings, transient ->
                val screenState: AiIntegrationSettingsScreenState =
                    AiIntegrationSettingsScreenState.Success(settings.toUiModel(transient))
                screenState
            }.catch { throwable ->
                if (throwable is CancellationException) throw throwable
                reportAiFailure(operation = "settings load", throwable = throwable)
                emit(AiIntegrationSettingsScreenState.Error(R.string.error_unknown))
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = AiIntegrationSettingsScreenState.Loading,
            )

        fun selectProvider(provider: AiProvider) {
            val model = currentModel() ?: return
            if (model.provider != provider) {
                clearAvailableModels()
            }
            updateSetting { updateSettings.setProvider(provider) }
        }

        fun openEditor(field: AiSettingsEditorField) {
            val model = currentModel() ?: return
            val value =
                when (field) {
                    AiSettingsEditorField.API_KEY -> model.apiKey
                    AiSettingsEditorField.CUSTOM_ENDPOINT -> model.customEndpoint
                    AiSettingsEditorField.CUSTOM_MODEL -> model.customModel
                    AiSettingsEditorField.CUSTOM_PROMPT -> model.customPrompt
                }
            transientState.update { state ->
                state.copy(editor = editorModel(field = field, value = value))
            }
        }

        fun updateEditorValue(value: String) {
            transientState.update { state ->
                val field = state.editor.field ?: return@update state
                state.copy(
                    editor = editorModel(field = field, value = value),
                    errorMessage = null,
                )
            }
        }

        fun dismissEditor() {
            transientState.update { it.copy(editor = AiSettingsEditorUiModel()) }
        }

        fun saveEditor() {
            val editor = transientState.value.editor
            val field = editor.field ?: return
            if (!editor.canSave) return
            dismissEditor()
            when (field) {
                AiSettingsEditorField.API_KEY -> {
                    clearAvailableModels()
                    updateSetting { updateSettings.setApiKey(editor.value) }
                }

                AiSettingsEditorField.CUSTOM_ENDPOINT -> {
                    clearAvailableModels()
                    updateSetting { updateSettings.setCustomEndpoint(editor.value) }
                }

                AiSettingsEditorField.CUSTOM_MODEL -> {
                    updateSetting { updateSettings.setCustomModel(editor.value) }
                }

                AiSettingsEditorField.CUSTOM_PROMPT -> {
                    updateSetting { updateSettings.setCustomPrompt(editor.value) }
                }
            }
        }

        fun openModelPicker() {
            val model = currentModel() ?: return
            if (model.canUseModelPicker && model.availableModels.isNotEmpty()) {
                transientState.update {
                    it.copy(modelPickerVisible = true, modelSearchQuery = "")
                }
            }
        }

        fun dismissModelPicker() {
            transientState.update {
                it.copy(modelPickerVisible = false, modelSearchQuery = "")
            }
        }

        fun updateModelSearchQuery(value: String) {
            transientState.update { it.copy(modelSearchQuery = value) }
        }

        fun selectModel(modelId: String) {
            val provider = currentModel()?.provider ?: return
            // The listing is the only place the advertised completion limit exists, so it is captured
            // here and persisted alongside the id. Reading it back at request time would mean
            // refetching the whole model list on every call.
            val maxOutputTokens =
                transientState.value.availableModels
                    .firstOrNull { it.id == modelId }
                    ?.maxOutputTokens
            dismissModelPicker()
            updateSetting {
                if (provider == AiProvider.CUSTOM) {
                    updateSettings.setCustomModel(modelId)
                } else {
                    updateSettings.setSelectedModel(modelId, maxOutputTokens)
                }
            }
        }

        fun fetchModels() {
            if (fetchModelsJob?.isActive == true) return
            val model = currentModel() ?: return
            if (!model.canFetchModels) return
            val requestId = fetchModelsRequestId.incrementAndGet()
            val config =
                AiServiceConfig(
                    provider = model.provider,
                    apiKey = model.apiKey,
                    customEndpoint = model.customEndpoint,
                    model = "",
                )
            fetchModelsJob =
                viewModelScope.launch(Dispatchers.IO) {
                    transientState.update {
                        it.copy(
                            isFetchingModels = true,
                            errorMessage = null,
                            availableModels = ImmutableList.of(),
                        )
                    }
                    try {
                        val models = ImmutableList.copyOf(fetchAiModels(config))
                        if (requestId == fetchModelsRequestId.get()) {
                            transientState.update { it.copy(availableModels = models) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        reportAiFailure(operation = "model discovery", throwable = e)
                        if (requestId == fetchModelsRequestId.get()) {
                            val fallback = context.getString(R.string.ai_model_fetch_failed)
                            transientState.update {
                                it.copy(
                                    errorMessage = e.shortMessage(R.string.ai_model_fetch_failed),
                                    // Model discovery has the same failure modes as a connection
                                    // test — wrong key, wrong endpoint, model not served — so it
                                    // gets the same full-detail dialog instead of a clipped line.
                                    apiTestError = e.aiFailureMessage(fallback),
                                )
                            }
                        }
                    } finally {
                        if (requestId == fetchModelsRequestId.get()) {
                            transientState.update { it.copy(isFetchingModels = false) }
                            fetchModelsJob = null
                        }
                    }
                }
        }

        fun testApi() {
            if (testApiJob?.isActive == true || currentModel()?.canTestApi != true) return
            transientState.update {
                it.copy(isTesting = true, errorMessage = null, apiTestError = null)
            }
            testApiJob =
                viewModelScope.launch(Dispatchers.IO) {
                    try {
                        testAiIntegration()
                        _events.emit(R.string.ai_api_connected)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        reportAiFailure(operation = "connection test", throwable = e)
                        val details = e.apiTestErrorDetails()
                        transientState.update {
                            it.copy(apiTestError = details)
                        }
                    } finally {
                        transientState.update { it.copy(isTesting = false) }
                        testApiJob = null
                    }
                }
        }

        fun dismissApiTestError() {
            transientState.update { it.copy(apiTestError = null) }
        }

        fun showProviderError(provider: AiProvider) {
            transientState.update { it.copy(shownProviderError = provider) }
        }

        fun dismissProviderError() {
            transientState.update { it.copy(shownProviderError = null) }
        }

        fun clearProviderError(provider: AiProvider) {
            dismissProviderError()
            updateSetting { updateSettings.clearProviderError(provider) }
        }

        fun setAutoSwitchOnError(enabled: Boolean) {
            // Disabled in the UI while the provider is "none (disabled)"; guard the call as well.
            if (enabled && currentModel()?.canAutoSwitch == false) return
            updateSetting { updateSettings.setAutoSwitchOnError(enabled) }
        }

        private fun clearAvailableModels() {
            fetchModelsRequestId.incrementAndGet()
            fetchModelsJob?.cancel()
            fetchModelsJob = null
            transientState.update {
                it.copy(
                    availableModels = ImmutableList.of(),
                    isFetchingModels = false,
                    modelPickerVisible = false,
                    modelSearchQuery = "",
                    errorMessage = null,
                )
            }
        }

        private fun updateSetting(update: suspend () -> Unit) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    update()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reportAiFailure(operation = "settings update", throwable = e)
                    transientState.update {
                        it.copy(errorMessage = e.shortMessage(R.string.error_unknown))
                    }
                }
            }
        }

        private fun currentModel(): AiIntegrationSettingsUiModel? =
            (state.value as? AiIntegrationSettingsScreenState.Success)?.model

        private fun editorModel(
            field: AiSettingsEditorField,
            value: String,
        ): AiSettingsEditorUiModel =
            AiSettingsEditorUiModel(
                field = field,
                value = value,
                canSave =
                    when (field) {
                        AiSettingsEditorField.API_KEY,
                        AiSettingsEditorField.CUSTOM_MODEL,
                        -> value.isNotBlank()

                        AiSettingsEditorField.CUSTOM_ENDPOINT ->
                            value.startsWith("https://") || value.startsWith("http://")

                        AiSettingsEditorField.CUSTOM_PROMPT -> true
                    },
            )

        private fun Throwable.shortMessage(@StringRes fallbackResId: Int): String {
            val fallback = context.getString(fallbackResId)
            val raw = localizedMessage?.takeIf { it.isNotBlank() } ?: fallback
            val message =
                raw
                    .lineSequence()
                    .firstOrNull { it.isNotBlank() }
                    ?.replace(Regex("\\s+"), " ")
                    ?.trim()
                    .orEmpty()
                    .ifBlank { fallback }
                    .removePrefix("AI API failed ")
                    .replace(Regex("^\\((\\d{3})\\):\\s*"), "HTTP $1: ")
            return if (message.length <= MaxInlineErrorLength) {
                message
            } else {
                message.take(MaxInlineErrorLength).trimEnd() + "..."
            }
        }

        private fun Throwable.apiTestErrorDetails(): String =
            generateSequence(this) { it.cause }
                .take(10)
                .distinct()
                .joinToString(separator = "\n\n") { throwable ->
                    val name = throwable.javaClass.simpleName.ifBlank { throwable.javaClass.name }
                    val message = throwable.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: context.getString(R.string.ai_api_test_failed)
                    "$name: $message"
                }
    }

private fun AiIntegrationSettingsData.toUiModel(
    transient: AiIntegrationTransientState,
): AiIntegrationSettingsUiModel {
    val query = transient.modelSearchQuery.trim()
    val filteredModels =
        if (query.isBlank()) {
            transient.availableModels
        } else {
            ImmutableList.copyOf(
                transient.availableModels.filter { model ->
                    model.displayName.contains(query, ignoreCase = true) ||
                        model.id.contains(query, ignoreCase = true)
                },
            )
        }
    return AiIntegrationSettingsUiModel(
        provider = provider,
        apiKey = apiKey,
        customEndpoint = customEndpoint,
        validationStatus = validationStatus,
        selectedModel = selectedModel,
        customModel = customModel,
        customPrompt = customPrompt,
        autoSwitchOnError = autoSwitchOnError,
        availableModels = transient.availableModels,
        isTesting = transient.isTesting,
        isFetchingModels = transient.isFetchingModels,
        errorMessage = transient.errorMessage,
        apiTestError = transient.apiTestError,
        configuredProviders = configuredProviders,
        failedProviders = lastErrorPerProvider,
        // A record cleared meanwhile (successful request, changed setup) closes its dialog.
        shownProviderError = transient.shownProviderError?.takeIf { it in lastErrorPerProvider },
        editor = transient.editor,
        modelPicker =
            AiModelPickerUiModel(
                visible = transient.modelPickerVisible,
                searchQuery = transient.modelSearchQuery,
                filteredModels = filteredModels,
            ),
    )
}
