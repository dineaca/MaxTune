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
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import moe.rukamori.archivetune.constants.AiApiKeyKey
import moe.rukamori.archivetune.constants.AiApiValidationStatus
import moe.rukamori.archivetune.constants.AiApiValidationStatusKey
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

data class AiIntegrationSettingsData(
    val provider: AiProvider,
    val apiKey: String,
    val customEndpoint: String,
    val validationStatus: AiApiValidationStatus,
    val selectedModel: String,
    val selectedModelMaxOutputTokens: Int?,
    val customModel: String,
    val customPrompt: String,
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
            }
        }

        suspend fun setCustomEndpoint(endpoint: String) {
            context.dataStore.edit { preferences ->
                preferences[AiCustomEndpointKey] = endpoint.trim()
                preferences[AiApiValidationStatusKey] = AiApiValidationStatus.UNKNOWN.name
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
            }
        }

        suspend fun setCustomModel(model: String) {
            context.dataStore.edit { preferences ->
                preferences[AiCustomModelKey] = model
                preferences[AiApiValidationStatusKey] = AiApiValidationStatus.UNKNOWN.name
            }
        }

        suspend fun setCustomPrompt(prompt: String) {
            context.dataStore.edit { preferences ->
                preferences[AiCustomPromptKey] = prompt.trim()
            }
        }

        suspend fun setValidationStatus(status: AiApiValidationStatus) {
            context.dataStore.edit { preferences ->
                preferences[AiApiValidationStatusKey] = status.name
            }
        }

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
            )
    }
