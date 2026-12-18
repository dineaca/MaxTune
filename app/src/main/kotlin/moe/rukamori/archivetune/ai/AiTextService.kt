/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ai

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import moe.rukamori.archivetune.constants.AiProvider
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.util.concurrent.TimeUnit

class AiServiceException(
    message: String,
    cause: Throwable? = null,
    /** HTTP status of the rejected request, when the failure came from the provider. */
    val status: Int? = null,
) : Exception(message, cause)

object AiTextService {
    private const val OpenAiEndpoint = "https://api.openai.com/v1/chat/completions"
    private const val OpenAiModelsEndpoint = "https://api.openai.com/v1/models"
    private const val OpenRouterEndpoint = "https://openrouter.ai/api/v1/chat/completions"
    private const val OpenRouterModelsEndpoint = "https://openrouter.ai/api/v1/models"
    private const val HuggingFaceEndpoint = "https://router.huggingface.co/v1/chat/completions"
    private const val HuggingFaceModelsEndpoint = "https://router.huggingface.co/v1/models"
    private const val VercelEndpoint = "https://ai-gateway.vercel.sh/v1/chat/completions"
    private const val VercelModelsEndpoint = "https://ai-gateway.vercel.sh/v1/models"
    private const val OpencodeEndpoint = "https://opencode.ai/zen/v1/chat/completions"
    private const val OpencodeModelsEndpoint = "https://opencode.ai/zen/v1/models"
    private const val OrcaRouterEndpoint = "https://api.orcarouter.ai/v1/chat/completions"
    private const val OrcaRouterModelsEndpoint = "https://api.orcarouter.ai/v1/models"
    private const val MistralEndpoint = "https://api.mistral.ai/v1/chat/completions"
    private const val MistralModelsEndpoint = "https://api.mistral.ai/v1/models"
    private const val DeepSeekEndpoint = "https://api.deepseek.com/chat/completions"
    private const val DeepSeekModelsEndpoint = "https://api.deepseek.com/models"
    private const val ZaiEndpoint = "https://api.z.ai/api/paas/v4/chat/completions"
    private const val ZaiModelsEndpoint = "https://api.z.ai/api/paas/v4/models"
    // Meta's Llama API exposes an OpenAI-compatible surface under /compat/v1.
    private const val MetaEndpoint = "https://api.llama.com/compat/v1/chat/completions"
    private const val MetaModelsEndpoint = "https://api.llama.com/compat/v1/models"
    private const val OpencodeGoEndpoint = "https://opencode.ai/zen/v1/chat/completions"
    private const val OpencodeGoModelsEndpoint = "https://opencode.ai/zen/v1/models"
    private const val GeminiBaseEndpoint = "https://generativelanguage.googleapis.com/v1beta"
    private const val AnthropicEndpoint = "https://api.anthropic.com/v1/messages"
    private const val AnthropicModelsEndpoint = "https://api.anthropic.com/v1/models"
    // Anthropic requires a dated API version header on every request; this is the stable value.
    private const val AnthropicVersion = "2023-06-01"

    private val client =
        HttpClient(OkHttp) {
            engine {
                config {
                    connectTimeout(20, TimeUnit.SECONDS)
                    readTimeout(60, TimeUnit.SECONDS)
                    writeTimeout(60, TimeUnit.SECONDS)
                    retryOnConnectionFailure(true)
                }
            }
        }

    suspend fun test(config: AiServiceConfig) {
        // The budget stays generous: reasoning models spend most of it before emitting any text,
        // and an empty answer is indistinguishable from a broken configuration.
        val response =
            complete(
                config = config.copy(model = config.model.ifBlank { defaultModelFor(config.provider) }),
                systemPrompt = "You are a health check endpoint. Reply with OK only.",
                userPrompt = "Reply exactly OK.",
                temperature = 0.0,
                maxTokens = 512,
            ).trim()
        if (response.isBlank()) {
            throw AiServiceException("AI API returned an unexpected test response")
        }
    }

    suspend fun translateLines(
        config: AiServiceConfig,
        targetLanguage: String,
        lines: List<String>,
        precedingLines: List<String>,
        song: AiLyricsSongContext,
        formatName: String,
        customPrompt: String,
    ): List<String> {
        if (lines.isEmpty()) return emptyList()
        val response =
            complete(
                config = config,
                systemPrompt =
                    lyricsTranslationSystemPrompt(
                        targetLanguage = targetLanguage,
                        lineCount = lines.size,
                        formatName = formatName,
                    ).appendCustomPrompt(customPrompt),
                userPrompt = lyricsTranslationPayload(lines, precedingLines, song),
                temperature = 0.15,
                maxTokens = 8192,
                responseSchema = AiResponseSchemas.lyrics(),
            )
        val array = extractJsonArray(response)
        require(array.length() == lines.size) { "AI response changed the lyric segment count" }
        return List(array.length()) { index ->
            val text =
                when (val item = array.get(index)) {
                    is String -> item
                    is JSONObject -> item.opt("text") as? String
                    else -> null
                } ?: throw AiServiceException("AI response contained a non-text lyric segment")
            text.replace(LineBreakRegex, " ").trim()
        }
    }

