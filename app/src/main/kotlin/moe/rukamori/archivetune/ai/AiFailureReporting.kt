/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ai

import timber.log.Timber

/** Truncation point for a message shown in a toast rather than written to a file. */
private const val MaxUserFacingMessageLength = 400

/**
 * Records an AI failure at ERROR level under [AiLogTag].
 *
 * The tag matters: it is what files the entry under `ErrorType.AI`, so the failure ends up in the
 * exported error log files instead of only in a toast the user has already dismissed. [operation]
 * names what was being attempted, because "invalid api key" during model discovery and the same
 * message during a translation call for different fixes.
 */
fun reportAiFailure(
    operation: String,
    throwable: Throwable,
) {
    Timber.tag(AiLogTag).e(throwable, "AI %s failed", operation)
}

/**
 * Builds the message shown to the user for an AI failure.
 *
 * Providers answer with the actionable part in the exception message ("model not found", "invalid
 * api key", "context length exceeded"), and each of those needs a different fix. A generic
 * "request failed" string hides exactly the information the user needs, so the cause chain is
 * walked until something readable is found and only then does it fall back to [fallback].
 */
fun Throwable.aiFailureMessage(fallback: String): String {
    val detail =
        generateSequence(this) { it.cause }
            .take(10)
            .distinct()
            .mapNotNull { throwable ->
                throwable.localizedMessage?.trim()?.takeIf { it.isNotBlank() }
                    ?: throwable.message?.trim()?.takeIf { it.isNotBlank() }
            }.firstOrNull()
            ?: javaClass.simpleName.takeIf { it.isNotBlank() }

    if (detail.isNullOrBlank()) return fallback
    val trimmed =
        if (detail.length <= MaxUserFacingMessageLength) {
            detail
        } else {
            detail.take(MaxUserFacingMessageLength).trimEnd() + "..."
        }
    return if (trimmed.startsWith(fallback)) trimmed else "$fallback: $trimmed"
}
