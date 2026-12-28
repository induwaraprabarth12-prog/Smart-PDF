package com.example.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.ai.ChatTurn
import com.example.ai.MissingApiKeyException
import com.example.ai.StudyAiService
import com.example.pdf.ExtractedPdfRange
import com.example.pdf.LoadedPdfDocument
import com.example.pdf.PdfRangeExtractor
import com.example.pdf.formatByteSize
import com.example.settings.ApiSettingsRepository
import com.example.settings.GeminiApiSettings
import com.example.settings.GeminiModelOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

private const val TAG = "StudyViewModel"
private const val DEFAULT_BLOCK_SIZE = 20

enum class StudyTab(val labelRes: Int) {
    SUMMARY(R.string.tab_summary),
    QUESTIONS(R.string.tab_questions),
    CHAT(R.string.tab_chat),
}

sealed interface GenerationState {
    data object Idle : GenerationState
    data class Loading(val statusText: String) : GenerationState
    data class Streaming(val text: String) : GenerationState
    data class Success(val text: String) : GenerationState
    data class Error(val message: String) : GenerationState
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val isStreaming: Boolean = false,
    val isError: Boolean = false,
)

data class StudyUiState(
    val apiSettings: GeminiApiSettings = GeminiApiSettings(),
    val showSettingsSheet: Boolean = false,
    val showMissingKeyDialog: Boolean = false,
    val isImportingPdf: Boolean = false,
    val importError: String? = null,
    val document: LoadedPdfDocument? = null,
    val extractedRange: ExtractedPdfRange? = null,
    val activeFromPage: Int = 1,
    val activeToPage: Int = 1,
    val fromPageInput: String = "1",
    val toPageInput: String = "20",
    val rangeValidationError: String? = null,
    val selectedTab: StudyTab = StudyTab.SUMMARY,
    val summaryState: GenerationState = GenerationState.Idle,
    val questionsState: GenerationState = GenerationState.Idle,
    val chatMessages: List<ChatMessage> = emptyList(),
    val chatInput: String = "",
    val isChatResponding: Boolean = false,
) {
    val hasDocument: Boolean get() = document != null

    val hasApiKey: Boolean get() = apiSettings.hasApiKey

    val hasNext20Range: Boolean
        get() = document != null && activeToPage < document.totalPages

    val hasPrev20Range: Boolean
        get() = document != null && activeFromPage > 1

    val nextRangeStart: Int
        get() = (activeToPage + 1).coerceAtMost(document?.totalPages ?: 1)

    val nextRangeEnd: Int
        get() = (nextRangeStart + DEFAULT_BLOCK_SIZE - 1).coerceAtMost(document?.totalPages ?: 1)

    val prevRangeStart: Int
        get() = (activeFromPage - DEFAULT_BLOCK_SIZE).coerceAtLeast(1)

    val prevRangeEnd: Int
        get() = (activeFromPage - 1).coerceAtLeast(1)

    val extractedSizeLabel: String?
        get() = extractedRange?.let { formatByteSize(it.sizeBytes) }
}

sealed interface StudyUiEvent {
    data class ShowSnackbar(val message: String) : StudyUiEvent
}

class StudyViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = ApiSettingsRepository(application.applicationContext)
    private val pdfExtractor = PdfRangeExtractor(application.applicationContext)
    private val aiService = StudyAiService()

    private val _uiState = MutableStateFlow(StudyUiState())
    val uiState: StateFlow<StudyUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<StudyUiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<StudyUiEvent> = _events.asSharedFlow()

    private var activeSummaryJob: Job? = null
    private var activeQuestionsJob: Job? = null
    private var activeChatJob: Job? = null
    private var activeImportJob: Job? = null

    init {
        viewModelScope.launch {
            settingsRepository.settingsFlow.collect { savedSettings ->
                _uiState.update { it.copy(apiSettings = savedSettings) }
            }
        }
    }

    fun openSettings() {
        _uiState.update { it.copy(showSettingsSheet = true, showMissingKeyDialog = false) }
    }

    fun dismissSettings() {
        _uiState.update { it.copy(showSettingsSheet = false) }
    }

    fun dismissMissingKeyDialog() {
        _uiState.update { it.copy(showMissingKeyDialog = false) }
    }

    fun saveSettings(
        apiKey: String,
        selectedOption: GeminiModelOption,
        customModelName: String,
    ) {
        viewModelScope.launch {
            try {
                settingsRepository.saveSettings(apiKey, selectedOption, customModelName)
                val resolvedModel = if (selectedOption.isCustom) customModelName.trim() else selectedOption.id
                _uiState.update {
                    it.copy(
                        showSettingsSheet = false,
                        showMissingKeyDialog = false,
                    )
                }
                _events.tryEmit(
                    StudyUiEvent.ShowSnackbar(
                        getString(R.string.settings_saved_snackbar, resolvedModel),
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save settings", e)
                _events.tryEmit(
                    StudyUiEvent.ShowSnackbar(
                        e.localizedMessage ?: "Could not save settings.",
                    ),
                )
            }
        }
    }

    fun selectTab(tab: StudyTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun onFromPageInputChanged(value: String) {
        val digitsOnly = value.filter { it.isDigit() }.take(5)
        _uiState.update { it.copy(fromPageInput = digitsOnly, rangeValidationError = null) }
    }

    fun onToPageInputChanged(value: String) {
        val digitsOnly = value.filter { it.isDigit() }.take(5)
        _uiState.update { it.copy(toPageInput = digitsOnly, rangeValidationError = null) }
    }

    fun onChatInputChanged(value: String) {
        _uiState.update { it.copy(chatInput = value) }
    }

    private fun requireApiKeyOrPrompt(): Boolean {
        if (!_uiState.value.apiSettings.hasApiKey) {
            _uiState.update { it.copy(showMissingKeyDialog = true) }
            return false
        }
        return true
    }

    fun importAndSummarizePdf(uri: Uri) {
        cancelAllWork()
        activeImportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isImportingPdf = true,
                    importError = null,
                    rangeValidationError = null,
                    selectedTab = StudyTab.SUMMARY,
                )
            }
            try {
                val doc = pdfExtractor.importPdf(uri)
                val firstTo = minOf(DEFAULT_BLOCK_SIZE, doc.totalPages)
                val hasKey = _uiState.value.apiSettings.hasApiKey
                _uiState.update {
                    it.copy(
                        isImportingPdf = false,
                        document = doc,
                        extractedRange = null,
                        activeFromPage = 1,
                        activeToPage = firstTo,
                        fromPageInput = "1",
                        toPageInput = firstTo.toString(),
                        summaryState = if (hasKey) {
                            GenerationState.Loading(
                                getString(R.string.status_extracting_pages_format, 1, firstTo),
                            )
                        } else {
                            GenerationState.Error(getString(R.string.missing_key_message))
                        },
                        questionsState = GenerationState.Idle,
                        chatMessages = emptyList(),
                        chatInput = "",
                        isChatResponding = false,
                        showMissingKeyDialog = !hasKey,
                    )
                }
                if (hasKey) {
                    loadRangeAndSummarize(doc, 1, firstTo, notifyChatReset = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to import PDF", e)
                val message = e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: getString(R.string.error_pdf_read_failed)
                _uiState.update {
                    it.copy(
                        isImportingPdf = false,
                        importError = message,
                    )
                }
            }
        }
    }

    fun summarizeNext20Pages() {
        val state = _uiState.value
        val doc = state.document ?: return
        if (!state.hasNext20Range) return
        if (!requireApiKeyOrPrompt()) return
        switchToRangeAndSummarize(doc, state.nextRangeStart, state.nextRangeEnd)
    }

    fun summarizePrevious20Pages() {
        val state = _uiState.value
        val doc = state.document ?: return
        if (!state.hasPrev20Range) return
        if (!requireApiKeyOrPrompt()) return
        switchToRangeAndSummarize(doc, state.prevRangeStart, state.prevRangeEnd)
    }

    fun summarizeCustomRange() {
        val state = _uiState.value
        val doc = state.document ?: return
        val from = state.fromPageInput.toIntOrNull()
        val to = state.toPageInput.toIntOrNull()

        if (from == null || to == null || from < 1 || to < from || to > doc.totalPages) {
            _uiState.update {
                it.copy(
                    rangeValidationError = getString(R.string.error_invalid_range, doc.totalPages),
                )
            }
            return
        }
        if (!requireApiKeyOrPrompt()) return
        switchToRangeAndSummarize(doc, from, to)
    }

    fun retrySummary() {
        val state = _uiState.value
        val doc = state.document ?: return
        if (!requireApiKeyOrPrompt()) return
        loadRangeAndSummarize(
            doc = doc,
            fromPage = state.activeFromPage,
            toPage = state.activeToPage,
            notifyChatReset = false,
        )
    }

    private fun switchToRangeAndSummarize(
        doc: LoadedPdfDocument,
        fromPage: Int,
        toPage: Int,
    ) {
        val previousState = _uiState.value
        val rangeChanged = fromPage != previousState.activeFromPage || toPage != previousState.activeToPage
        val hadChat = previousState.chatMessages.isNotEmpty()

        activeSummaryJob?.cancel()
        activeQuestionsJob?.cancel()
        activeChatJob?.cancel()

        _uiState.update {
            it.copy(
                activeFromPage = fromPage,
                activeToPage = toPage,
                fromPageInput = fromPage.toString(),
                toPageInput = toPage.toString(),
                rangeValidationError = null,
                selectedTab = StudyTab.SUMMARY,
                questionsState = if (rangeChanged) GenerationState.Idle else it.questionsState,
                chatMessages = if (rangeChanged) emptyList() else it.chatMessages,
                chatInput = if (rangeChanged) "" else it.chatInput,
                isChatResponding = false,
            )
        }

        loadRangeAndSummarize(
            doc = doc,
            fromPage = fromPage,
            toPage = toPage,
            notifyChatReset = rangeChanged && hadChat,
        )
    }

    private fun loadRangeAndSummarize(
        doc: LoadedPdfDocument,
        fromPage: Int,
        toPage: Int,
        notifyChatReset: Boolean,
    ) {
        val settings = _uiState.value.apiSettings
        if (!settings.hasApiKey) {
            _uiState.update {
                it.copy(
                    showMissingKeyDialog = true,
                    summaryState = GenerationState.Error(getString(R.string.missing_key_message)),
                )
            }
            return
        }

        activeSummaryJob?.cancel()
        activeSummaryJob = viewModelScope.launch {
            if (notifyChatReset) {
                _events.tryEmit(
                    StudyUiEvent.ShowSnackbar(
                        getString(R.string.snackbar_chat_reset_format, fromPage, toPage),
                    ),
                )
            }

            _uiState.update {
                it.copy(
                    summaryState = GenerationState.Loading(
                        getString(R.string.status_extracting_pages_format, fromPage, toPage),
                    ),
                )
            }

            try {
                val existing = _uiState.value.extractedRange
                val extracted = if (existing != null && existing.fromPage == fromPage && existing.toPage == toPage) {
                    existing
                } else {
                    pdfExtractor.extractRange(doc.file, fromPage, toPage)
                }

                _uiState.update {
                    it.copy(
                        extractedRange = extracted,
                        summaryState = GenerationState.Loading(
                            getString(R.string.status_summarizing_format, fromPage, toPage),
                        ),
                    )
                }

                val summaryText = aiService.generateSummary(
                    apiKey = settings.apiKey,
                    modelId = settings.resolvedModelId,
                    pdfBytes = extracted.bytes,
                    fromPage = fromPage,
                    toPage = toPage,
                    totalPages = doc.totalPages,
                )

                _uiState.update { it.copy(summaryState = GenerationState.Success(summaryText)) }
            } catch (e: MissingApiKeyException) {
                _uiState.update {
                    it.copy(
                        showMissingKeyDialog = true,
                        summaryState = GenerationState.Error(getString(R.string.missing_key_message)),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Summary generation failed", e)
                _uiState.update {
                    it.copy(
                        summaryState = GenerationState.Error(
                            e.localizedMessage ?: "Failed to generate summary. Please try again.",
                        ),
                    )
                }
            }
        }
    }

    fun generateTenQuestions() {
        val state = _uiState.value
        val doc = state.document ?: return
        if (!requireApiKeyOrPrompt()) return
        val settings = state.apiSettings
        val fromPage = state.activeFromPage
        val toPage = state.activeToPage

        activeQuestionsJob?.cancel()
        activeQuestionsJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    questionsState = GenerationState.Loading(
                        getString(R.string.status_generating_questions_format, fromPage, toPage),
                    ),
                )
            }

            try {
                val extracted = ensureExtractedRange(doc, fromPage, toPage)
                val questionsText = aiService.generateTenQuestions(
                    apiKey = settings.apiKey,
                    modelId = settings.resolvedModelId,
                    pdfBytes = extracted.bytes,
                    fromPage = fromPage,
                    toPage = toPage,
                )

                _uiState.update { it.copy(questionsState = GenerationState.Success(questionsText)) }
            } catch (e: MissingApiKeyException) {
                _uiState.update {
                    it.copy(
                        showMissingKeyDialog = true,
                        questionsState = GenerationState.Error(getString(R.string.missing_key_message)),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Questions generation failed", e)
                _uiState.update {
                    it.copy(
                        questionsState = GenerationState.Error(
                            e.localizedMessage ?: "Failed to generate questions. Please try again.",
                        ),
                    )
                }
            }
        }
    }

    fun sendChatMessage(overridePrompt: String? = null) {
        val state = _uiState.value
        val doc = state.document ?: return
        if (state.isChatResponding) return

        val question = (overridePrompt ?: state.chatInput).trim()
        if (question.isEmpty()) return

        if (!requireApiKeyOrPrompt()) return
        val settings = state.apiSettings

        val fromPage = state.activeFromPage
        val toPage = state.activeToPage

        val priorTurns = state.chatMessages
            .filter { !it.isError && it.text.isNotBlank() }
            .map { ChatTurn(isUser = it.isUser, text = it.text) }

        val userMessage = ChatMessage(isUser = true, text = question)
        val assistantMsgId = UUID.randomUUID().toString()
        val placeholderReply = ChatMessage(
            id = assistantMsgId,
            isUser = false,
            text = "",
            isStreaming = true,
        )

        _uiState.update {
            it.copy(
                chatMessages = it.chatMessages + userMessage + placeholderReply,
                chatInput = if (overridePrompt == null) "" else it.chatInput,
                isChatResponding = true,
            )
        }

        activeChatJob?.cancel()
        activeChatJob = viewModelScope.launch {
            try {
                val extracted = ensureExtractedRange(doc, fromPage, toPage)
                val replyText = aiService.sendChatReply(
                    apiKey = settings.apiKey,
                    modelId = settings.resolvedModelId,
                    pdfBytes = extracted.bytes,
                    fromPage = fromPage,
                    toPage = toPage,
                    previousTurns = priorTurns,
                    userQuestion = question,
                )

                _uiState.update { current ->
                    current.copy(
                        isChatResponding = false,
                        chatMessages = current.chatMessages.map { msg ->
                            if (msg.id == assistantMsgId) {
                                msg.copy(text = replyText, isStreaming = false)
                            } else {
                                msg
                            }
                        },
                    )
                }
            } catch (e: MissingApiKeyException) {
                _uiState.update { it.copy(showMissingKeyDialog = true) }
                markChatMessageError(assistantMsgId, getString(R.string.missing_key_message))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat reply failed", e)
                markChatMessageError(
                    assistantMsgId,
                    e.localizedMessage ?: "Failed to answer question. Please try again.",
                )
            }
        }
    }

    fun resetChat() {
        activeChatJob?.cancel()
        _uiState.update {
            it.copy(
                chatMessages = emptyList(),
                chatInput = "",
                isChatResponding = false,
            )
        }
    }

    private fun markChatMessageError(messageId: String, errorText: String) {
        _uiState.update { current ->
            current.copy(
                isChatResponding = false,
                chatMessages = current.chatMessages.map { msg ->
                    if (msg.id == messageId) {
                        msg.copy(text = errorText, isStreaming = false, isError = true)
                    } else {
                        msg
                    }
                },
            )
        }
    }

    private suspend fun ensureExtractedRange(
        doc: LoadedPdfDocument,
        fromPage: Int,
        toPage: Int,
    ): ExtractedPdfRange {
        val current = _uiState.value.extractedRange
        if (current != null && current.fromPage == fromPage && current.toPage == toPage) {
            return current
        }
        val extracted = pdfExtractor.extractRange(doc.file, fromPage, toPage)
        _uiState.update { it.copy(extractedRange = extracted) }
        return extracted
    }

    private fun cancelAllWork() {
        activeImportJob?.cancel()
        activeSummaryJob?.cancel()
        activeQuestionsJob?.cancel()
        activeChatJob?.cancel()
    }

    private fun getString(resId: Int, vararg formatArgs: Any): String =
        getApplication<Application>().getString(resId, *formatArgs)
}