    private fun lyricsTranslationSystemPrompt(
        targetLanguage: String,
        lineCount: Int,
        formatName: String,
    ): String =
        """
        You are a professional song lyrics translator. Your translations are shown line by line beside the original lyrics while the song plays, so every line must be accurate on its own and read naturally in $targetLanguage.

        INPUT
        A JSON object:
        - "song": title and artist. Context only (genre, era, slang, references). Never translate or output it.
        - "precedingLines": lines sung just before this batch. Context only, for continuity. Never output them.
        - "lines": the lines to translate, each with its position "n" and its "text".

        TRANSLATION RULES
        1. Meaning first. Convey the exact meaning of each line, including idioms, slang, metaphors, wordplay and cultural references, phrased the way a fluent native $targetLanguage speaker would write a lyric. Translate what an idiom means, not its literal words.
        2. Read every line before translating. Resolve subjects, pronouns, tense, number and gender from the surrounding lines, and use one consistent rendering for repeated lines, hooks and recurring terms.
        3. Keep tone and register. Mood, formality, intensity, humor and profanity level stay exactly as in the original. Never soften, censor, intensify, explain or add meaning that is not there.
        4. One line in, one line out. Each output string translates only its own input line. Never merge, split, reorder, summarize or move words between lines, even when a sentence continues across lines.
        5. Return the original text exactly, unchanged, for: lines already written entirely in $targetLanguage; non-lexical vocals such as "oh", "yeah", "la la la", "na na"; onomatopoeia; and lines made only of names, numbers or symbols.
        6. Mixed-language lines: translate the parts that are not in $targetLanguage and keep the parts already in $targetLanguage as written.
        7. Keep personal names, artist names, brands, places and song or album titles in their original form, unless $targetLanguage has a standard established form for them.
        8. Write in the standard native script of $targetLanguage. Do not romanize or transliterate unless $targetLanguage is normally written that way.
        9. Keep inline structure: parentheses around background vocals, speaker labels such as "Name:", and punctuation that marks emphasis, pauses or trailing off. Translate the words inside them.
        10. No notes, alternatives, explanations, transliterations in brackets, or quotation marks added around a line.

        OUTPUT FORMAT (STRICT)
        Return only a JSON object shaped as {"lines":["translated line"]}. Its "lines" array holds exactly $lineCount strings, in the same order as the input "lines": the first string translates n=1 and the last translates n=$lineCount.
        No markdown, code fences, other keys, line breaks inside a string, or any text before or after the object. Escape double quotes and backslashes as JSON requires.
        Never output timestamps, tags or XML. The caller rebuilds the $formatName lyrics around your strings.
        """.trimIndent()

    private fun lyricsTranslationPayload(
        lines: List<String>,
        precedingLines: List<String>,
        song: AiLyricsSongContext,
    ): String {
        val payload = JSONObject()
        val songJson = JSONObject()
        song.title.trim().takeIf { it.isNotEmpty() }?.let { songJson.put("title", it) }
        song.artist.trim().takeIf { it.isNotEmpty() }?.let { songJson.put("artist", it) }
        if (songJson.length() > 0) payload.put("song", songJson)
        if (precedingLines.isNotEmpty()) {
            payload.put("precedingLines", JSONArray().apply { precedingLines.forEach { put(it) } })
        }
        payload.put(
            "lines",
            JSONArray().apply {
                lines.forEachIndexed { index, line ->
                    put(JSONObject().put("n", index + 1).put("text", line))
                }
            },
        )
        return payload.toString()
    }

    private fun String.appendCustomPrompt(customPrompt: String): String {
        val normalizedPrompt = customPrompt.trim()
        if (normalizedPrompt.isEmpty()) return this
        return buildString {
            append(this@appendCustomPrompt)
            append("\n\nUSER PREFERENCES\n")
            append("Apply these to style and word choice. They never override the line-for-line rule or the strict output format above.\n")
            append(normalizedPrompt)
        }
    }

    private val LineBreakRegex = Regex("""\s*[\r\n]+\s*""")

