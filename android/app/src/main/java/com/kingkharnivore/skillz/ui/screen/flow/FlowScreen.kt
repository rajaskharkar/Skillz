@file:OptIn(ExperimentalMaterial3Api::class)

package com.kingkharnivore.skillz.ui.screen.flow

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role

import com.kingkharnivore.skillz.model.FlowMode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kingkharnivore.skillz.model.state.flow.ActivityTitleSuggestion
import com.kingkharnivore.skillz.model.state.flow.requiresSoftArcConfirmation
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
import com.kingkharnivore.skillz.R
import com.kingkharnivore.skillz.model.state.flow.FlowRewardUiModel
import com.kingkharnivore.skillz.ui.screen.flow.reward.ArcSummaryContent
import com.kingkharnivore.skillz.ui.screen.flow.reward.SessionRewardContent
import com.kingkharnivore.skillz.ui.screen.flow.reward.SoftSessionRewardContent
import com.kingkharnivore.skillz.ui.health.MovementBonusActivePill
import com.kingkharnivore.skillz.viewmodel.FlowEndAction
import com.kingkharnivore.skillz.viewmodel.FlowCompletionState
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.LocalContext
import com.kingkharnivore.skillz.ui.screen.decks.DeckImportDialog
import com.kingkharnivore.skillz.ui.screen.decks.DeckSuggestionRow
import com.kingkharnivore.skillz.viewmodel.DeckViewModel
import com.kingkharnivore.skillz.model.state.flow.matchingDecks
import com.kingkharnivore.skillz.viewmodel.FlowViewModel
import com.kingkharnivore.skillz.ui.screen.chronicle.ChroniclePage
import com.kingkharnivore.skillz.ui.screen.chronicle.ChroniclePagerSelector
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

internal enum class FlowCompletionControls { StandaloneSoft, ArcActions, RegularActions }
internal enum class RewardShellEntry { ConsumeTerminalExit, PreserveContinuation }
enum class ShellNavigationMode { PreservePreparedFlow, RemoveCompletedFlow }

internal fun flowCompletionControls(isSoftMode: Boolean, isArcLinked: Boolean): FlowCompletionControls =
    when {
        isSoftMode && !isArcLinked -> FlowCompletionControls.StandaloneSoft
        isArcLinked -> FlowCompletionControls.ArcActions
        else -> FlowCompletionControls.RegularActions
    }

internal fun shouldRecoverTerminalExit(
    exitAfterReward: Boolean,
    hasReward: Boolean,
    reminderAccepted: Boolean = false
): Boolean = exitAfterReward && !hasReward && !reminderAccepted

internal fun rewardShellEntry(exitAfterReward: Boolean): RewardShellEntry =
    if (exitAfterReward) RewardShellEntry.ConsumeTerminalExit
    else RewardShellEntry.PreserveContinuation

internal fun shellNavigationMode(entry: RewardShellEntry): ShellNavigationMode =
    when (entry) {
        RewardShellEntry.ConsumeTerminalExit -> ShellNavigationMode.RemoveCompletedFlow
        RewardShellEntry.PreserveContinuation -> ShellNavigationMode.PreservePreparedFlow
    }

internal fun canContinueArc(title: String, journey: String, isSaving: Boolean): Boolean =
    title.isNotBlank() && journey.isNotBlank() && !isSaving

