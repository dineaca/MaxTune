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

package moe.rukamori.archivetune.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.ui.theme.PlayerColorExtractor
import moe.rukamori.archivetune.ui.theme.extractThemeColor

@Immutable
data class ImmersiveDetailColors(
    val backdrop: Color,
    val content: Color,
    val contentVariant: Color,
    val accent: Color,
    val onAccent: Color,
)

@Composable
fun rememberImmersiveDetailColors(artworkUrl: String?): ImmersiveDetailColors {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    var artworkSeed by remember(artworkUrl) { mutableStateOf<Color?>(null) }

    LaunchedEffect(artworkUrl) {
        if (artworkUrl == null) return@LaunchedEffect
        val result =
            context.imageLoader.execute(
                ImageRequest
                    .Builder(context)
                    .data(artworkUrl)
                    .size(PlayerColorExtractor.Config.IMAGE_SIZE, PlayerColorExtractor.Config.IMAGE_SIZE)
                    .allowHardware(false)
                    .build(),
            )
        val image = (result as? SuccessResult)?.image ?: return@LaunchedEffect
        artworkSeed = withContext(Dispatchers.Default) { image.toBitmap().extractThemeColor() }
    }

    val target =
        remember(artworkSeed, colorScheme.primary, colorScheme.surface, colorScheme.onSurface, colorScheme.onSurfaceVariant) {
            immersiveDetailColorsFor(
                seed = artworkSeed ?: colorScheme.primary,
                surface = colorScheme.surface,
                onSurface = colorScheme.onSurface,
                onSurfaceVariant = colorScheme.onSurfaceVariant,
            )
        }
    val animationSpec = tween<Color>(ImmersiveColorAnimationMillis)
    val backdrop by animateColorAsState(target.backdrop, animationSpec, label = "immersiveBackdrop")
    val accent by animateColorAsState(target.accent, animationSpec, label = "immersiveAccent")
    val onAccent by animateColorAsState(target.onAccent, animationSpec, label = "immersiveOnAccent")

    return ImmersiveDetailColors(
        backdrop = backdrop,
        content = target.content,
        contentVariant = target.contentVariant,
        accent = accent,
        onAccent = onAccent,
    )
}

private fun immersiveDetailColorsFor(
    seed: Color,
    surface: Color,
    onSurface: Color,
    onSurfaceVariant: Color,
): ImmersiveDetailColors {
    val isDark = surface.luminance() < 0.5f
    val backdrop =
        if (isDark) {
            lerp(lerp(surface, seed, if (surface == Color.Black) 0.14f else 0.28f), Color.Black, 0.16f)
        } else {
            lerp(surface, seed, 0.12f)
        }
    val contrastTarget = if (isDark) Color.White else Color.Black
    var accent = lerp(seed, contrastTarget, 0.28f)
    var step = 0
    while (contrastRatio(accent, backdrop) < ImmersiveMinAccentContrast && step < 6) {
        accent = lerp(accent, contrastTarget, 0.25f)
        step++
    }
    val onAccent = if (accent.luminance() > 0.42f) Color.Black else Color.White

    return ImmersiveDetailColors(
        backdrop = backdrop,
        content = onSurface,
        contentVariant = onSurfaceVariant,
        accent = accent,
        onAccent = onAccent,
    )
}

private fun contrastRatio(
    first: Color,
    second: Color,
): Float {
    val lighter = maxOf(first.luminance(), second.luminance())
    val darker = minOf(first.luminance(), second.luminance())
    return (lighter + 0.05f) / (darker + 0.05f)
}

private const val ImmersiveColorAnimationMillis = 450
private const val ImmersiveMinAccentContrast = 3.2f