    suspend fun complete(
        config: AiServiceConfig,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double = 0.2,
        maxTokens: Int = 4096,
        responseSchema: AiResponseSchema? = null,
    ): String {
        if (!config.canCallApi) throw AiServiceException("AI provider is not configured")
        val model = config.model.ifBlank { defaultModelFor(config.provider) }
        // Budgets are sized to the task, then clamped to what the model actually accepts. Providers
        // answer an oversized budget with an outright rejection rather than clamping it themselves,
        // and the limit is unknown for OpenAI and self-hosted endpoints, so `negotiate` still has to
        // recover from the cases this cannot prevent.
        val budget =
            config.maxOutputTokens?.takeIf { it > 0 }?.let { minOf(maxTokens, it) } ?: maxTokens
        return when (config.provider) {
            AiProvider.CHATGPT -> {
                completeOpenAiCompatible(
                    endpoint = OpenAiEndpoint,
                    apiKey = config.apiKey,
                    model = model,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    temperature = temperature,
                    maxTokens = budget,
                    responseSchema = responseSchema,
                )
            }

            AiProvider.OPENROUTER -> {
                completeOpenAiCompatible(
                    endpoint = OpenRouterEndpoint,
                    apiKey = config.apiKey,
                    model = model,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    temperature = temperature,
                    maxTokens = budget,
                    responseSchema = responseSchema,
                )
            }

            AiProvider.HUGGINGFACE,
            AiProvider.VERCEL,
            AiProvider.OPENCODE,
            AiProvider.OPENCODE_GO,
            AiProvider.ORCAROUTER,
            AiProvider.MISTRAL,
            AiProvider.DEEPSEEK,
            AiProvider.ZAI,
            AiProvider.META,
            -> {
                completeOpenAiCompatible(
                    endpoint = chatCompletionsEndpointFor(config.provider),
                    apiKey = config.apiKey,
                    model = model,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    temperature = temperature,
                    maxTokens = budget,
                    responseSchema = responseSchema,
                )
            }

            AiProvider.ANTHROPIC -> {
                completeAnthropic(
                    apiKey = config.apiKey,
                    model = model,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    temperature = temperature,
                    maxTokens = budget,
                    responseSchema = responseSchema,
                )
            }

            AiProvider.CUSTOM -> {
                completeCustom(
                    endpoint = config.customEndpoint,
                    apiKey = config.apiKey,
                    model = model,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    temperature = temperature,
                    maxTokens = budget,
                    responseSchema = responseSchema,
                )
            }


            AiProvider.GEMINI -> {
                completeGemini(
                    apiKey = config.apiKey,
                    model = model,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    temperature = temperature,
                    maxTokens = budget,
                    responseSchema = responseSchema,
                )
            }

            AiProvider.NONE -> {
                throw AiServiceException("AI provider is disabled")
            }
        }
    }

    suspend fun fetchModels(config: AiServiceConfig): List<AiModelOption> {
        if (!config.canCallApi) throw AiServiceException("AI provider is not configured")
        return when (config.provider) {
            AiProvider.CHATGPT -> fetchOpenAiModels(OpenAiModelsEndpoint, config.apiKey)
            AiProvider.OPENROUTER -> fetchOpenAiModels(OpenRouterModelsEndpoint, config.apiKey)
            AiProvider.HUGGINGFACE,
            AiProvider.VERCEL,
            AiProvider.OPENCODE,
            AiProvider.OPENCODE_GO,
            AiProvider.ORCAROUTER,
            AiProvider.MISTRAL,
            AiProvider.DEEPSEEK,
            AiProvider.ZAI,
            AiProvider.META,
            -> fetchOpenAiModels(modelsEndpointFor(config.provider), config.apiKey)
            AiProvider.GEMINI -> fetchGeminiModels(config.apiKey)
            AiProvider.ANTHROPIC -> fetchAnthropicModels(config.apiKey)
            AiProvider.CUSTOM -> fetchCustomModels(config.customEndpoint, config.apiKey)


            AiProvider.NONE -> emptyList()
        }
    }