@Composable
fun FlowScreen(
    viewModel: FlowViewModel,
    onRecordPulse: () -> Unit,
    onDone: () -> Unit,
    onCancel: () -> Unit,
    onOpenShell: (ShellNavigationMode) -> Unit = {},
    reminderActivityId: Long? = null,
    onReminderHandled: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val isSaving by viewModel.isSaving.collectAsState()
    val error by viewModel.error.collectAsState()
    val tags by viewModel.suggestedTags.collectAsState()
    val suggestedActivities by viewModel.suggestedActivities.collectAsStateWithLifecycle()
    val queueReady by viewModel.queueReady.collectAsStateWithLifecycle()
    val flowQueue by viewModel.queue.collectAsStateWithLifecycle()
    val reward by viewModel.lastReward.collectAsState()
    val deckModel: DeckViewModel = hiltViewModel()
    val decks by deckModel.decks.collectAsStateWithLifecycle()
    var deckPicker by rememberSaveable { mutableStateOf(false) }
    var initialDeckId by rememberSaveable { mutableStateOf<String?>(null) }
    val deckMatches = remember(decks, uiState.title) {
        if (uiState.title.isBlank()) emptyList() else decks.orEmpty().matchingDecks(uiState.title)
    }
    val queueMessages = remember { SnackbarHostState() }
    val context = LocalContext.current
    val queueMessageScope = rememberCoroutineScope()
    if (deckPicker && queueReady && !isSaving && reward == null) {
        DeckImportDialog(decks, initialDeckId, deckModel, onClose = { deckPicker = false }) { deck, atTop ->
            if (!viewModel.addDeckToQueue(deck.flows, atTop)) return@DeckImportDialog false
            deckPicker = false
            val count = context.resources.getQuantityString(R.plurals.deck_flow_count, deck.flows.size, deck.flows.size)
            val message = context.getString(if (atTop) R.string.deck_added_top else R.string.deck_added_bottom, count, deck.name)
            queueMessageScope.launch { queueMessages.showSnackbar(message) }
            true
        }
    }
    val pendingPlanCompletion by viewModel.pendingPlanCompletion.collectAsState()
    val isAnsweringPlanCompletion by viewModel.isAnsweringPlanCompletion.collectAsState()
    val planCompletionError by viewModel.planCompletionError.collectAsState()
    val pendingRepeatedFlow by viewModel.pendingRepeatedFlow.collectAsStateWithLifecycle()
    val isAnsweringRepeatedFlow by viewModel.isAnsweringRepeatedFlow.collectAsStateWithLifecycle()
    val repeatedFlowError by viewModel.repeatedFlowError.collectAsStateWithLifecycle()
    val exitAfterReward by viewModel.exitAfterReward.collectAsState()
    val awaitingNextFlow by viewModel.awaitingNextFlowAfterContinue.collectAsState()
    val pendingArcIdeaContinuation by viewModel.pendingArcIdeaContinuation.collectAsState()
    val reminderPrompt by viewModel.reminderPrompt.collectAsState()
    val reminderUnavailable by viewModel.reminderUnavailable.collectAsState()
    val reminderLaunchFailed by viewModel.reminderLaunchFailed.collectAsState()
    val pendingReminderId by viewModel.pendingReminderId.collectAsState()
    val reminderAccepted by viewModel.reminderAccepted.collectAsState()

    LaunchedEffect(Unit) {
        // Restore an accepted handoff even when the Activity also redelivers its Intent.
        viewModel.openReminder()
    }
    LaunchedEffect(reminderActivityId) {
        if (reminderActivityId != null) {
            viewModel.openReminder(reminderActivityId)
            onReminderHandled()
        }
    }
    // A restored handoff may have no reward dialog left to dismiss.
    LaunchedEffect(pendingReminderId, reminderAccepted, awaitingNextFlow, reward, pendingPlanCompletion, pendingRepeatedFlow) {
        if (reminderAccepted && awaitingNextFlow && reward == null && pendingPlanCompletion == null && pendingRepeatedFlow == null) {
            viewModel.beginNextFlowAfterContinue()
        }
    }

    var showSurgeDialog by remember { mutableStateOf(false) }
    var showEndDialog by remember { mutableStateOf(false) }
    var showPointsDialog by remember { mutableStateOf(false) }
    var showSoftArcConfirmDialog by remember { mutableStateOf(false) }
    var pendingSoftActivity by remember { mutableStateOf<ActivityTitleSuggestion?>(null) }
    var showArcIdeaContinuationDialog by remember { mutableStateOf(false) }
    var chronicleQueueId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingChronicleEnd by rememberSaveable { mutableStateOf<FlowEndAction?>(null) }

    var surgeMinutesInput by remember { mutableStateOf("") }
    var surgeMinutesInline by rememberSaveable { mutableStateOf("") }


    val stopwatchState = uiState.stopwatch
    val isInFlowState = uiState.isInFlowMode
    val hasTime = stopwatchState.elapsedMs > 0L
    val modeLocked = viewModel.isModeLocked()
    val chronicleOwnerKey by viewModel.chronicleOwnerKey.collectAsState()
    val chronicleHolder = remember(chronicleOwnerKey) { viewModel.createChronicleStateHolder(chronicleOwnerKey) }
    val chronicleUiState by chronicleHolder.state.collectAsState()
    val chronicleBlocksPager = chronicleUiState.blocksPager
    DisposableEffect(chronicleHolder) { onDispose { chronicleHolder.close() } }
    val completionState by viewModel.completionState.collectAsState()
    LaunchedEffect(completionState, chronicleHolder) {
        when (completionState) {
            FlowCompletionState.PreCommitFailure -> chronicleHolder.resumeAfterPreCommitFailure()
            is FlowCompletionState.CoreCommitted,
            is FlowCompletionState.Completed -> chronicleHolder.finalizeTransition()
            FlowCompletionState.Idle,
            FlowCompletionState.Preparing -> Unit
        }
    }
    val pagerState = rememberPagerState(pageCount = { 2 })
    val pagerScope = rememberCoroutineScope()
    fun requestEnd(action: FlowEndAction, queueId: String? = null) {
        chronicleQueueId = queueId
        val chronicle = chronicleHolder.state.value
        if (chronicle.blocksCompletion || chronicle.draft.isNotBlank()) {
            pendingChronicleEnd = action
            pagerScope.launch { pagerState.animateScrollToPage(1) }
        }
        else viewModel.onEndFlowClicked(action, queueId)
    }

    if (reminderPrompt != null && !isSaving && pendingPlanCompletion == null && pendingRepeatedFlow == null && reward == null) {
        val displayedPrompt = reminderPrompt!!
        ReminderFlowDialog(
            prompt = displayedPrompt,
            onCancel = { viewModel.cancelReminder(displayedPrompt) },
            onConfirm = {
                pagerScope.launch {
                    if (viewModel.confirmReminder(displayedPrompt)) requestEnd(FlowEndAction.CONTINUE_ARC)
                }
            }
        )
    }
    if (reminderLaunchFailed) AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.reminder_launch_retry_title)) },
        text = { Text(stringResource(R.string.reminder_launch_retry_body)) },
        confirmButton = { TextButton(onClick = { pagerScope.launch { viewModel.retryReminderLaunch() } }) {
            Text(stringResource(R.string.common_retry))
        } }
    )
    if (reminderUnavailable) AlertDialog(
        onDismissRequest = viewModel::dismissReminderUnavailable,
        title = { Text(stringResource(R.string.reminder_launch_unavailable_title)) },
        text = { Text(stringResource(R.string.reminder_launch_unavailable_body)) },
        confirmButton = { TextButton(onClick = viewModel::dismissReminderUnavailable) { Text(stringResource(R.string.common_done)) } }
    )

    LaunchedEffect(reward) {
        if (reward != null) showPointsDialog = true
    }

    if (pendingPlanCompletion != null) {
        PlanCompletionDialog(
            saving = isSaving || isAnsweringPlanCompletion,
            error = planCompletionError,
            onAnswer = viewModel::answerPlanCompletion
        )
    }

    if (pendingRepeatedFlow != null) {
        RepeatedFlowDialog(
            saving = isSaving || isAnsweringRepeatedFlow,
            hasError = repeatedFlowError,
            onAnswer = viewModel::answerRepeatedFlow
        )
    }

    val isRecoveringTerminalExit = pendingPlanCompletion == null && pendingRepeatedFlow == null && shouldRecoverTerminalExit(
        exitAfterReward = exitAfterReward,
        hasReward = reward != null,
        reminderAccepted = reminderAccepted
    )
    LaunchedEffect(isRecoveringTerminalExit) {
        if (isRecoveringTerminalExit) {
            viewModel.consumeExitAfterReward(onConsumed = onDone)
        }
    }

    if (isRecoveringTerminalExit) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            if (error != null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                    Button(onClick = {
                        viewModel.consumeExitAfterReward(onConsumed = onDone)
                    }) {
                        Text(stringResource(R.string.achievement_backfill_retry_action))
                    }
                }
            }
        }
        return
    }

    LaunchedEffect(uiState.recentlyResumedArcMessage) {
        if (uiState.recentlyResumedArcMessage != null) {
            kotlinx.coroutines.delay(3_000L)
            viewModel.consumeRecentlyResumedArcMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(queueMessages) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.flow_screen_title)) },
                navigationIcon = {
                    IconButton(onClick = {
                        viewModel.discardDraftIfIdle()
                        onCancel()
                    }) {
                        Icon(
                            Icons.Default.ArrowBack,
                            contentDescription = stringResource(R.string.common_back)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->

        Column(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            ChroniclePagerSelector(
                selectedPage = pagerState.currentPage,
                primaryIcon = Icons.Outlined.AutoAwesome,
                primaryLabel = stringResource(R.string.flow_screen_title),
                primaryContentDescription = stringResource(R.string.flow_screen_title),
                chronicleLabel = stringResource(R.string.chronicle_title),
                chronicleContentDescription = stringResource(R.string.chronicle_title),
                canLeaveChronicle = !chronicleBlocksPager,
                onPageSelected = { page -> pagerScope.launch { pagerState.animateScrollToPage(page) } },
            )
            HorizontalPager(state = pagerState, modifier = Modifier.weight(1f), userScrollEnabled = !chronicleBlocksPager) { page ->
                if (page == 1) {
                    ChroniclePage(chronicleHolder)
                    return@HorizontalPager
                }
        val flowScroll = rememberScrollState()
        LaunchedEffect(flowQueue.launchedFlowId, chronicleOwnerKey) {
            if (flowQueue.launchedFlowId == chronicleOwnerKey) flowScroll.scrollTo(0)
        }
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .verticalScroll(flowScroll)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {

            RitualCard(rotation = -0.20f, corner = 30.dp) {
                GrandTitleField(
                    value = uiState.title,
                    onValueChange = viewModel::onTitleChange,
                    activitySuggestions = suggestedActivities,
                    onTitleFocused = viewModel::beginTitleEdit,
                    focusedSuggestions = { clearFocus ->
                        if (deckMatches.isNotEmpty() && queueReady && !isSaving && reward == null) {
                            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 200.dp)) {
                                items(deckMatches, key = { it.id }) { deck ->
                                    DeckSuggestionRow(deck) {
                                        viewModel.selectDeckSuggestion()
                                        clearFocus()
                                        initialDeckId = deck.id
                                        deckPicker = true
                                    }
                                }
                            }
                        }
                    },
                    onActivitySelected = { activity ->
                        if (activity.mode == FlowMode.SOFT && uiState.requiresSoftArcConfirmation()) {
                            pendingSoftActivity = activity
                            showSoftArcConfirmDialog = true
                        } else {
                            viewModel.onActivityTitleSelected(activity)
                        }
                    }
                )
            }

            RitualCard(rotation = 0.08f, corner = 26.dp) {
                SessionModeSelector(
                    mode = uiState.mode,
                    onPowerSelected = { viewModel.setPowerMode() },
                    isLocked = modeLocked,
                    onFlowSelected = { viewModel.setSoftMode(false) },
                    onSoftSelected = {
                        if (uiState.requiresSoftArcConfirmation()) {
                            pendingSoftActivity = null
                            showSoftArcConfirmDialog = true
                        } else {
                            viewModel.setSoftMode(true)
                        }
                    }
                )
            }

            RitualCard(rotation = 0.12f, corner = 26.dp) {
                JourneyLean(
                    tags = tags,
                    tagName = uiState.tagName,
                    onTagClicked = { tag -> viewModel.onTagNameChange(tag.name) },
                    onTagNameChange = viewModel::onTagNameChange
                )
            }

            RitualFrame(rotation = -0.08f, corner = 32.dp, showBorder = false) {

                if (uiState.originPulseId != null && !uiState.originPulseTitle.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.idea_grove_from_pulse),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = uiState.originPulseTitle.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                if (
                    !uiState.plannedArcTitle.isNullOrBlank() &&
                    uiState.plannedArcStepIndex != null &&
                    uiState.plannedArcTotalSteps != null
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = uiState.plannedArcTitle!!,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stringResource(
                                    R.string.flow_screen_planned_arc_step,
                                    uiState.plannedArcStepIndex!! + 1,
                                    uiState.plannedArcTotalSteps!!
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.74f)
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                if (!uiState.recentlyResumedArcMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = uiState.recentlyResumedArcMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                }

                if (uiState.isInArc && uiState.arcMultiplier != null) {
                    ArcPill(
                        arcMultiplier = uiState.arcMultiplier!!,
                        arcNextIndex = uiState.arcNextIndex,
                        isPending = uiState.arcIsPending,
                        graceRemainingMs = uiState.arcGraceRemainingMs,
                        pauseRemainingMs = uiState.arcPauseRemainingMs,
                        isInFlow = uiState.stopwatch.isRunning,
                        calmMode = uiState.calmMode
                    )
                    Spacer(Modifier.height(10.dp))
                }

                if (uiState.movementBonusEligibleAtStart) {
                    MovementBonusActivePill(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                }

                val shouldShowStopwatch = !uiState.calmMode || !stopwatchState.isRunning

                if (shouldShowStopwatch) {
                    StopwatchSection(
                        mode = uiState.mode,
                        state = stopwatchState,
                        viewModel = viewModel,
                        showScoreUi = uiState.showScoreUi,
                        calmMode = uiState.calmMode,
                        timerText = uiState.mainTimerText
                    )
                } else {
                    Text(
                        text = stringResource(R.string.help_pref_calm_mode_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(Modifier.height(12.dp))

                Button(
                    onClick = {
                        if (isInFlowState) viewModel.exitFocusMode() else viewModel.enterFocusMode()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = when {
                            isInFlowState && uiState.isSoftMode -> stringResource(R.string.flow_screen_exit_soft_flow)
                            isInFlowState -> stringResource(R.string.flow_screen_exit_flow)
                            uiState.isSoftMode -> stringResource(R.string.flow_screen_begin_soft_flow)
                            else -> stringResource(R.string.flow_screen_enter_flow)
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                if (!uiState.isSoftMode) {
                    val locked = viewModel.isSurgeLocked()

                    Spacer(Modifier.height(10.dp))

                    Box(modifier = Modifier.fillMaxWidth()) {
                        SurgeMiniControl(
                            modifier = Modifier.align(Alignment.CenterEnd),
                            isInFlow = isInFlowState,
                            hasReachedTarget = uiState.hasReachedSurgeTarget,
                            locked = locked,
                            isSurgeOn = uiState.isSurgeOn,
                            plannedMs = uiState.surgePlannedMs,
                            minutesInline = surgeMinutesInline,
                            onMinutesChange = { raw ->
                                surgeMinutesInline = raw.filter(Char::isDigit).take(3)
                            },
                            onCommit = {
                                val mins = surgeMinutesInline.toIntOrNull()
                                if (mins != null && mins > 0 && !locked && !isInFlowState) {
                                    viewModel.setSurgePlannedMinutes(mins)
                                }
                            },
                            onToggleOff = {
                                if (!locked && !isInFlowState) {
                                    viewModel.clearSurgeIfAllowed()
                                    surgeMinutesInline = ""
                                }
                            },
                            onLongPress = { showSurgeDialog = true },
                            calmMode = uiState.calmMode
                        )
                    }
                }

                if (uiState.isSoftMode) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.flow_screen_soft_flow_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.flow_screen_soft_flow_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
                            )
                        }
                    }
                }

                if (isInFlowState) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onRecordPulse,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Text(stringResource(R.string.story_fab_record_pulse))
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.flow_screen_in_flow_helper),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (error != null) {
                Text(
                    text = error ?: "",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            val isArcLinked = uiState.isInArc
            if (flowCompletionControls(uiState.isSoftMode, isArcLinked) ==
                FlowCompletionControls.StandaloneSoft && flowQueue.items.isEmpty()
            ) {
                Button(
                    enabled = uiState.title.isNotBlank() &&
                            uiState.tagName.isNotBlank() &&
                            hasTime &&
                            !isSaving &&
                            !isInFlowState,
                    onClick = { requestEnd(FlowEndAction.SAVE_FLOW) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Text(
                        if (isSaving) stringResource(R.string.flow_screen_saving)
                        else stringResource(R.string.flow_screen_save_soft_flow)
                    )
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        enabled = canContinueArc(uiState.title, uiState.tagName, isSaving),
                        onClick = { requestEnd(FlowEndAction.CONTINUE_ARC) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Text(stringResource(if (isSaving) R.string.flow_screen_saving else R.string.flow_screen_continue_arc))
                    }

                    val isArcActuallyCompletable = isArcLinked
                    val completeLabel = if (isArcActuallyCompletable) {
                        stringResource(R.string.flow_screen_complete_arc)
                    } else if (uiState.isSoftMode) {
                        stringResource(R.string.flow_screen_save_soft_flow)
                    } else {
                        stringResource(R.string.flow_screen_complete_flow)
                    }
                    val completeAction = if (isArcActuallyCompletable) {
                        FlowEndAction.COMPLETE_ARC
                    } else {
                        FlowEndAction.SAVE_FLOW
                    }

                    Button(
                        enabled = uiState.title.isNotBlank() &&
                                uiState.tagName.isNotBlank() &&
                                hasTime &&
                                !isSaving &&
                                !isInFlowState,
                        onClick = { requestEnd(completeAction) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Text(if (isSaving) stringResource(R.string.flow_screen_saving) else completeLabel)
                    }
                }
            }

            FlowQueueSection(viewModel, flowQueue.items, uiState, tags, enabled = queueReady && !isSaving && reward == null,
                onAddDeck = { initialDeckId = null; deckPicker = true },
                onBegin = { requestEnd(FlowEndAction.CONTINUE_ARC, it) })
            Spacer(Modifier.height(10.dp))
        }
            }
        }
    }

    pendingChronicleEnd?.let { action ->
        val chronicle = chronicleHolder.state.value
        AlertDialog(
            onDismissRequest = { pendingChronicleEnd = null; viewModel.cancelReminder() },
            title = { Text(stringResource(if (chronicle.blocksCompletion) R.string.chronicle_finish_edit else R.string.chronicle_unfinished)) },
            confirmButton = {
                if (!chronicle.blocksCompletion && chronicle.draft.isNotBlank()) TextButton(onClick = {
                    chronicleHolder.add {
                        chronicleHolder.quiesce { pendingChronicleEnd = null; viewModel.onEndFlowClicked(action, chronicleQueueId) }
                    }
                }) { Text(stringResource(R.string.chronicle_add_moment)) }
            },
            dismissButton = {
                Row {
                    if (!chronicle.blocksCompletion && chronicle.draft.isNotBlank()) TextButton(onClick = {
                        chronicleHolder.discardDraft {
                            chronicleHolder.quiesce { pendingChronicleEnd = null; viewModel.onEndFlowClicked(action, chronicleQueueId) }
                        }
                    }) { Text(stringResource(R.string.chronicle_discard)) }
                    TextButton(onClick = { pendingChronicleEnd = null; viewModel.cancelReminder() }) { Text(stringResource(R.string.common_cancel)) }
                }
            }
        )
    }

    if (showSoftArcConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showSoftArcConfirmDialog = false; pendingSoftActivity = null },
            title = { Text(stringResource(R.string.flow_screen_soft_confirm_title)) },
            text = {
                Text(stringResource(R.string.flow_screen_soft_confirm_body))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSoftArcConfirmDialog = false
                        val activity = pendingSoftActivity
                        pendingSoftActivity = null
                        if (activity != null) viewModel.onActivityTitleSelected(activity)
                        else viewModel.setSoftModeAndResetArcMultiplier()
                    }
                ) { Text(stringResource(R.string.flow_screen_enter_soft)) }
            },
            dismissButton = {
                TextButton(onClick = { showSoftArcConfirmDialog = false; pendingSoftActivity = null }) {
                    Text(stringResource(R.string.flow_screen_stay_in_flow))
                }
            }
        )
    }

    if (showEndDialog) {
        AlertDialog(
            onDismissRequest = { showEndDialog = false },
            title = { Text(stringResource(R.string.flow_screen_end_session_title)) },
            text = { Text(stringResource(R.string.flow_screen_end_session_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.pauseStopwatch()
                        viewModel.resetStopwatch()
                        viewModel.exitFocusMode()
                        showEndDialog = false
                        onCancel()
                    }
                ) { Text(stringResource(R.string.flow_screen_end)) }
            },
            dismissButton = {
                TextButton(onClick = { showEndDialog = false }) {
                    Text(stringResource(R.string.flow_screen_continue))
                }
            }
        )
    }

    if (showPointsDialog && reward != null && pendingPlanCompletion == null && pendingRepeatedFlow == null && !isSaving) {
        val r = reward!!
        var showArcSummary by remember(r) { mutableStateOf(r.isArcOnlySummary) }

        AlertDialog(
            onDismissRequest = {},
            title = {
                Text(
                    when {
                        showArcSummary && r.arcSummary != null -> stringResource(R.string.flow_screen_arc_reward)
                        r.isSoftSession -> stringResource(R.string.flow_screen_soft_flow_recorded)
                        else -> stringResource(R.string.flow_screen_you_did_it)
                    }
                )
            },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 0.75f * LocalConfiguration.current.screenHeightDp.dp)
                ) {
                    when {
                        flowQueue.nextId != null && error != null -> {
                            Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                        }
                        showArcSummary && r.arcSummary != null -> {
                            ArcSummaryContent(
                                arc = r.arcSummary!!,
                                calmMode = uiState.calmMode
                            )
                        }

                        r.isSoftSession -> {
                            SoftSessionRewardContent(r = r)
                        }

                        else -> {
                            SessionRewardContent(
                                r = r,
                                calmMode = uiState.calmMode
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (r.arcSummary != null && !showArcSummary && !r.isArcOnlySummary) {
                            showArcSummary = true
                        } else {
                            if (awaitingNextFlow) {
                                // Keep the queued handoff retryable until its new draft is durable.
                                showPointsDialog = flowQueue.nextId != null
                                if (pendingArcIdeaContinuation != null) {
                                    showArcIdeaContinuationDialog = true
                                } else {
                                    viewModel.beginNextFlowAfterContinue()
                                }
                            } else if (exitAfterReward) {
                                viewModel.consumeExitAfterReward {
                                    showPointsDialog = false
                                    viewModel.clearLastReward()
                                    onDone()
                                }
                            } else {
                                showPointsDialog = false
                                viewModel.clearLastReward()
                            }
                        }
                    }
                ) {
                    val label = when {
                        r.isArcOnlySummary -> stringResource(R.string.common_done)
                        r.arcSummary != null && !showArcSummary -> stringResource(R.string.common_next)
                        else -> stringResource(R.string.common_done)
                    }
                    Text(label)
                }
            },
            dismissButton = {
                if (r.hasShellReward() && !reminderAccepted) {
                    TextButton(
                        onClick = {
                            if (rewardShellEntry(exitAfterReward) ==
                                RewardShellEntry.ConsumeTerminalExit
                            ) {
                                viewModel.consumeExitAfterReward {
                                    showPointsDialog = false
                                    viewModel.clearLastReward()
                                    onOpenShell(shellNavigationMode(RewardShellEntry.ConsumeTerminalExit))
                                }
                            } else {
                                viewModel.prepareContinuationAndEnterShell {
                                    showPointsDialog = false
                                    onOpenShell(shellNavigationMode(RewardShellEntry.PreserveContinuation))
                                }
                            }
                        }
                    ) { Text(stringResource(R.string.session_reward_enter_shell)) }
                }
            }
        )
    }


    if (showArcIdeaContinuationDialog && pendingArcIdeaContinuation != null) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.idea_grove_continue_idea_title)) },
            text = { Text(stringResource(R.string.idea_grove_continue_idea_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showArcIdeaContinuationDialog = false
                        viewModel.continueArcOnlyAfterIdeaPrompt()
                    }
                ) {
                    Text(stringResource(R.string.idea_grove_continue_arc_only))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showArcIdeaContinuationDialog = false
                        viewModel.continueArcAndIdeaAfterIdeaPrompt()
                    }
                ) {
                    Text(stringResource(R.string.idea_grove_continue_arc_and_idea))
                }
            }
        )
    }

    if (showSurgeDialog) {
        val locked = viewModel.isSurgeLocked()
        val currentMinutes = (uiState.surgePlannedMs ?: 0L) / 60_000L

        AlertDialog(
            onDismissRequest = { showSurgeDialog = false },
            title = { Text(stringResource(R.string.help_page_surge_kicker)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (locked) {
                        Text(stringResource(R.string.flow_screen_surge_locked_body))
                        Text(stringResource(R.string.flow_screen_surge_planned_value, currentMinutes))
                    } else {
                        Text(stringResource(R.string.flow_screen_surge_dialog_body))

                        OutlinedTextField(
                            value = surgeMinutesInput,
                            onValueChange = { surgeMinutesInput = it.filter(Char::isDigit) },
                            label = { Text(stringResource(R.string.flow_screen_surge_time_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (uiState.isSurgeOn) {
                            Text(stringResource(R.string.flow_screen_surge_current_value, currentMinutes))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (!locked) {
                            val mins = surgeMinutesInput.toIntOrNull()
                            if (mins != null && mins > 0) viewModel.setSurgePlannedMinutes(mins)
                        }
                        showSurgeDialog = false
                    }
                ) {
                    Text(
                        if (locked) stringResource(R.string.common_ok)
                        else stringResource(R.string.common_set)
                    )
                }
            },
            dismissButton = {
                if (!locked && uiState.isSurgeOn) {
                    TextButton(
                        onClick = {
                            viewModel.clearSurgeIfAllowed()
                            showSurgeDialog = false
                        }
                    ) { Text(stringResource(R.string.flow_screen_turn_off)) }
                }
            }
        )
    }
}

@Composable
internal fun SessionModeSelector(
    mode: FlowMode,
    onPowerSelected: () -> Unit,
    isLocked: Boolean,
    onFlowSelected: () -> Unit,
    onSoftSelected: () -> Unit
) {
    val isSoftMode = mode == FlowMode.SOFT
    val isPower = mode == FlowMode.POWER
    val selectedTitle = if (isPower) stringResource(R.string.power_title) else if (isSoftMode) {
        stringResource(R.string.flow_screen_soft_short)
    } else {
        stringResource(R.string.flow_card_type_flow)
    }

    val selectedSubtitle = if (isPower) stringResource(R.string.power_helper) else if (isSoftMode) {
        stringResource(R.string.flow_screen_mode_soft_subtitle)
    } else {
        stringResource(R.string.flow_screen_mode_flow_subtitle)
    }

    val selectedIcon = if (isPower) Icons.Outlined.FitnessCenter else if (isSoftMode) {
        Icons.Outlined.Spa
    } else {
        Icons.Outlined.AutoAwesome
    }

    val selectedContainer = if (isPower) MaterialTheme.colorScheme.tertiary else if (isSoftMode) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.primary
    }

    val selectedContent = if (isPower) MaterialTheme.colorScheme.onTertiary else if (isSoftMode) {
        MaterialTheme.colorScheme.onSecondary
    } else {
        MaterialTheme.colorScheme.onPrimary
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.animateContentSize()
    ) {
        Text(
            text = stringResource(R.string.flow_screen_mode_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
        )

        AnimatedContent(
            targetState = isLocked,
            label = "session_mode_selector_lock_transition",
            transitionSpec = {
                fadeIn() + expandVertically() togetherWith fadeOut() + shrinkVertically()
            }
        ) { locked ->
            if (locked) {
                ModeOptionCard(
                    modifier = Modifier.fillMaxWidth(),
                    selected = true,
                    enabled = true,
                    title = selectedTitle,
                    subtitle = selectedSubtitle,
                    icon = selectedIcon,
                    selectedContainer = selectedContainer,
                    selectedContent = selectedContent,
                    onClick = {}
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ModeOptionCard(
                        modifier = Modifier.weight(1f).fillMaxHeight(), compact = true,
                        selected = mode == FlowMode.FLOW, enabled = true,
                        title = stringResource(R.string.flow_card_type_flow),
                        subtitle = stringResource(R.string.flow_screen_mode_flow_subtitle),
                        icon = Icons.Outlined.AutoAwesome,
                        selectedContainer = MaterialTheme.colorScheme.primary,
                        selectedContent = MaterialTheme.colorScheme.onPrimary,
                        onClick = onFlowSelected
                    )
                    ModeOptionCard(
                        modifier = Modifier.weight(1f).fillMaxHeight(), compact = true,
                        selected = isSoftMode, enabled = true,
                        title = stringResource(R.string.flow_screen_soft_short),
                        subtitle = stringResource(R.string.flow_screen_mode_soft_subtitle),
                        icon = Icons.Outlined.Spa,
                        selectedContainer = MaterialTheme.colorScheme.secondary,
                        selectedContent = MaterialTheme.colorScheme.onSecondary,
                        onClick = onSoftSelected
                    )
                    ModeOptionCard(
                        modifier = Modifier.weight(1f).fillMaxHeight(), compact = true,
                        selected = isPower, enabled = true,
                        title = stringResource(R.string.power_title),
                        subtitle = stringResource(R.string.power_mode_subtitle),
                        icon = Icons.Outlined.FitnessCenter,
                        selectedContainer = MaterialTheme.colorScheme.tertiary,
                        selectedContent = MaterialTheme.colorScheme.onTertiary,
                        onClick = onPowerSelected
                    )
                }
            }
        }

        if (isPower && !isLocked) {
            Text(stringResource(R.string.power_helper), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (isLocked) {
            Text(
                text = stringResource(R.string.flow_screen_mode_locked_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
            )
        }
    }
}

@Composable
private fun ModeOptionCard(
    modifier: Modifier = Modifier,
    selected: Boolean,
    enabled: Boolean,
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selectedContainer: androidx.compose.ui.graphics.Color,
    selectedContent: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    compact: Boolean = false
) {
    val container = if (selected) selectedContainer else MaterialTheme.colorScheme.surfaceVariant
    val content = if (selected) selectedContent else MaterialTheme.colorScheme.onSurface

    Card(
        modifier = modifier.semantics { this.selected = selected; role = Role.RadioButton },
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = container,
            contentColor = content
        )
    ) {
        if (compact) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(icon, null, Modifier.size(22.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.labelSmall,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    color = content.copy(alpha = .85f))
            }
        } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = content.copy(alpha = 0.78f)
                )
            }
        }
        }
    }
}

private fun FlowRewardUiModel.hasShellReward(): Boolean =
    shellPearlsEarned > 0 || shellStillwaterUnits > 0L ||
        shellGrantedFindIds.isNotEmpty() || shellDiscoveryIds.isNotEmpty() || shellBadgeIds.isNotEmpty()
