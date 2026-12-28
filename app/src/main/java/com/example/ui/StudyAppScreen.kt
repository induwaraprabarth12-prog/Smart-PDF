package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Badge
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.ui.components.DocumentControlPanel
import com.example.ui.components.GeminiSettingsBottomSheet
import com.example.ui.components.MissingApiKeyBanner
import com.example.ui.components.MissingApiKeyDialog
import com.example.ui.components.WelcomeUploadScreen
import com.example.ui.screens.ChatTabContent
import com.example.ui.screens.QuestionsTabContent
import com.example.ui.screens.SummaryTabContent
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyAppScreen(
    viewModel: StudyViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val copiedMessage = stringResource(R.string.snackbar_copied)

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importAndSummarizePdf(uri)
        }
    }

    val openPdfPicker = {
        pdfPickerLauncher.launch(arrayOf("application/pdf"))
    }

    val copyToClipboard: (String) -> Unit = { text ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Smart PDF Study Text", text))
        coroutineScope.launch {
            snackbarHostState.showSnackbar(copiedMessage)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is StudyUiEvent.ShowSnackbar -> {
                    snackbarHostState.showSnackbar(event.message)
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val isWideLayout = maxWidth >= 840.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.statusBars,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
                )
            },
            topBar = {
                CenterAlignedTopAppBar(
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MenuBook,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                            Column(horizontalAlignment = Alignment.Start) {
                                Text(
                                    text = stringResource(R.string.app_full_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(
                                        R.string.status_active_model_format,
                                        state.apiSettings.resolvedModelId,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = viewModel::openSettings,
                            modifier = Modifier.testTag("settings_button"),
                        ) {
                            BadgedBox(
                                badge = {
                                    if (!state.hasApiKey) {
                                        Badge(
                                            containerColor = MaterialTheme.colorScheme.secondary,
                                        )
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = stringResource(R.string.cd_open_settings),
                                    tint = if (state.hasApiKey) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    },
                                )
                            }
                        }
                    },
                )
            },
            bottomBar = {
                if (state.hasDocument && !isWideLayout) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        tonalElevation = 2.dp,
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        StudyTab.entries.forEach { tab ->
                            val selected = state.selectedTab == tab
                            val (selectedIcon, unselectedIcon) = when (tab) {
                                StudyTab.SUMMARY -> Icons.Rounded.AutoStories to Icons.Outlined.AutoStories
                                StudyTab.QUESTIONS -> Icons.Rounded.Quiz to Icons.Outlined.Quiz
                                StudyTab.CHAT -> Icons.Rounded.Forum to Icons.Outlined.Forum
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) selectedIcon else unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(tab.labelRes),
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag("tab_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            if (!state.hasDocument) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .windowInsetsPadding(WindowInsets.navigationBars),
                ) {
                    if (!state.hasApiKey) {
                        MissingApiKeyBanner(
                            onOpenSettings = viewModel::openSettings,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    WelcomeUploadScreen(
                        isImporting = state.isImportingPdf,
                        importError = state.importError,
                        onUploadClick = openPdfPicker,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else if (isWideLayout) {
                // Expanded Tablet / Foldable canonical two-pane workspace
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .imePadding()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .width(340.dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        DocumentControlPanel(
                            state = state,
                            onUploadPdf = openPdfPicker,
                            onPrevious20 = viewModel::summarizePrevious20Pages,
                            onNext20 = viewModel::summarizeNext20Pages,
                            onFromPageChanged = viewModel::onFromPageInputChanged,
                            onToPageChanged = viewModel::onToPageInputChanged,
                            onSummarizeCustomRange = viewModel::summarizeCustomRange,
                            alwaysExpanded = true,
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            tonalElevation = 1.dp,
                        ) {
                            PrimaryTabRow(
                                selectedTabIndex = state.selectedTab.ordinal,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                contentColor = MaterialTheme.colorScheme.primary,
                            ) {
                                StudyTab.entries.forEach { tab ->
                                    Tab(
                                        selected = state.selectedTab == tab,
                                        onClick = { viewModel.selectTab(tab) },
                                        text = {
                                            Text(
                                                text = stringResource(tab.labelRes),
                                                style = MaterialTheme.typography.labelLarge,
                                            )
                                        },
                                        modifier = Modifier.testTag("tab_${tab.name.lowercase()}"),
                                    )
                                }
                            }
                        }

                        ActiveTabBody(
                            state = state,
                            viewModel = viewModel,
                            onCopy = copyToClipboard,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                // Compact phone vertical workspace
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .imePadding()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Spacer(modifier = Modifier.height(2.dp))
                    // Keep controls visible on Summary & Questions; hide only during active keyboard chat typing?
                    // Keeping compact panel always accessible across tabs matches user's top bar expectation.
                    if (state.selectedTab != StudyTab.CHAT || state.chatMessages.isEmpty()) {
                        DocumentControlPanel(
                            state = state,
                            onUploadPdf = openPdfPicker,
                            onPrevious20 = viewModel::summarizePrevious20Pages,
                            onNext20 = viewModel::summarizeNext20Pages,
                            onFromPageChanged = viewModel::onFromPageInputChanged,
                            onToPageChanged = viewModel::onToPageInputChanged,
                            onSummarizeCustomRange = viewModel::summarizeCustomRange,
                            alwaysExpanded = false,
                        )
                    }

                    ActiveTabBody(
                        state = state,
                        viewModel = viewModel,
                        onCopy = copyToClipboard,
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = 640.dp)
                            .align(Alignment.CenterHorizontally),
                    )
                }
            }
        }

        if (state.showSettingsSheet) {
            GeminiSettingsBottomSheet(
                currentSettings = state.apiSettings,
                onSave = viewModel::saveSettings,
                onDismiss = viewModel::dismissSettings,
            )
        }

        if (state.showMissingKeyDialog) {
            MissingApiKeyDialog(
                onOpenSettings = viewModel::openSettings,
                onDismiss = viewModel::dismissMissingKeyDialog,
            )
        }
    }
}

@Composable
private fun ActiveTabBody(
    state: StudyUiState,
    viewModel: StudyViewModel,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedContent(
        targetState = state.selectedTab,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "study_tab_transition",
        modifier = modifier.fillMaxWidth(),
    ) { tab ->
        when (tab) {
            StudyTab.SUMMARY -> SummaryTabContent(
                fromPage = state.activeFromPage,
                toPage = state.activeToPage,
                summaryState = state.summaryState,
                onCopySummary = onCopy,
                onRetry = viewModel::retrySummary,
            )

            StudyTab.QUESTIONS -> QuestionsTabContent(
                fromPage = state.activeFromPage,
                toPage = state.activeToPage,
                questionsState = state.questionsState,
                onGenerateQuestions = viewModel::generateTenQuestions,
                onCopyQuestions = onCopy,
            )

            StudyTab.CHAT -> ChatTabContent(
                fromPage = state.activeFromPage,
                toPage = state.activeToPage,
                messages = state.chatMessages,
                chatInput = state.chatInput,
                isResponding = state.isChatResponding,
                onChatInputChanged = viewModel::onChatInputChanged,
                onSendMessage = viewModel::sendChatMessage,
                onResetChat = viewModel::resetChat,
                onCopyMessage = onCopy,
            )
        }
    }
}