    private suspend fun completeOpenAiCompatible(
        endpoint: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        maxTokens: Int,
        responseSchema: AiResponseSchema?,
    ): String {
        val messages =
            JSONArray()
                .put(JSONObject().put("role", "system").put("content", systemPrompt))
                .put(JSONObject().put("role", "user").put("content", userPrompt))

        suspend fun send(plan: AiRequestPlan): AiHttpResult {
            val tokenField = if (plan.useLegacyMaxTokensField) "max_tokens" else "max_completion_tokens"
            val body =
                JSONObject()
                    .put("model", model)
                    .put("messages", messages)
                    .apply { if (plan.includeTemperature) put("temperature", temperature) }
                    .put(tokenField, plan.maxTokens)
                    .apply { plan.schema?.let { put("response_format", it.toOpenAiResponseFormat()) } }
                    .toString()
            val response =
                client.post(endpoint.trim()) {
                    header("Authorization", "Bearer ${apiKey.trim()}")
                    header("Accept", ContentType.Application.Json.toString())
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            return AiHttpResult(response.status.value, response.bodyAsText())
        }

        var negotiation = negotiate(model, AiRequestPlan(responseSchema, maxTokens)) { plan -> send(plan) }
        var choice = negotiation.readOpenAiChoice()
        var content = choice.readChoiceContent()
        if (content == null && negotiation.plan.schema != null) {
            // Some gateways accept `response_format` for models that cannot honour it and answer
            // with an empty message instead of an error. The prompt already asks for the same JSON,
            // so the request is replayed once without the schema.
            Timber.tag(AiLogTag).w(
                "Model %s returned no content with a response schema (finish_reason=%s); retrying without it",
                model,
                choice.optString("finish_reason"),
            )
            negotiation = negotiate(model, negotiation.plan.copy(schema = null)) { plan -> send(plan) }
            choice = negotiation.readOpenAiChoice()
            content = choice.readChoiceContent()
        }
        return content ?: throw choice.emptyChoiceException(negotiation.plan.maxTokens)
    }

    private fun AiNegotiation.readOpenAiChoice(): JSONObject {
        if (result.status !in 200..299) throw apiException(result.status, result.raw)
        return runCatching { JSONObject(result.raw) }
            .getOrNull()
            ?.optJSONArray("choices")
            ?.optJSONObject(0)
            ?: throw AiServiceException("AI API returned an unreadable response")
    }

    /** Names the reason a choice carried no text, so the error log says what to change. */
    private fun JSONObject.emptyChoiceException(maxTokens: Int): AiServiceException {
        val message = optJSONObject("message") ?: optJSONObject("delta")
        val refusal = message?.takeUnless { it.isNull("refusal") }?.optString("refusal")?.takeIf { it.isNotBlank() }
        val finishReason = optString("finish_reason").takeIf { it.isNotBlank() && it != "null" }
        val detail =
            when {
                refusal != null -> "the model refused: $refusal"
                finishReason == "length" ->
                    "the model spent its whole output budget ($maxTokens tokens) before answering; " +
                        "choose a non-reasoning model or one with a larger output limit"
                finishReason == "content_filter" -> "the provider's content filter blocked the answer"
                finishReason != null -> "finish_reason=$finishReason"
                else -> null
            }
        return AiServiceException(
            if (detail == null) "AI API returned an empty response" else "AI API returned an empty response: $detail",
        )
    }

    /**
     * Reads the assistant text from a chat completion choice. Besides the plain OpenAI shape this
     * covers gateways that stream structured content parts, expose reasoning models through
     * `reasoning_content`, or answer with the legacy text completion shape.
     */
    private fun JSONObject.readChoiceContent(): String? {
        val message = optJSONObject("message") ?: optJSONObject("delta")
        val text =
            message?.takeUnless { it.isNull("content") }?.optString("content")?.takeIf { it.isNotBlank() }
                ?: message?.optJSONArray("content")?.joinTextParts()
                ?: message?.optString("reasoning_content")?.takeIf { it.isNotBlank() }
                ?: optString("text").takeIf { it.isNotBlank() }
        return text?.takeIf { it.isNotBlank() }
    }

    private fun JSONArray.joinTextParts(): String? =
        (0 until length())
            .mapNotNull { index -> optJSONObject(index)?.optString("text")?.takeIf { it.isNotBlank() } }
            .joinToString("\n")
            .takeIf { it.isNotBlank() }

    private suspend fun completeGemini(
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        maxTokens: Int,
        responseSchema: AiResponseSchema?,
    ): String {
        val endpoint = "$GeminiBaseEndpoint/models/${model.trim()}:generateContent?key=${apiKey.trim()}"

        suspend fun send(plan: AiRequestPlan): AiHttpResult {
            val generationConfig =
                JSONObject()
                    .apply { if (plan.includeTemperature) put("temperature", temperature) }
                    .put("maxOutputTokens", plan.maxTokens)
                    .apply {
                        plan.schema?.let {
                            put("responseMimeType", "application/json")
                            put("responseSchema", it.geminiSchema)
                        }
                    }
            val body =
                JSONObject()
                    .put(
                        "contents",
                        JSONArray().put(
                            JSONObject().put(
                                "parts",
                                JSONArray().put(
                                    JSONObject().put("text", "$systemPrompt\n\n$userPrompt"),
                                ),
                            ),
                        ),
                    ).put("generationConfig", generationConfig)
                    .toString()
            val response =
                client.post(endpoint) {
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            return AiHttpResult(response.status.value, response.bodyAsText())
        }

        val result = negotiate(model, AiRequestPlan(responseSchema, maxTokens)) { plan -> send(plan) }.result
        if (result.status !in 200..299) throw apiException(result.status, result.raw)
        val content =
            JSONObject(result.raw)
                .optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.takeIf { it.isNotBlank() }
        return content ?: throw AiServiceException("AI API returned an empty response")
    }

    /**
     * Anthropic's Messages API is not OpenAI-compatible: the system prompt is a top level field, the
     * key travels in `x-api-key` with a dated `anthropic-version` header, `max_tokens` is mandatory,
     * and the answer arrives as a `content` array of typed blocks. Structured output would require
     * tool-use, so the JSON contract is left to the prompt, exactly as the callers already assume for
     * providers that reject a response schema.
     */
    private suspend fun completeAnthropic(
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        maxTokens: Int,
        responseSchema: AiResponseSchema?,
        endpoint: String = AnthropicEndpoint,
        // Anthropic-compatible routers accept the key as a bearer token as well; api.anthropic.com
        // only takes x-api-key, so the extra header is sent to custom endpoints alone.
        bearerAuth: Boolean = false,
    ): String {
        suspend fun send(plan: AiRequestPlan): AiHttpResult {
            val body =
                JSONObject()
                    .put("model", model)
                    .put("max_tokens", plan.maxTokens)
                    .apply { if (plan.includeTemperature) put("temperature", temperature) }
                    .put("system", systemPrompt)
                    .put(
                        "messages",
                        JSONArray().put(
                            JSONObject().put("role", "user").put("content", userPrompt),
                        ),
                    ).toString()
            val response =
                client.post(endpoint) {
                    header("x-api-key", apiKey.trim())
                    if (bearerAuth) header("Authorization", "Bearer ${apiKey.trim()}")
                    header("anthropic-version", AnthropicVersion)
                    header("Accept", ContentType.Application.Json.toString())
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            return AiHttpResult(response.status.value, response.bodyAsText())
        }

        // The schema is not sent (see kdoc), but it stays in the plan so negotiate() can still shrink
        // an oversized token budget the same way it does for every other provider.
        val result = negotiate(model, AiRequestPlan(responseSchema, maxTokens)) { plan -> send(plan) }.result
        if (result.status !in 200..299) throw apiException(result.status, result.raw)
        val json = JSONObject(result.raw)
        val parts = json.optJSONArray("content")
        // Only `text` blocks are the answer; `thinking` blocks of reasoning models are skipped.
        val content =
            (0 until (parts?.length() ?: 0))
                .mapNotNull { index ->
                    parts?.optJSONObject(index)
                        ?.takeIf { it.optString("type", "text") == "text" }
                        ?.optString("text")
                        ?.takeIf { it.isNotBlank() }
                }.joinToString("\n")
                .takeIf { it.isNotBlank() }
        if (content != null) return content
        val stopReason = json.optString("stop_reason").takeIf { it.isNotBlank() && it != "null" }
        throw AiServiceException(
            when (stopReason) {
                null -> "AI API returned an empty response"
                "max_tokens" ->
                    "AI API returned an empty response: the model spent its whole output budget " +
                        "(${maxTokens} tokens) before answering; choose a model with a larger output limit"
                "refusal" -> "AI API returned an empty response: the model refused to answer"
                else -> "AI API returned an empty response: stop_reason=$stopReason"
            },
        )
    }

    private suspend fun fetchAnthropicModels(apiKey: String): List<AiModelOption> {
        val response =
            // The listing is paginated with 20 entries by default, which cut newer models off.
            client.get("$AnthropicModelsEndpoint?limit=1000") {
                header("x-api-key", apiKey.trim())
                header("anthropic-version", AnthropicVersion)
                header("Accept", ContentType.Application.Json.toString())
            }
        val raw = response.bodyAsText()
        if (response.status.value !in 200..299) throw apiException(response.status.value, raw)
        val data = JSONObject(raw).optJSONArray("data") ?: return emptyList()
        return buildList {
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i) ?: continue
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                // Anthropic's listing carries no completion limit, so it stays unknown (null).
                add(AiModelOption(id = id, displayName = obj.optString("display_name").ifBlank { id }))
            }
        }.distinctBy { it.id }
    }

    /** Chat completions route for the OpenAI-compatible gateways served through fixed endpoints. */
    private fun chatCompletionsEndpointFor(provider: AiProvider): String =
        when (provider) {
            AiProvider.HUGGINGFACE -> HuggingFaceEndpoint
            AiProvider.VERCEL -> VercelEndpoint
            AiProvider.OPENCODE -> OpencodeEndpoint
            AiProvider.OPENCODE_GO -> OpencodeGoEndpoint
            AiProvider.ORCAROUTER -> OrcaRouterEndpoint
            AiProvider.MISTRAL -> MistralEndpoint
            AiProvider.DEEPSEEK -> DeepSeekEndpoint
            AiProvider.ZAI -> ZaiEndpoint
            AiProvider.META -> MetaEndpoint
            else -> throw AiServiceException("No AI endpoint configured")
        }

    /** Model listing route for the OpenAI-compatible gateways served through fixed endpoints. */
    private fun modelsEndpointFor(provider: AiProvider): String =
        when (provider) {
            AiProvider.HUGGINGFACE -> HuggingFaceModelsEndpoint
            AiProvider.VERCEL -> VercelModelsEndpoint
            AiProvider.OPENCODE -> OpencodeModelsEndpoint
            AiProvider.OPENCODE_GO -> OpencodeGoModelsEndpoint
            AiProvider.ORCAROUTER -> OrcaRouterModelsEndpoint
            AiProvider.MISTRAL -> MistralModelsEndpoint
            AiProvider.DEEPSEEK -> DeepSeekModelsEndpoint
            AiProvider.ZAI -> ZaiModelsEndpoint
            AiProvider.META -> MetaModelsEndpoint
            else -> throw AiServiceException("No AI endpoint configured")
        }

    private fun defaultModelFor(provider: AiProvider): String =
        when (provider) {
            AiProvider.CHATGPT -> "gpt-4o"
            AiProvider.GEMINI -> "gemini-3.5-flash"
            AiProvider.OPENROUTER -> "~openai/gpt-latest"
            // Multi-provider gateways expect a provider-namespaced model id.
            AiProvider.VERCEL -> "openai/gpt-4o"
            AiProvider.ORCAROUTER -> "openai/gpt-4o"
            AiProvider.OPENCODE -> "gpt-5"
            AiProvider.OPENCODE_GO -> "gpt-5.5"
            AiProvider.MISTRAL -> "mistral-large-latest"
            AiProvider.DEEPSEEK -> "deepseek-chat"
            AiProvider.ZAI -> "glm-4.6"
            AiProvider.META -> "Llama-4-Maverick-17B-128E-Instruct-FP8"
            AiProvider.ANTHROPIC -> "claude-3-5-sonnet-latest"
            // Hugging Face routes through named repositories, so there is no safe universal default.
            AiProvider.HUGGINGFACE -> throw AiServiceException("No AI model configured")
            AiProvider.CUSTOM -> throw AiServiceException("No AI model configured")
            AiProvider.NONE -> throw AiServiceException("AI provider is disabled")
        }

    /**
     * A custom endpoint may be a router that publishes two catalogs: the OpenAI-compatible one at
     * `/models`, and an Anthropic-compatible one (`/models?compat=anthropic`) that is the only place
     * its Claude models are listed — Routera does exactly this. The second catalog is best effort:
     * servers without it either ignore the parameter (duplicates collapse by id) or reject it.
     */
    private suspend fun fetchCustomModels(
        endpoint: String,
        apiKey: String,
    ): List<AiModelOption> {
        val openAiModels = fetchOpenAiModels(AiEndpointResolver.modelsUrl(endpoint), apiKey)
        val openAiIds = openAiModels.mapTo(HashSet()) { it.id }
        val anthropicModels =
            try {
                fetchOpenAiModels(
                    endpoint = AiEndpointResolver.anthropicModelsUrl(endpoint),
                    apiKey = apiKey,
                    anthropicCompat = true,
                )
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                Timber.tag(AiLogTag).d(failure, "Custom endpoint has no Anthropic-compatible catalog")
                emptyList()
            }
        val anthropicOnly = anthropicModels.filterNot { it.id in openAiIds }
        customAnthropicModels.addAll(anthropicOnly.map { it.id })
        return (openAiModels + anthropicOnly).distinctBy { it.id }.sortedBy { it.id }
    }

    /**
     * Ids a custom endpoint serves only through its Anthropic Messages route, learned from the
     * Anthropic-compatible catalog or from a successful fallback, so later requests go there directly.
     */
    private val customAnthropicModels: MutableSet<String> =
        java.util.concurrent.ConcurrentHashMap.newKeySet()

    private suspend fun completeCustom(
        endpoint: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        maxTokens: Int,
        responseSchema: AiResponseSchema?,
    ): String {
        suspend fun viaAnthropic(): String =
            completeAnthropic(
                apiKey = apiKey,
                model = model,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                temperature = temperature,
                maxTokens = maxTokens,
                responseSchema = responseSchema,
                endpoint = AiEndpointResolver.anthropicMessagesUrl(endpoint),
                bearerAuth = true,
            )

        if (model in customAnthropicModels) return viaAnthropic()
        return try {
            completeOpenAiCompatible(
                endpoint = AiEndpointResolver.chatCompletionsUrl(endpoint),
                apiKey = apiKey,
                model = model,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                temperature = temperature,
                maxTokens = maxTokens,
                responseSchema = responseSchema,
            )
        } catch (openAiFailure: AiServiceException) {
            // Only a request-shaped rejection (e.g. unknown model) can be fixed by switching API
            // format; authentication, quota and server errors are returned as they are.
            if (openAiFailure.status?.let { it in parameterRejectionStatuses } != true) throw openAiFailure
            try {
                viaAnthropic().also { customAnthropicModels.add(model) }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (anthropicFailure: Exception) {
                openAiFailure.addSuppressed(anthropicFailure)
                throw openAiFailure
            }
        }
    }

    private suspend fun fetchOpenAiModels(
        endpoint: String,
        apiKey: String,
        anthropicCompat: Boolean = false,
    ): List<AiModelOption> {
        val response =
            client.get(endpoint) {
                header("Authorization", "Bearer ${apiKey.trim()}")
                header("Accept", ContentType.Application.Json.toString())
                if (anthropicCompat) {
                    header("x-api-key", apiKey.trim())
                    header("anthropic-version", AnthropicVersion)
                }
            }
        val raw = response.bodyAsText()
        if (response.status.value !in 200..299) throw apiException(response.status.value, raw)
        val data = readModelList(raw) ?: return emptyList()
        return buildList {
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i)
                if (obj == null) {
                    // Minimal gateways answer with a plain array of model identifiers.
                    val id = data.optString(i).takeIf { it.isNotBlank() } ?: continue
                    add(AiModelOption(id = id, displayName = id))
                    continue
                }
                val id =
                    listOf("id", "model", "name")
                        .firstNotNullOfOrNull { key -> obj.optString(key).takeIf { it.isNotBlank() } }
                        ?: continue
                if (!obj.supportsTextGeneration()) continue
                // Anthropic-style catalogs name the label "display_name".
                val displayName =
                    listOf("name", "display_name")
                        .firstNotNullOfOrNull { key -> obj.optString(key).takeIf { it.isNotBlank() } }
                        ?: id
                add(
                    AiModelOption(
                        id = id,
                        displayName = displayName,
                        maxOutputTokens = obj.readMaxOutputTokens(),
                    ),
                )
            }
        }.distinctBy { it.id }.sortedBy { it.id }
    }

