/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ai

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import moe.rukamori.archivetune.constants.AiApiKeyKey
import moe.rukamori.archivetune.constants.AiApiValidationStatus
import moe.rukamori.archivetune.constants.AiApiValidationStatusKey
import moe.rukamori.archivetune.constants.AiAutoSwitchProviderKey
import moe.rukamori.archivetune.constants.AiCustomEndpointKey
import moe.rukamori.archivetune.constants.AiCustomModelKey
import moe.rukamori.archivetune.constants.AiCustomPromptKey
import moe.rukamori.archivetune.constants.AiProvider
import moe.rukamori.archivetune.constants.AiProviderKey
import moe.rukamori.archivetune.constants.AiSelectedModelKey
import moe.rukamori.archivetune.constants.AiSelectedModelMaxTokensKey
import moe.rukamori.archivetune.extensions.toEnum
import moe.rukamori.archivetune.utils.dataStore
import javax.inject.Inject
import javax.inject.Singleton

/** The last failed AI request of one provider. */
data class AiProviderFailure(
    /** Error details: the exception chain, one "Name: message" block per cause. */
    val message: String,
    /** Wall-clock time of the failure, or `null` when it was not recorded. */
    val timestampMillis: Long?,
    /** Model the failed request was sent to; blank when unknown. */
    val model: String = "",
)

data class AiIntegrationSettingsData(
    val provider: AiProvider,
    val apiKey: String,
    val customEndpoint: String,
    val validationStatus: AiApiValidationStatus,
    val selectedModel: String,
    val selectedModelMaxOutputTokens: Int?,
    val customModel: String,
    val customPrompt: String,
    val autoSwitchOnError: Boolean,
    /** Providers whose stored setup is complete; see [AiIntegrationSettingsRepository]. */
    val configuredProviders: Set<AiProvider> = emptySet(),
    /**
     * Providers whose last AI request failed. Maps provider → what went wrong and when.
     * Populated on any non-cancellation failure of a real request; cleared by a later successful
     * request or connection test, and when the provider's API key, model or endpoint is changed.
     */
    val lastErrorPerProvider: Map<AiProvider, AiProviderFailure> = emptyMap(),
) {
    fun toServiceConfig(): AiServiceConfig =
        AiServiceConfig(
            provider = provider,
            apiKey = apiKey,
            customEndpoint = customEndpoint,
            model = if (provider == AiProvider.CUSTOM) customModel else selectedModel,
            // A hand typed custom model has no listing to read a limit from.
            maxOutputTokens = if (provider == AiProvider.CUSTOM) null else selectedModelMaxOutputTokens,
        )
}

