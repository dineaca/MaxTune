/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 *
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import moe.rukamori.archivetune.modules.ModuleAudioSelection
import java.io.IOException

internal sealed interface ModuleSourceOutcome {
    data class Selected(val selection: ModuleAudioSelection, val offline: Boolean) : ModuleSourceOutcome

    data class Fallback(val startedAtMs: Long) : ModuleSourceOutcome

    data object Bypassed : ModuleSourceOutcome

    data class Failed(val selection: ModuleAudioSelection?, val offline: Boolean) : ModuleSourceOutcome
}

internal class ModuleSourcePreparationException(cause: Throwable) : IOException("Audio source could not be prepared", cause)
