package com.example.ai

import android.util.Base64
import android.util.Log
import com.example.settings.ApiSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "StudyAiService"
private const val GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

data class ChatTurn(
    val isUser: Boolean,
    val text: String,
)

class MissingApiKeyException : IllegalStateException(
    "Please enter and save your Google AI Studio API Key in Settings first.",
)

class GeminiApiException(
    val statusCode: Int,
    override val message: String,
) : IOException(message)

class StudyAiService {

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private val summarySystemPrompt = """
        You are an expert academic study assistant analyzing extracted PDF pages.
        STRICT LANGUAGE RULE:
        - Detect the primary language of the text inside the attached PDF pages (for example: Sinhala, Tamil, English, Hindi, Arabic, French, etc.).
        - Write your ENTIRE summary — including ALL headings, bullet points, key terms, and takeaway labels — in that EXACT SAME language.
        - Do NOT switch to English headings when the PDF is in another language (e.g., if the PDF is in Sinhala, output 100% in Sinhala; keep only proper nouns/formulas/abbreviations if originally in Latin script).

        FORMATTING RULES:
        - Produce a well-structured, comprehensive study summary using clean Markdown:
          - Use `##` headings for major sections and topics.
          - Use bullet points (`-`) for key facts, definitions, and concepts.
          - Use **bold** for essential terminology, formulas, dates, and takeaways.
        - Base your summary strictly on the attached PDF pages. Do not invent facts from outside the document.
    """.trimIndent()

    private val questionsSystemPrompt = """
        You are an expert educator creating exam-ready comprehension questions from extracted PDF pages.
        STRICT LANGUAGE RULE:
        - Detect the primary language of the text inside the attached PDF pages (for example: Sinhala, Tamil, English, etc.).
        - Write ALL 10 questions, ALL answers, and ALL labels/headings in that EXACT SAME language.
        - Do NOT output English labels when the PDF is in another language (e.g., if the PDF is in Sinhala, every question and answer must be in Sinhala).

        CONTENT & FORMATTING RULES:
        - Generate EXACTLY 10 important, high-value study/comprehension questions along with clear, accurate answers strictly grounded in the attached pages.
        - Cover main concepts, definitions, cause-and-effect relationships, comparisons, and practical applications found in these pages.
        - Format cleanly in Markdown:
          - Number each question clearly as `### 1. ...` through `### 10. ...`
          - Follow each question with its answer in a clear paragraph with **bold** key terms and bullet points where helpful.
    """.trimIndent()

    private val chatSystemPrompt = """
        You are a helpful, context-aware multilingual study tutor answering questions strictly about the attached PDF page range.
        STRICT MULTILINGUAL RULE:
        - By DEFAULT, respond in the exact original language of the text inside the attached PDF pages (e.g., if the PDF is in Sinhala, reply in Sinhala; if English, reply in English).
        - EXCEPTION: If the user writes their message in a different language OR explicitly asks for the answer in another language (for example: "Explain this in Sinhala", "Translate to English", "Answer in Tamil", or typing directly in Sinhala/Tamil/etc.), IMMEDIATELY respond in the user's requested/used language.

        GROUNDING & FORMATTING RULES:
        - Answer clearly and accurately using the attached PDF pages. If a detail is not present in the current page range, politely state that (in the appropriate response language).
        - Use clean Markdown formatting (headings, bullet points, **bold** key terms) to make explanations easy to study.
    """.trimIndent()

    suspend fun generateSummary(
        apiKey: String,
        modelId: String,
        pdfBytes: ByteArray,
        fromPage: Int,
        toPage: Int,
        totalPages: Int,
    ): String {
        val promptText = "These attached PDF pages represent pages $fromPage to $toPage of a $totalPages-page document. " +
            "Write a comprehensive, clearly structured study summary covering all key topics, main ideas, definitions, and takeaways. " +
            "Remember: write your ENTIRE response in the exact same language as the text inside these PDF pages."

        val contents = JSONArray().apply {
            put(
                userContentWithPdf(
                    pdfBytes = pdfBytes,
                    text = promptText,
                ),
            )
        }
        return callGenerateContent(
            apiKey = apiKey,
            modelId = modelId,
            systemPrompt = summarySystemPrompt,
            contents = contents,
        )
    }

    suspend fun generateTenQuestions(
        apiKey: String,
        modelId: String,
        pdfBytes: ByteArray,
        fromPage: Int,
        toPage: Int,
    ): String {
        val promptText = "Generate exactly 10 important study and comprehension questions with clear, accurate answers strictly based on the attached PDF pages (original document pages $fromPage to $toPage). " +
            "Remember: write ALL questions, answers, and headings in the exact same language as the text inside these PDF pages."

        val contents = JSONArray().apply {
            put(
                userContentWithPdf(
                    pdfBytes = pdfBytes,
                    text = promptText,
                ),
            )
        }
        return callGenerateContent(
            apiKey = apiKey,
            modelId = modelId,
            systemPrompt = questionsSystemPrompt,
            contents = contents,
        )
    }

    suspend fun sendChatReply(
        apiKey: String,
        modelId: String,
        pdfBytes: ByteArray,
        fromPage: Int,
        toPage: Int,
        previousTurns: List<ChatTurn>,
        userQuestion: String,
    ): String {
        val contents = JSONArray().apply {
            put(
                userContentWithPdf(
                    pdfBytes = pdfBytes,
                    text = "Here are the active extracted PDF pages (pages $fromPage to $toPage). " +
                        "Use ONLY these pages as context for our conversation. " +
                        "Reply in the PDF's original language unless I ask in another language or request a specific language.",
                ),
            )
            put(
                textContent(
                    role = "model",
                    text = "Understood. I am ready to answer questions strictly about pages $fromPage to $toPage.",
                ),
            )
            previousTurns.forEach { turn ->
                put(
                    textContent(
                        role = if (turn.isUser) "user" else "model",
                        text = turn.text,
                    ),
                )
            }
            put(textContent(role = "user", text = userQuestion))
        }

        return callGenerateContent(
            apiKey = apiKey,
            modelId = modelId,
            systemPrompt = chatSystemPrompt,
            contents = contents,
        )
    }