@Singleton
class AiIntegrationSettingsRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        fun observeSettings(): Flow<AiIntegrationSettingsData> =
            context.dataStore.data.map(::settingsFromPreferences)

        suspend fun currentSettings(): AiIntegrationSettingsData =
            settingsFromPreferences(context.dataStore.data.first())

        suspend fun setProvider(provider: AiProvider) {
            context.dataStore.edit { preferences ->
                val currentProvider = preferences[AiProviderKey].toEnum(AiProvider.NONE)
                if (currentProvider != provider) {
                    // Snapshot the outgoing provider's live credentials so that switching back to
                    // it later restores the exact API key and model that were last in use, instead
                    // of forcing the user to re-enter and re-pick them every time.
                    rememberCredentials(preferences, currentProvider)
                    // Restore the incoming provider's remembered credentials, or clear the active
                    // slots when it has none so no other provider's key or model bleeds through.
                    restoreCredentials(preferences, provider)
                }
                preferences[AiProviderKey] = provider.name
                preferences[AiApiValidationStatusKey] = AiApiValidationStatus.UNKNOWN.name
                // "none (disabled)" turns AI off, so there is nothing to switch away from on error;
                // left on, a failure would silently re-enable AI on another configured provider.
                if (provider == AiProvider.NONE) {
                    preferences[AiAutoSwitchProviderKey] = false
                }
            }
        }

        /** Copies the currently active API key and model into [provider]'s per-provider slots. */
        private fun rememberCredentials(
            preferences: androidx.datastore.preferences.core.MutablePreferences,
            provider: AiProvider,
        ) {
            preferences[providerApiKeyKey(provider)] = preferences[AiApiKeyKey].orEmpty()
            preferences[providerModelKey(provider)] = preferences[AiSelectedModelKey].orEmpty()
            val activeTokens = preferences[AiSelectedModelMaxTokensKey]?.takeIf { it > 0 }
            if (activeTokens != null) {
                preferences[providerModelMaxTokensKey(provider)] = activeTokens
            } else {
                preferences.remove(providerModelMaxTokensKey(provider))
            }
        }

        /** Loads [provider]'s remembered API key and model into the active slots. */
        private fun restoreCredentials(
            preferences: androidx.datastore.preferences.core.MutablePreferences,
            provider: AiProvider,
        ) {
            preferences[AiApiKeyKey] = preferences[providerApiKeyKey(provider)].orEmpty()
            preferences[AiSelectedModelKey] = preferences[providerModelKey(provider)].orEmpty()
            val rememberedTokens = preferences[providerModelMaxTokensKey(provider)]?.takeIf { it > 0 }
            if (rememberedTokens != null) {
                preferences[AiSelectedModelMaxTokensKey] = rememberedTokens
            } else {
                // The limit belongs to the restored model; without one it must not outlive it.
                preferences.remove(AiSelectedModelMaxTokensKey)
            }
        }

        suspend fun setApiKey(apiKey: String) {
            context.dataStore.edit { preferences ->
                preferences[AiApiKeyKey] = apiKey.trim()
                preferences[AiApiValidationStatusKey] = AiApiValidationStatus.UNKNOWN.name
                forgetProviderError(preferences, preferences[AiProviderKey].toEnum(AiProvider.NONE))
            }
        }

        suspend fun setCustomEndpoint(endpoint: String) {
            context.dataStore.edit { preferences ->
                preferences[AiCustomEndpointKey] = endpoint.trim()
                preferences[AiApiValidationStatusKey] = AiApiValidationStatus.UNKNOWN.name
                forgetProviderError(preferences, AiProvider.CUSTOM)
            }
        }

        suspend fun setSelectedModel(
            model: String,
            maxOutputTokens: Int?,
        ) {
            context.dataStore.edit { preferences ->
                preferences[AiSelectedModelKey] = model
                if (maxOutputTokens != null && maxOutputTokens > 0) {
                    preferences[AiSelectedModelMaxTokensKey] = maxOutputTokens
                } else {
                    // Providers that advertise no limit must clear the previous model's value
                    // instead of inheriting it.
                    preferences.remove(AiSelectedModelMaxTokensKey)
                }
                preferences[AiApiValidationStatusKey] = AiApiValidationStatus.UNKNOWN.name
                forgetProviderError(preferences, preferences[AiProviderKey].toEnum(AiProvider.NONE))
            }
        }

        suspend fun setCustomModel(model: String) {
            context.dataStore.edit { preferences ->
                preferences[AiCustomModelKey] = model
                preferences[AiApiValidationStatusKey] = AiApiValidationStatus.UNKNOWN.name
                forgetProviderError(preferences, AiProvider.CUSTOM)
            }
        }

        suspend fun setCustomPrompt(prompt: String) {
            context.dataStore.edit { preferences ->
                preferences[AiCustomPromptKey] = prompt.trim()
            }
        }

        suspend fun setAutoSwitchOnError(enabled: Boolean) {
            context.dataStore.edit { preferences ->
                preferences[AiAutoSwitchProviderKey] = enabled
            }
        }

        /**
         * Runs [block] with the active provider's config; on a non-cancellation failure, and only
         * when auto-switch is enabled, rotates to the next provider that already has stored
         * credentials and retries. Each provider is attempted at most once, and the original failure
         * is rethrown when no further provider can be tried, so a disabled toggle or a single
         * configured provider preserves the previous behaviour exactly.
         */
        suspend fun <T> withProviderFallback(block: suspend (AiServiceConfig) -> T): T {
            val attempted = linkedSetOf<AiProvider>()
            var config = currentSettings().toServiceConfig()
            while (true) {
                attempted += config.provider
                try {
                    val result = block(config)
                    clearProviderError(config.provider)
                    return result
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    recordProviderError(config.provider, e, config.model)
                    val next = nextConfiguredProvider(attempted) ?: throw e
                    setProvider(next)
                    val switched = currentSettings().toServiceConfig()
                    if (switched.provider in attempted || !switched.canCallApi) throw e
                    config = switched
                }
            }
        }

        /**
         * The next provider, in a stable order, that is not already attempted and has usable stored
         * credentials. Returns `null` when auto-switch is off or nothing else is configured.
         */
        private suspend fun nextConfiguredProvider(exclude: Set<AiProvider>): AiProvider? {
            val preferences = context.dataStore.data.first()
            if (preferences[AiAutoSwitchProviderKey] != true) return null
            // AI is switched off: never bring a provider back on the user's behalf.
            if (preferences[AiProviderKey].toEnum(AiProvider.NONE) == AiProvider.NONE) return null
            return AiProviderFallbackOrder.firstOrNull { candidate ->
                candidate !in exclude && preferences.hasUsableCredentials(candidate)
            }
        }

        /**
         * A provider is switchable only if it already carries a remembered API key (kept in its own
         * per-provider slot as soon as the user switches away from it), plus a custom endpoint when
         * the provider is [AiProvider.CUSTOM].
         */
        private fun Preferences.hasUsableCredentials(provider: AiProvider): Boolean {
            if (provider == AiProvider.NONE) return false
            if (this[providerApiKeyKey(provider)].orEmpty().isBlank()) return false
            if (provider == AiProvider.CUSTOM && this[AiCustomEndpointKey].orEmpty().isBlank()) return false
            return true
        }

        suspend fun setValidationStatus(status: AiApiValidationStatus) {
            context.dataStore.edit { preferences ->
                preferences[AiApiValidationStatusKey] = status.name
            }
        }

        /** Records that the given provider's last AI request, sent to [model], failed with [error]. */
        suspend fun recordProviderError(
            provider: AiProvider,
            error: Throwable,
            model: String = "",
        ) {
            if (provider == AiProvider.NONE) return
            context.dataStore.edit { preferences ->
                preferences[providerLastErrorKey(provider)] = error.providerErrorDetails()
                preferences[providerLastErrorTimestampKey(provider)] = System.currentTimeMillis()
                preferences[providerLastErrorModelKey(provider)] = model
            }
        }

        /**
         * Clears the last-error record for the given provider: after a successful request or
         * connection test, or when the user dismisses it.
         */
        suspend fun clearProviderError(provider: AiProvider) {
            if (provider == AiProvider.NONE) return
            context.dataStore.edit { preferences ->
                forgetProviderError(preferences, provider)
            }
        }

        /**
         * Drops [provider]'s failure record. Also used when its API key, model or endpoint changes:
         * the recorded error describes the previous setup and would otherwise stay forever on a
         * provider that is not the active one.
         */
        private fun forgetProviderError(
            preferences: androidx.datastore.preferences.core.MutablePreferences,
            provider: AiProvider,
        ) {
            if (provider == AiProvider.NONE) return
            preferences.remove(providerLastErrorKey(provider))
            preferences.remove(providerLastErrorTimestampKey(provider))
            preferences.remove(providerLastErrorModelKey(provider))
        }

        private fun Throwable.providerErrorDetails(): String =
            generateSequence(this) { it.cause }
                .take(MaxProviderErrorCauses)
                .distinct()
                .joinToString(separator = "\n\n") { throwable ->
                    val name = throwable.javaClass.simpleName.ifBlank { throwable.javaClass.name }
                    val message = throwable.message?.takeIf(String::isNotBlank)
                    if (message == null) name else "$name: $message"
                }.take(MaxProviderErrorLength)

        suspend fun fetchModels(config: AiServiceConfig): List<AiModelOption> =
            AiTextService.fetchModels(config)

        suspend fun test(config: AiServiceConfig) {
            AiTextService.test(config)
        }

        // Per-provider remembered credentials. Each provider keeps its own last used API key and
        // model, keyed by the enum name so a new provider automatically gets its own slots.
        private fun providerApiKeyKey(provider: AiProvider) =
            stringPreferencesKey("ai_api_key_${provider.name}")

        private fun providerModelKey(provider: AiProvider) =
            stringPreferencesKey("ai_selected_model_${provider.name}")

        private fun providerModelMaxTokensKey(provider: AiProvider) =
            intPreferencesKey("ai_selected_model_max_tokens_${provider.name}")

        private fun providerLastErrorKey(provider: AiProvider) =
            stringPreferencesKey("ai_last_error_${provider.name}")

        private fun providerLastErrorTimestampKey(provider: AiProvider) =
            longPreferencesKey("ai_last_error_ts_${provider.name}")

        private fun providerLastErrorModelKey(provider: AiProvider) =
            stringPreferencesKey("ai_last_error_model_${provider.name}")

        private fun settingsFromPreferences(preferences: Preferences): AiIntegrationSettingsData =
            AiIntegrationSettingsData(
                provider = preferences[AiProviderKey].toEnum(AiProvider.NONE),
                apiKey = preferences[AiApiKeyKey].orEmpty(),
                customEndpoint = preferences[AiCustomEndpointKey].orEmpty(),
                validationStatus =
                    preferences[AiApiValidationStatusKey].toEnum(AiApiValidationStatus.UNKNOWN),
                selectedModel = preferences[AiSelectedModelKey].orEmpty(),
                selectedModelMaxOutputTokens = preferences[AiSelectedModelMaxTokensKey]?.takeIf { it > 0 },
                customModel = preferences[AiCustomModelKey].orEmpty(),
                customPrompt = preferences[AiCustomPromptKey].orEmpty(),
                autoSwitchOnError = preferences[AiAutoSwitchProviderKey] == true,
                configuredProviders = preferences.configuredProviders(),
                lastErrorPerProvider = preferences.lastErrorPerProvider(),
            )

        private fun Preferences.lastErrorPerProvider(): Map<AiProvider, AiProviderFailure> =
            AiProvider.entries.mapNotNull { provider ->
                if (provider == AiProvider.NONE) return@mapNotNull null
                val msg = this[providerLastErrorKey(provider)]?.takeIf(String::isNotBlank)
                    ?: return@mapNotNull null
                provider to
                    AiProviderFailure(
                        message = msg,
                        timestampMillis = this[providerLastErrorTimestampKey(provider)]?.takeIf { it > 0L },
                        model = this[providerLastErrorModelKey(provider)].orEmpty(),
                    )
            }.toMap(LinkedHashMap())

        /**
         * Providers whose stored setup is complete: an API key and a model, plus an endpoint for
         * [AiProvider.CUSTOM]. The active provider is judged by the live slots (its per-provider
         * slots are only written when switching away from it) and is left out while its last
         * connection test failed. [AiProvider.NONE] is never configured.
         */
        private fun Preferences.configuredProviders(): Set<AiProvider> {
            val active = this[AiProviderKey].toEnum(AiProvider.NONE)
            val lastTestFailed =
                this[AiApiValidationStatusKey].toEnum(AiApiValidationStatus.UNKNOWN) == AiApiValidationStatus.FAILED
            val hasCustomEndpoint = !this[AiCustomEndpointKey].isNullOrBlank()
            return AiProvider.entries.filterTo(linkedSetOf()) { provider ->
                if (provider == AiProvider.NONE) return@filterTo false
                val isActive = provider == active
                val apiKey = if (isActive) this[AiApiKeyKey] else this[providerApiKeyKey(provider)]
                val model =
                    when {
                        // A custom endpoint keeps its model in one shared slot.
                        provider == AiProvider.CUSTOM -> this[AiCustomModelKey]
                        isActive -> this[AiSelectedModelKey]
                        else -> this[providerModelKey(provider)]
                    }
                !apiKey.isNullOrBlank() &&
                    !model.isNullOrBlank() &&
                    (provider != AiProvider.CUSTOM || hasCustomEndpoint) &&
                    !(isActive && lastTestFailed)
            }
        }
    }

private const val MaxProviderErrorCauses = 5
private const val MaxProviderErrorLength = 2_000

/**
 * Stable rotation order used when auto-switching providers on error. [AiProvider.NONE] is absent
 * because it is not a provider; [AiProvider.CUSTOM] is last because it depends on a user endpoint.
 */
private val AiProviderFallbackOrder =
    listOf(
        AiProvider.ANTHROPIC,
        AiProvider.CHATGPT,
        AiProvider.GEMINI,
        AiProvider.HUGGINGFACE,
        AiProvider.MISTRAL,
        AiProvider.OPENCODE,
        AiProvider.OPENCODE_GO,
        AiProvider.OPENROUTER,
        AiProvider.ORCAROUTER,
        AiProvider.VERCEL,
        AiProvider.DEEPSEEK,
        AiProvider.ZAI,
        AiProvider.META,
        AiProvider.CUSTOM,
    )
