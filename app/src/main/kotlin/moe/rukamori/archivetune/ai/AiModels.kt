/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ai

import androidx.compose.runtime.Immutable
import moe.rukamori.archivetune.constants.AiProvider

@Immutable
data class AiModelOption(
    val id: String,
    val displayName: String,
    /**
     * Completion tokens the model accepts, when the provider advertises it.
     *
     * `null` means unknown, which is the normal case for OpenAI and for self-hosted endpoints: their
     * model listings carry no limit at all. Requests must therefore stay recoverable rather than
     * relying on this value being present.
     */
    val maxOutputTokens: Int? = null,
)

@Immutable
data class AiServiceConfig(
    val provider: AiProvider,
    val apiKey: String,
    val customEndpoint: String,
    val model: String,
    /** Advertised completion limit of [model], carried from the model listing. `null` if unknown. */
    val maxOutputTokens: Int? = null,
) {
    val canCallApi: Boolean
        get() =
            provider != AiProvider.NONE &&
                apiKey.isNotBlank() &&
                (provider != AiProvider.CUSTOM || customEndpoint.isNotBlank())
}