    /**
     * Reads the advertised completion limit from a model listing entry.
     *
     * OpenRouter nests it under `top_provider`, self-hosted gateways use assorted top level names,
     * and OpenAI publishes nothing at all. Context length is deliberately not used as a substitute:
     * it covers prompt plus completion, so treating it as a completion limit would authorise a
     * budget the model cannot actually produce.
     */
    private fun JSONObject.readMaxOutputTokens(): Int? {
        val candidates =
            listOfNotNull(
                optJSONObject("top_provider")?.optInt("max_completion_tokens"),
                optInt("max_completion_tokens").takeIf { it > 0 },
                optInt("max_output_tokens").takeIf { it > 0 },
                optInt("output_token_limit").takeIf { it > 0 },
            )
        return candidates.firstOrNull { it > 0 }
    }

    /**
     * Accepts the OpenAI `{"data": [...]}` envelope plus the `{"models": [...]}` and bare array
     * variants used by self-hosted gateways.
     */
    private fun readModelList(raw: String): JSONArray? {
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) return runCatching { JSONArray(trimmed) }.getOrNull()
        val json = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
        return json.optJSONArray("data") ?: json.optJSONArray("models")
    }

    /**
     * Drops image, video, audio and embedding models when the gateway advertises the routes a
     * model is reachable on. Gateways that publish no routing metadata keep every entry.
     */
    private fun JSONObject.supportsTextGeneration(): Boolean {
        val routes = mutableListOf<String>()
        optString("endpoint").takeIf { it.isNotBlank() }?.let { routes.add(it) }
        val endpoints = optJSONArray("endpoints")
        for (index in 0 until (endpoints?.length() ?: 0)) {
            endpoints?.optString(index)?.takeIf { it.isNotBlank() }?.let { routes.add(it) }
        }
        if (routes.isEmpty()) return true
        return routes.any { route ->
            route.contains("chat/completions", ignoreCase = true) ||
                route.contains("responses", ignoreCase = true) ||
                route.contains("messages", ignoreCase = true)
        }
    }

    private suspend fun fetchGeminiModels(apiKey: String): List<AiModelOption> {
        // The listing is paginated (50 per page by default), so follow nextPageToken to the end.
        val models = JSONArray()
        var pageToken: String? = null
        var pages = 0
        do {
            val url =
                buildString {
                    append("$GeminiBaseEndpoint/models?key=${apiKey.trim()}&pageSize=1000")
                    pageToken?.let { append("&pageToken=").append(java.net.URLEncoder.encode(it, "UTF-8")) }
                }
            val response = client.get(url)
            val raw = response.bodyAsText()
            if (response.status.value !in 200..299) throw apiException(response.status.value, raw)
            val page = JSONObject(raw)
            page.optJSONArray("models")?.let { pageModels ->
                for (index in 0 until pageModels.length()) models.put(pageModels.opt(index))
            }
            pageToken = page.optString("nextPageToken").takeIf { it.isNotBlank() }
            pages++
        } while (pageToken != null && pages < 20)
        return buildList {
            for (i in 0 until models.length()) {
                val obj = models.optJSONObject(i) ?: continue
                val methods = obj.optJSONArray("supportedGenerationMethods")
                val supportsGenerate =
                    (0 until (methods?.length() ?: 0)).any {
                        methods?.optString(it) == "generateContent"
                    }
                if (!supportsGenerate) continue
                val id = obj.optString("name").removePrefix("models/").takeIf { it.isNotBlank() } ?: continue
                val displayName = obj.optString("displayName").ifBlank { id }
                add(
                    AiModelOption(
                        id = id,
                        displayName = displayName,
                        maxOutputTokens = obj.optInt("outputTokenLimit").takeIf { it > 0 },
                    ),
                )
            }
        }
    }


    private fun apiException(
        status: Int,
        raw: String,
    ): AiServiceException {
        val message =
            runCatching { JSONObject(raw).readErrorMessage() }.getOrNull()
                // Not truncated: the provider's own wording is the only actionable part of the
                // failure, and it is what ends up in the error log file.
                ?: raw.ifBlank { "HTTP $status" }
        return AiServiceException("AI API failed ($status): $message", status = status)
    }

    /**
     * Replays a rejected request with progressively weaker parameters until the provider accepts it
     * or nothing is left to give up.
     *
     * Providers do not agree on which optional parameters they support, and they reject unsupported
     * ones outright rather than ignoring them. Without this, requesting structured output or a
     * task sized token budget would turn configurations that work today into hard failures.
     *
     * Only the failing parameter is weakened on each pass, so a request never loses capability it
     * did not have to.
     */
    private suspend fun negotiate(
        model: String,
        initialPlan: AiRequestPlan,
        send: suspend (AiRequestPlan) -> AiHttpResult,
    ): AiNegotiation {
        var plan =
            if (model in temperatureRejectingModels) initialPlan.copy(includeTemperature = false) else initialPlan
        var result = send(plan)
        var attempts = 0
        while (result.status !in 200..299 && attempts < MaxNegotiationRetries) {
            val next = plan.degradedFor(result) ?: return AiNegotiation(result, plan)
            if (plan.includeTemperature && !next.includeTemperature) temperatureRejectingModels += model
            Timber.tag(AiLogTag).w(
                "Model %s rejected a request parameter (HTTP %d); retrying with schema=%b maxTokens=%d field=%s temperature=%b",
                model,
                result.status,
                next.schema != null,
                next.maxTokens,
                if (next.useLegacyMaxTokensField) "max_tokens" else "max_completion_tokens",
                next.includeTemperature,
            )
            plan = next
            result = send(plan)
            attempts++
        }
        return AiNegotiation(result, plan)
    }

    /**
     * Models that rejected an explicit temperature, so later requests leave it out up front instead
     * of paying for a rejected round trip every time.
     */
    private val temperatureRejectingModels: MutableSet<String> =
        java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * Chooses the single parameter to give up on, or `null` when the failure is not about a
     * parameter at all. The status alone is not enough — a plain "invalid api key" is also a 400 —
     * so the response body has to name the offending field first.
     */
    private fun AiRequestPlan.degradedFor(result: AiHttpResult): AiRequestPlan? {
        if (result.status !in parameterRejectionStatuses) return null
        val body = result.raw.lowercase()
        return when {
            schema != null && schemaRejectionMarkers.any(body::contains) -> copy(schema = null)

            // e.g. Anthropic: "`temperature` may only be set to 1 when thinking is enabled", OpenAI:
            // "Unsupported parameter: 'temperature'". Leaving it out selects the model default.
            includeTemperature && body.contains("temperature") -> copy(includeTemperature = false)

            // Newer OpenAI models reject `max_tokens` and name the replacement in the error, so the
            // budget is fine and only the field needs renaming. Checked before the size reduction
            // because that message also mentions a token field.
            useLegacyMaxTokensField && body.contains("max_completion_tokens") ->
                copy(useLegacyMaxTokensField = false)

            maxTokens > MinTokenBudget && body.indicatesTokenBudgetTooLarge() ->
                copy(maxTokens = maxOf(MinTokenBudget, maxTokens / 2))

            else -> null
        }
    }

    /**
     * A token field named together with a magnitude complaint. Matching the field name alone would
     * treat every error that happens to mention `max_tokens` as an oversized budget.
     */
    private fun String.indicatesTokenBudgetTooLarge(): Boolean =
        tokenBudgetFieldMarkers.any(::contains) && tokenBudgetMagnitudeMarkers.any(::contains)

    private const val MaxNegotiationRetries = 3

    /** Halving stops here: below this the tasks cannot produce a usable answer anyway. */
    private const val MinTokenBudget = 512

    /**
     * Statuses a provider uses to reject a request parameter.
     *
     * 5xx is deliberately absent: a genuine upstream failure whose body happens to mention a token
     * field would otherwise be replayed three times with a shrinking budget, tripling the latency of
     * a hard failure and logging a budget that was never the problem.
     */
    private val parameterRejectionStatuses = setOf(400, 404, 405, 422)

    private val schemaRejectionMarkers =
        listOf(
            "response_format",
            "responseformat",
            "json_schema",
            "jsonschema",
            "response_schema",
            "responseschema",
            "response_mime_type",
            "responsemimetype",
            "structured output",
        )

    private val tokenBudgetFieldMarkers =
        listOf(
            "max_tokens",
            "max_completion_tokens",
            "max_output_tokens",
            "maxoutputtokens",
        )

    private val tokenBudgetMagnitudeMarkers =
        listOf(
            "less than",
            "at most",
            "maximum",
            "exceed",
            "too large",
            "greater than",
            "must be",
            "limit",
        )

    private fun AiResponseSchema.toOpenAiResponseFormat(): JSONObject =
        JSONObject()
            .put("type", "json_schema")
            .put(
                "json_schema",
                JSONObject()
                    .put("name", name)
                    .put("strict", true)
                    .put("schema", schema),
            )
}

/** Raw transport outcome, so a rejected request can be inspected and replayed. */
private data class AiHttpResult(
    val status: Int,
    val raw: String,
)

/** The optional request parameters that can be given up when a provider rejects them. */
private data class AiRequestPlan(
    val schema: AiResponseSchema?,
    val maxTokens: Int,
    val useLegacyMaxTokensField: Boolean = true,
    /**
     * Reasoning models only accept their default sampling temperature: Anthropic rejects any other
     * value while (adaptive) thinking is on, and OpenAI's reasoning models reject the field outright.
     */
    val includeTemperature: Boolean = true,
)

/** The accepted (or finally rejected) response together with the plan that produced it. */
private data class AiNegotiation(
    val result: AiHttpResult,
    val plan: AiRequestPlan,
)