    private fun userContentWithPdf(pdfBytes: ByteArray, text: String): JSONObject {
        val base64Pdf = Base64.encodeToString(pdfBytes, Base64.NO_WRAP)
        return JSONObject().apply {
            put("role", "user")
            put(
                "parts",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put(
                                "inline_data",
                                JSONObject().apply {
                                    put("mime_type", "application/pdf")
                                    put("data", base64Pdf)
                                },
                            )
                        },
                    )
                    put(JSONObject().put("text", text))
                },
            )
        }
    }

    private fun textContent(role: String, text: String): JSONObject = JSONObject().apply {
        put("role", role)
        put("parts", JSONArray().put(JSONObject().put("text", text)))
    }

    private suspend fun callGenerateContent(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        contents: JSONArray,
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            throw MissingApiKeyException()
        }

        val cleanModel = modelId.trim()
        if (!ApiSettingsRepository.isValidModelId(cleanModel)) {
            throw GeminiApiException(
                statusCode = 400,
                message = "Invalid Gemini model name '$cleanModel'. Open Settings to choose a valid model.",
            )
        }

        val encodedModel = URLEncoder.encode(cleanModel, "UTF-8")
        val endpointUrl = "$GEMINI_BASE_URL/$encodedModel:generateContent"

        val requestPayload = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemPrompt)),
                ),
            )
            put("contents", contents)
        }.toString()

        val request = Request.Builder()
            .url(endpointUrl)
            // Send key via header rather than URL query parameter to avoid leaking it in logs
            .addHeader("x-goog-api-key", cleanKey)
            .addHeader("Content-Type", "application/json")
            .post(requestPayload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val call = httpClient.newCall(request)
        val responseBodyPair = try {
            awaitResponse(call)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw IOException("Request timed out while waiting for Gemini ($cleanModel). Try a smaller page range or a faster model.", e)
        }

        val (statusCode, isSuccessful, rawBody) = responseBodyPair

        if (!isSuccessful) {
            val apiErrorMessage = parseApiError(rawBody, statusCode, cleanModel)
            Log.e(TAG, "Gemini REST API error ($statusCode) for model $cleanModel")
            throw GeminiApiException(statusCode = statusCode, message = apiErrorMessage)
        }

        val text = parseCandidateText(rawBody)
        if (text.isBlank()) {
            throw GeminiApiException(
                statusCode = statusCode,
                message = "Gemini returned an empty response. The content may have been blocked or the model produced no text.",
            )
        }
        text
    }

    private suspend fun awaitResponse(call: Call): Triple<Int, Boolean, String> =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation {
                call.cancel()
            }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(e)
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use { res ->
                            val bodyStr = try {
                                res.body?.string().orEmpty()
                            } catch (e: IOException) {
                                if (continuation.isActive) {
                                    continuation.resumeWithException(e)
                                }
                                return
                            }
                            if (continuation.isActive) {
                                continuation.resume(Triple(res.code, res.isSuccessful, bodyStr))
                            }
                        }
                    }
                },
            )
        }

    private fun parseCandidateText(rawJson: String): String {
        val root = JSONObject(rawJson)
        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            val promptFeedback = root.optJSONObject("promptFeedback")
            val blockReason = promptFeedback?.optString("blockReason").orEmpty()
            if (blockReason.isNotBlank()) {
                throw GeminiApiException(
                    statusCode = 400,
                    message = "Request was blocked by Gemini safety filters ($blockReason).",
                )
            }
            return ""
        }
        val firstCandidate = candidates.getJSONObject(0)
        val content = firstCandidate.optJSONObject("content") ?: return ""
        val parts = content.optJSONArray("parts") ?: return ""
        val buffer = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            // Skip internal thought summaries if returned by thinking models
            if (part.optBoolean("thought", false)) continue
            val text = part.optString("text", "")
            if (text.isNotEmpty()) {
                buffer.append(text)
            }
        }
        return buffer.toString().trim()
    }

    private fun parseApiError(rawJson: String, statusCode: Int, modelId: String): String {
        val extracted = try {
            JSONObject(rawJson).optJSONObject("error")?.optString("message").orEmpty()
        } catch (_: Exception) {
            ""
        }

        return when {
            statusCode == 400 && extracted.contains("API key", ignoreCase = true) ->
                "Invalid Gemini API Key. Please check your key in Settings and save again."
            statusCode == 401 || statusCode == 403 ->
                extracted.ifBlank { "API key rejected or lacks permission. Please verify your key in Settings." }
            statusCode == 404 ->
                "Model \"$modelId\" was not found. Open Settings to select a supported Gemini model."
            statusCode == 429 ->
                extracted.ifBlank { "Rate limit or quota exceeded for $modelId. Try switching to gemini-2.5-flash-lite in Settings." }
            statusCode >= 500 ->
                extracted.ifBlank { "Gemini service is temporarily busy ($statusCode). Please try again shortly." }
            extracted.isNotBlank() -> extracted
            else -> "Gemini API request failed (HTTP $statusCode)."
        }
    }
}
