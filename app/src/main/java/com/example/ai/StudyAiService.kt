package com.example.ai

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

private const val TAG = "StudyAiService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class ChatTurn(
    val isUser: Boolean,
    val text: String,
)

class StudyAiService {

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        systemInstructionText: String,
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = content { text(systemInstructionText) },
    )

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

    private val summaryPrimaryModel by lazy {
        createModel(PRIMARY_MODEL, ThinkingLevel.LOW, summarySystemPrompt)
    }
    private val summaryFallbackModel by lazy {
        createModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, summarySystemPrompt)
    }

    private val questionsPrimaryModel by lazy {
        createModel(PRIMARY_MODEL, ThinkingLevel.LOW, questionsSystemPrompt)
    }
    private val questionsFallbackModel by lazy {
        createModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, questionsSystemPrompt)
    }

    private val chatPrimaryModel by lazy {
        createModel(PRIMARY_MODEL, ThinkingLevel.LOW, chatSystemPrompt)
    }
    private val chatFallbackModel by lazy {
        createModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, chatSystemPrompt)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private fun streamWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel, emitChunk: suspend (String) -> Unit) -> Unit,
    ): Flow<String> = flow {
        var emittedAnyText = false
        try {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                block(primary) { accumulated ->
                    emittedAnyText = true
                    emit(accumulated)
                }
            }
            return@flow
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e) || emittedAnyText) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; failing over to $FALLBACK_MODEL", e)
        }

        if (emittedAnyText) {
            // Avoid overwriting partial output from primary on a mid-stream timeout
            throw IllegalStateException("Response interrupted after partial output. Please retry.")
        }

        withTimeout(FALLBACK_TIMEOUT_MS) {
            block(fallback) { accumulated ->
                emit(accumulated)
            }
        }
    }

    fun streamSummary(
        pdfBytes: ByteArray,
        fromPage: Int,
        toPage: Int,
        totalPages: Int,
    ): Flow<String> = streamWithFallback(
        primary = summaryPrimaryModel,
        fallback = summaryFallbackModel,
    ) { model, emitChunk ->
        val prompt = content {
            inlineData(pdfBytes, "application/pdf")
            text(
                "These attached PDF pages represent pages $fromPage to $toPage of a $totalPages-page document. " +
                    "Write a comprehensive, clearly structured study summary covering all key topics, main ideas, definitions, and takeaways. " +
                    "Remember: write your ENTIRE response in the exact same language as the text inside these PDF pages.",
            )
        }
        val buffer = StringBuilder()
        model.generateContentStream(prompt).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                buffer.append(delta)
                emitChunk(buffer.toString())
            }
        }
    }

    fun streamTenQuestions(
        pdfBytes: ByteArray,
        fromPage: Int,
        toPage: Int,
    ): Flow<String> = streamWithFallback(
        primary = questionsPrimaryModel,
        fallback = questionsFallbackModel,
    ) { model, emitChunk ->
        val prompt = content {
            inlineData(pdfBytes, "application/pdf")
            text(
                "Generate exactly 10 important study and comprehension questions with clear, accurate answers strictly based on the attached PDF pages (original document pages $fromPage to $toPage). " +
                    "Remember: write ALL questions, answers, and headings in the exact same language as the text inside these PDF pages.",
            )
        }
        val buffer = StringBuilder()
        model.generateContentStream(prompt).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                buffer.append(delta)
                emitChunk(buffer.toString())
            }
        }
    }

    fun streamChatReply(
        pdfBytes: ByteArray,
        fromPage: Int,
        toPage: Int,
        previousTurns: List<ChatTurn>,
        userQuestion: String,
    ): Flow<String> = streamWithFallback(
        primary = chatPrimaryModel,
        fallback = chatFallbackModel,
    ) { model, emitChunk ->
        val history = buildList<Content> {
            add(
                content("user") {
                    inlineData(pdfBytes, "application/pdf")
                    text(
                        "Here are the active extracted PDF pages (pages $fromPage to $toPage). " +
                            "Use ONLY these pages as context for our conversation. " +
                            "Reply in the PDF's original language unless I ask in another language or request a specific language.",
                    )
                },
            )
            add(
                content("model") {
                    text("Understood. I am ready to answer questions strictly about pages $fromPage to $toPage.")
                },
            )
            previousTurns.forEach { turn ->
                add(
                    content(if (turn.isUser) "user" else "model") {
                        text(turn.text)
                    },
                )
            }
        }

        val chat = model.startChat(history = history)
        val buffer = StringBuilder()
        chat.sendMessageStream(userQuestion).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                buffer.append(delta)
                emitChunk(buffer.toString())
            }
        }
    }
}
