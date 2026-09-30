/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ai

/**
 * Turns whatever the user typed as a custom endpoint into the concrete URLs the service calls.
 *
 * A custom provider is configured by hand, and people paste every plausible form of the same
 * address: the bare host, the `/v1` base, or the full `/v1/chat/completions` route. Requiring one
 * exact spelling is what made "setting a custom AI provider does not work in all the situations":
 * the base URL worked for completions but there was no way to reach `/models`, and the full route
 * broke as soon as a second endpoint was needed.
 */
object AiEndpointResolver {
    private const val CHAT_COMPLETIONS_PATH = "chat/completions"
    private const val MODELS_PATH = "models"
    private const val MESSAGES_PATH = "messages"
    private const val DEFAULT_VERSION_SEGMENT = "v1"

    /** Route used to generate a completion. */
    fun chatCompletionsUrl(endpoint: String): String = resolve(endpoint, CHAT_COMPLETIONS_PATH)

    /** Route used to list the models the endpoint offers. */
    fun modelsUrl(endpoint: String): String = resolve(endpoint, MODELS_PATH)

    /**
     * Anthropic-compatible model catalog of the same endpoint. Routers such as Routera list their
     * Claude models only in this catalog; plain OpenAI-compatible servers ignore the parameter.
     */
    fun anthropicModelsUrl(endpoint: String): String {
        val models = modelsUrl(endpoint)
        val fragmentStart = models.indexOf('#')
        val withoutFragment = if (fragmentStart >= 0) models.substring(0, fragmentStart) else models
        val separator = if ('?' in withoutFragment) "&" else "?"
        // Anthropic-style catalogs are paginated (20 entries by default); ask for all of them.
        return "$withoutFragment${separator}compat=anthropic&limit=1000"
    }

    /** Anthropic Messages route of the same endpoint, used for models served only through it. */
    fun anthropicMessagesUrl(endpoint: String): String = resolve(endpoint, MESSAGES_PATH)

    private fun resolve(
        endpoint: String,
        path: String,
    ): String {
        val trimmed = endpoint.trim()
        if (trimmed.isEmpty()) throw AiServiceException("No AI endpoint configured")

        val queryStart = trimmed.indexOfAny(charArrayOf('?', '#'))
        val pathPart = if (queryStart >= 0) trimmed.substring(0, queryStart) else trimmed
        val suffix = if (queryStart >= 0) trimmed.substring(queryStart) else ""
        val routePath = pathPart.trimEnd('/')

        // Already the requested route: leave it alone rather than appending it a second time.
        if (routePath.endsWith("/$path", ignoreCase = true)) return trimmed

        val base = routePath.stripKnownRoute()
        val resolved = if (base.hasVersionSegment()) {
            "$base/$path"
        } else {
            // A bare host carries no API version, and every OpenAI-compatible server mounts the
            // routes under one, so the conventional default is assumed instead of failing.
            "$base/$DEFAULT_VERSION_SEGMENT/$path"
        }
        return resolved + suffix
    }

    /** Drops a route the user pasted so the sibling route can be derived from the same base. */
    private fun String.stripKnownRoute(): String =
        when {
            endsWith("/$CHAT_COMPLETIONS_PATH", ignoreCase = true) ->
                dropLast(CHAT_COMPLETIONS_PATH.length + 1)

            endsWith("/completions", ignoreCase = true) -> dropLast("/completions".length)
            endsWith("/$MODELS_PATH", ignoreCase = true) -> dropLast(MODELS_PATH.length + 1)
            endsWith("/$MESSAGES_PATH", ignoreCase = true) -> dropLast(MESSAGES_PATH.length + 1)
            else -> this
        }.trimEnd('/')

    /** Matches `v1`, `v1beta`, `v2` and similar trailing version segments. */
    private fun String.hasVersionSegment(): Boolean {
        val lastSegment = substringAfterLast('/', "")
        return lastSegment.matches(Regex("""v\d+[A-Za-z0-9._-]*"""))
    }
}
