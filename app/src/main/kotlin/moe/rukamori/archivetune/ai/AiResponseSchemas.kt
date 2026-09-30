/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ai

import org.json.JSONArray
import org.json.JSONObject

/** Tag used for every AI diagnostic, so [moe.rukamori.archivetune.errorlog.ErrorType] files it under AI. */
internal const val AiLogTag = "AiIntegration"

/**
 * A structured-output contract sent alongside a request.
 *
 * Asking a model to "return only JSON" is a suggestion; a schema is a constraint the provider
 * enforces, which is what stops a reply from arriving wrapped in prose or a markdown fence. Both
 * dialects are carried because OpenAI-compatible endpoints take a `json_schema` response format
 * while Gemini takes a bare schema object, and a request that has to fall back to the other provider
 * must not lose the contract on the way.
 *
 * @param name identifier required by the OpenAI `json_schema` response format.
 * @param schema JSON Schema for OpenAI-compatible endpoints.
 * @param geminiSchema the same shape in Gemini's `responseSchema` dialect.
 */
data class AiResponseSchema(
    val name: String,
    val schema: JSONObject,
    val geminiSchema: JSONObject,
)

/** The response contracts used by the app's AI features. */
object AiResponseSchemas {
    /** `{"lines": ["translated line", ...]}` — one string per input line, in order. */
    fun lyrics(): AiResponseSchema {
        val schema =
            JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    JSONObject().put(
                        "lines",
                        JSONObject()
                            .put("type", "array")
                            .put("items", JSONObject().put("type", "string")),
                    ),
                ).put("required", JSONArray().put("lines"))
                .put("additionalProperties", false)

        val geminiSchema =
            JSONObject()
                .put("type", "OBJECT")
                .put(
                    "properties",
                    JSONObject().put(
                        "lines",
                        JSONObject()
                            .put("type", "ARRAY")
                            .put("items", JSONObject().put("type", "STRING")),
                    ),
                ).put("required", JSONArray().put("lines"))

        return AiResponseSchema(name = "lyrics_translation", schema = schema, geminiSchema = geminiSchema)
    }

    /**
     * `{"mixes":[{"title","description","songIds":[...],"recommendations":[{"title","artist"}]}]}`
     *
     * Matches what `RefreshLibraryTopMixesUseCase` parses; a reply that drifts from this shape
     * silently produces no mixes at all rather than an error.
     */
    fun topMixes(): AiResponseSchema {
        val recommendation =
            JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    JSONObject()
                        .put("title", JSONObject().put("type", "string"))
                        .put("artist", JSONObject().put("type", "string")),
                ).put("required", JSONArray().put("title").put("artist"))
                .put("additionalProperties", false)

        val mix =
            JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    JSONObject()
                        .put("title", JSONObject().put("type", "string"))
                        .put("description", JSONObject().put("type", "string"))
                        .put(
                            "songIds",
                            JSONObject()
                                .put("type", "array")
                                .put("items", JSONObject().put("type", "string")),
                        ).put(
                            "recommendations",
                            JSONObject().put("type", "array").put("items", recommendation),
                        ),
                ).put(
                    "required",
                    JSONArray().put("title").put("description").put("songIds").put("recommendations"),
                ).put("additionalProperties", false)

        val schema =
            JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    JSONObject().put("mixes", JSONObject().put("type", "array").put("items", mix)),
                ).put("required", JSONArray().put("mixes"))
                .put("additionalProperties", false)

        val geminiRecommendation =
            JSONObject()
                .put("type", "OBJECT")
                .put(
                    "properties",
                    JSONObject()
                        .put("title", JSONObject().put("type", "STRING"))
                        .put("artist", JSONObject().put("type", "STRING")),
                ).put("required", JSONArray().put("title").put("artist"))

        val geminiMix =
            JSONObject()
                .put("type", "OBJECT")
                .put(
                    "properties",
                    JSONObject()
                        .put("title", JSONObject().put("type", "STRING"))
                        .put("description", JSONObject().put("type", "STRING"))
                        .put(
                            "songIds",
                            JSONObject()
                                .put("type", "ARRAY")
                                .put("items", JSONObject().put("type", "STRING")),
                        ).put(
                            "recommendations",
                            JSONObject().put("type", "ARRAY").put("items", geminiRecommendation),
                        ),
                ).put("required", JSONArray().put("title").put("songIds"))

        val geminiSchema =
            JSONObject()
                .put("type", "OBJECT")
                .put(
                    "properties",
                    JSONObject().put("mixes", JSONObject().put("type", "ARRAY").put("items", geminiMix)),
                ).put("required", JSONArray().put("mixes"))

        return AiResponseSchema(name = "library_top_mixes", schema = schema, geminiSchema = geminiSchema)
    }
}
