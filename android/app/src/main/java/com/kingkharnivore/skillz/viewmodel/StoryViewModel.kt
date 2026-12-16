package com.kingkharnivore.skillz.viewmodel

import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.annotation.StringRes
import com.kingkharnivore.skillz.R
import com.kingkharnivore.skillz.data.model.entity.PulseEntity
import com.kingkharnivore.skillz.data.model.entity.SessionEntity
import com.kingkharnivore.skillz.data.model.entity.TagEntity
import com.kingkharnivore.skillz.data.repository.AliveFlowRepository
import com.kingkharnivore.skillz.data.repository.ArcMetadataRepository
import com.kingkharnivore.skillz.model.ArcMetadata
import com.kingkharnivore.skillz.data.repository.FlowRepository
import com.kingkharnivore.skillz.data.repository.health.FlowHealthRepository
import com.kingkharnivore.skillz.data.model.entity.health.FlowHealthSnapshotEntity
import com.kingkharnivore.skillz.data.repository.JourneyRepository
import com.kingkharnivore.skillz.data.repository.PulseRepository
import com.kingkharnivore.skillz.data.repository.ChronicleRepository
import com.kingkharnivore.skillz.data.model.entity.ChronicleOwnerType
import com.kingkharnivore.skillz.ui.screen.chronicle.ChronicleStateHolder
import com.kingkharnivore.skillz.utils.health.HealthRefreshUseCase
import com.kingkharnivore.skillz.model.state.FlowListUiState
import com.kingkharnivore.skillz.model.ui.ArcFlowItemUiModel
import com.kingkharnivore.skillz.model.ui.ChronicleUiModel
import com.kingkharnivore.skillz.model.ui.FlowListItemUiModel
import com.kingkharnivore.skillz.model.ui.Journey7dStatUiModel
import com.kingkharnivore.skillz.model.ui.PulseListItemUiModel
import com.kingkharnivore.skillz.utils.localization.AppLocaleManager
import com.kingkharnivore.skillz.utils.time.StoryPeriod
import com.kingkharnivore.skillz.utils.time.TimeWindowUtils
import com.kingkharnivore.skillz.utils.time.TimeWindow
import com.kingkharnivore.skillz.utils.time.StorySessionWindow
import com.kingkharnivore.skillz.utils.user.UserPrefs
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

data class TagUiModel(
    val id: Long,
    val name: String
)

data class ArcEditorUiState(
    val arcId: Long? = null,
    val title: String = "",
    val summary: String = "",
    val outcome: String = "",
    val highlight: String = "",
    val nextStep: String = "",
    val reflectionExpanded: Boolean = false,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val showDiscardConfirmation: Boolean = false,
    @StringRes val errorResId: Int? = null,
    @StringRes val loadErrorResId: Int? = null,
    val baseline: ArcMetadata? = null
) {
    val normalized: ArcMetadata?
        get() = arcId?.let { ArcMetadata.normalize(it, title, summary, outcome, highlight, nextStep) }
    val isValid: Boolean
        get() = title.length <= ArcMetadata.TITLE_LIMIT && summary.length <= ArcMetadata.SUMMARY_LIMIT &&
            outcome.length <= ArcMetadata.REFLECTION_LIMIT && highlight.length <= ArcMetadata.REFLECTION_LIMIT &&
            nextStep.length <= ArcMetadata.REFLECTION_LIMIT
    val isDirty: Boolean get() = baseline != null && normalized != baseline
    val canSave: Boolean get() = isDirty && isValid && !isLoading && loadErrorResId == null && !isSaving
}

internal fun applyArcEditorUpdate(
    current: ArcEditorUiState,
    transform: (ArcEditorUiState) -> ArcEditorUiState
): ArcEditorUiState = if (current.isSaving) current else transform(current).copy(errorResId = null)

@HiltViewModel
class StoryViewModel @Inject constructor(
    private val sessionRepository: FlowRepository,
    private val pulseRepository: PulseRepository,
    private val tagRepository: JourneyRepository,
    private val aliveFlowRepository: AliveFlowRepository,
    private val flowHealthRepository: FlowHealthRepository,
    private val healthRefreshUseCase: HealthRefreshUseCase,
    private val userPrefs: UserPrefs,
    private val arcMetadataRepository: ArcMetadataRepository,
    private val chronicleRepository: ChronicleRepository,
    private val analyticsRepository: com.kingkharnivore.skillz.data.repository.LifetimeAnalyticsRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    val pulseDraftId: String = savedStateHandle.get<String>("pulseChronicleDraftId")
        ?: java.util.UUID.randomUUID().toString().also { savedStateHandle["pulseChronicleDraftId"] = it }
    val pulseChronicle = ChronicleStateHolder(
        ChronicleOwnerType.PULSE_DRAFT, pulseDraftId, chronicleRepository, viewModelScope
    )
    private val _restoredCreatedPulseId = MutableStateFlow<Long?>(null)
    val restoredCreatedPulseId: StateFlow<Long?> = _restoredCreatedPulseId.asStateFlow()
    fun createHistoricalChronicle(ownerType: String, ownerKey: String) =
        com.kingkharnivore.skillz.ui.screen.chronicle.ChronicleReadState(
            ownerType, ownerKey, chronicleRepository, viewModelScope
        )

    fun createChronicleEditor(ownerType: String, ownerKey: String) =
        ChronicleStateHolder(ownerType, ownerKey, chronicleRepository, viewModelScope)

    suspend fun saveEntryDetails(ownerType: String, id: Long, title: String, tagName: String) {
        val cleanTitle = title.trim()
        val cleanTag = tagName.trim()
        if (ownerType == ChronicleOwnerType.SESSION) {
            require(cleanTitle.isNotEmpty() && cleanTag.isNotEmpty())
            val tagId = tagRepository.getOrCreateTagId(cleanTag)
            sessionRepository.updateSessionDetails(id, cleanTitle, tagId)?.let { removed ->
                selectedTagIds.update { it - removed }
            }
        } else {
            val tagId = cleanTag.takeIf { it.isNotEmpty() }?.let { tagRepository.getOrCreateTagId(it) }
            pulseRepository.updatePulseDetails(id, cleanTitle, tagId)?.let { removed ->
                selectedTagIds.update { it - removed }
            }
        }
    }

    private val selectedTagIds = MutableStateFlow<Set<Long>>(emptySet())
    private val showScoreUiFlow = userPrefs.showScoreUi
    private val calmModeFlow = userPrefs.calmMode
    private val appLanguageTagFlow = userPrefs.appLanguageTag

    private val period = MutableStateFlow(StoryPeriod.WEEK)
    private val anchorDayStartMs = MutableStateFlow(
        TimeWindowUtils.startOfPeriodMs(
            System.currentTimeMillis(),
            StoryPeriod.WEEK
        )
    )

    private val viewJourneysTagId = MutableStateFlow<Long?>(null)
    private val isViewJourneysOpen = MutableStateFlow(false)

    private val journeyColorMemory = linkedMapOf<Long, Color>()
    private var nextJourneyColorIndex = 0
    private var chronicleTextsFlowCache: Map<Long, List<String>> = emptyMap()
    private var chronicleTextsPulseCache: Map<Long, List<String>> = emptyMap()

    private val sessionsFlow = sessionRepository.getAllSessions()
    private val awardedSurges = flowHealthRepository.observeAwardedSurges().map { rows ->
        rows.associate { it.sessionId to it.surgeBonusPoints }
    }
    private val healthSnapshotsFlow: Flow<List<FlowHealthSnapshotEntity>> =
        flowHealthRepository.observeSnapshots()
    private val pulsesFlow: Flow<List<PulseEntity>> = pulseRepository.getAllPulses()
    private val tagsFlow: Flow<List<TagEntity>> = tagRepository.getAllTags()
    private val arcMetadataFlow = arcMetadataRepository.observeAll()
    private val chroniclePreviewsFlow = chronicleRepository.observeSummaries()

    private val _arcEditorState = MutableStateFlow(ArcEditorUiState())
    val arcEditorState: StateFlow<ArcEditorUiState> = _arcEditorState.asStateFlow()
    private var arcEditorLoadJob: Job? = null

    val uiState = MutableStateFlow(
        FlowListUiState(
            isLoading = true,
            period = period.value,
            anchorDayStartMs = anchorDayStartMs.value
        )
    )

    init {
        viewModelScope.launch {
            _restoredCreatedPulseId.value = pulseRepository.findCreatedPulse(pulseDraftId)
        }
        observeSessions()
        viewModelScope.launch { runCatching { healthRefreshUseCase.refreshForeground() } }
    }

    fun setShowScoreUi(enabled: Boolean) {
        viewModelScope.launch {
            userPrefs.setShowScoreUi(enabled)
        }
    }

    fun setCalmMode(enabled: Boolean) {
        viewModelScope.launch {
            userPrefs.setCalmMode(enabled)
        }
    }

    fun setAppLanguage(tag: String?) {
        viewModelScope.launch {
            userPrefs.setAppLanguageTag(tag)
            AppLocaleManager.applyLanguage(tag)
        }
    }

    fun openViewJourneys(tagId: Long) {
        viewJourneysTagId.value = tagId
        isViewJourneysOpen.value = true
    }

    fun closeViewJourneys() {
        isViewJourneysOpen.value = false
        viewJourneysTagId.value = null
    }

    fun selectTag(tagId: Long?) {
        selectedTagIds.value = tagId?.let { setOf(it) } ?: emptySet()
    }

    fun onTagToggled(tagId: Long) {
        selectedTagIds.update { current ->
            current.toMutableSet().apply {
                if (contains(tagId)) remove(tagId) else add(tagId)
            }
        }
    }

    fun onClearAllTags() {
        selectedTagIds.value = emptySet()
    }

    fun onPeriodSelected(newPeriod: StoryPeriod) {
        val nowMs = System.currentTimeMillis()
        period.value = newPeriod

        val todayAnchor = TimeWindowUtils.startOfPeriodMs(nowMs, newPeriod)
        anchorDayStartMs.value = TimeWindowUtils.clampToFirstAndToday(
            anchorStartMs = todayAnchor,
            period = newPeriod,
            firstSessionStartMs = uiState.value.firstSessionStartMs,
            nowMs = nowMs
        )
    }

    fun goPrev() {
        val p = period.value
        val current = TimeWindowUtils.normalizeAnchor(anchorDayStartMs.value, p)
        val candidate = TimeWindowUtils.shiftAnchor(current, p, -1)
        setAnchorClamped(candidate, p)
    }

    fun goNext() {
        val p = period.value
        val current = TimeWindowUtils.normalizeAnchor(anchorDayStartMs.value, p)
        val candidate = TimeWindowUtils.shiftAnchor(current, p, +1)
        setAnchorClamped(candidate, p)
    }

    fun goToday() {
        val p = period.value
        val todayAnchor = TimeWindowUtils
            .startOfPeriodMs(System.currentTimeMillis(), p)
        setAnchorClamped(todayAnchor, p)
    }

    private val _isPulseSaving = MutableStateFlow(false)
    val isPulseSaving = _isPulseSaving.asStateFlow()

    fun createPulseFromStory(
        title: String,
        tagName: String,
        attachToCurrentFlow: Boolean,
        onSaved: () -> Unit,
        onFailure: () -> Unit = {}
    ) {
        if (_isPulseSaving.value) return
        _isPulseSaving.value = true
        viewModelScope.launch {
            val trimmedTitle = title.trim()
            val trimmedTag = tagName.trim()
            runCatching {
            // Read the durable content: an Add callback can precede the UI's next emission.
            require(trimmedTitle.isNotBlank() || chronicleRepository.observeContent(
                ChronicleOwnerType.PULSE_DRAFT, pulseDraftId).first().moments.isNotEmpty())

            val tagId = if (trimmedTag.isBlank()) {
                null
            } else {
                tagRepository.getOrCreateTagId(trimmedTag)
            }

            val ongoing = aliveFlowRepository.getOngoingSession().firstOrNull()
            val shouldAttach = attachToCurrentFlow && ongoing?.isInFlowMode == true

            val now = System.currentTimeMillis()
            pulseRepository.addPulseAndPromoteDraft(pulseDraftId, PulseEntity(
                title = trimmedTitle, description = "", tagId = tagId, parentSessionId = null,
                parentFlowInstanceId = if (shouldAttach) ongoing?.flowInstanceId else null,
                arcId = if (shouldAttach) ongoing?.arcId else null, createdAt = now, updatedAt = now))

            // The receipt and owner promotion committed atomically. Never reopen this draft,
            // even if navigation or a later UI callback is interrupted.
            pulseChronicle.finalizeTransition()
            uiState.value = uiState.value.copy(errorMessage = null)
            onSaved()
            }.onFailure {
                // If the receipt exists, core commit succeeded and the restored route will exit.
                if (pulseRepository.findCreatedPulse(pulseDraftId) == null) {
                    pulseChronicle.resumeAfterPreCommitFailure()
                }
                uiState.value = uiState.value.copy(errorMessage = "Pulse couldn't be saved")
                onFailure()
            }
            _isPulseSaving.value = false
        }
    }

    fun cancelPulseDraft(onCanceled: () -> Unit) {
        pulseChronicle.discardAndQuiesce(onCanceled)
    }

    fun createPulseForSession(
        sessionId: Long,
        title: String,
        description: String,
        tagName: String
    ) {
        viewModelScope.launch {
            val session = sessionRepository.getSessionById(sessionId) ?: return@launch

            val trimmedTitle = title.trim()
            val trimmedDescription = description.trim()
            val trimmedTag = tagName.trim()

            if (trimmedTitle.isBlank() && trimmedDescription.isBlank()) return@launch

            val tagId = if (trimmedTag.isBlank()) {
                null
            } else {
                tagRepository.getOrCreateTagId(trimmedTag)
            }

            pulseRepository.addPulse(
                title = trimmedTitle,
                description = trimmedDescription,
                tagId = tagId,
                parentSessionId = sessionId,
                parentFlowInstanceId = null,
                arcId = session.arcId
            )
        }
    }

    fun deletePulse(pulseId: Long) {
        viewModelScope.launch {
            pulseRepository.deletePulseAndCleanupTag(pulseId)
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            try {
                val removedTagId = sessionRepository.deleteSessionAndCleanupTag(sessionId)
                if (removedTagId != null) {
                    selectedTagIds.value = selectedTagIds.value - removedTagId
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
            }
        }
    }

    fun clearError() {
        uiState.value = uiState.value.copy(errorMessage = null)
    }

    fun openArcEditor(arcId: Long) {
        if (_arcEditorState.value.arcId == arcId || _arcEditorState.value.isSaving) return
        loadArcEditor(arcId)
    }

    fun retryArcEditorLoad() {
        val arcId = _arcEditorState.value.arcId ?: return
        if (_arcEditorState.value.isSaving || _arcEditorState.value.isLoading) return
        loadArcEditor(arcId)
    }

    private fun loadArcEditor(arcId: Long) {
        arcEditorLoadJob?.cancel()
        _arcEditorState.value = ArcEditorUiState(arcId = arcId, isLoading = true)
        arcEditorLoadJob = viewModelScope.launch {
            try {
                val metadata = arcMetadataRepository.get(arcId) ?: ArcMetadata(arcId)
                if (_arcEditorState.value.arcId != arcId) return@launch
                _arcEditorState.value = ArcEditorUiState(
                    arcId = arcId, title = metadata.title.orEmpty(), summary = metadata.summary.orEmpty(),
                    outcome = metadata.outcome.orEmpty(), highlight = metadata.highlight.orEmpty(),
                    nextStep = metadata.nextStep.orEmpty(), reflectionExpanded = metadata.hasReflection,
                    baseline = metadata
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (_arcEditorState.value.arcId == arcId) {
                    _arcEditorState.value = ArcEditorUiState(
                        arcId = arcId,
                        loadErrorResId = R.string.arc_details_load_error
                    )
                }
            }
        }
    }

    fun updateArcEditor(transform: (ArcEditorUiState) -> ArcEditorUiState) {
        _arcEditorState.update { current -> applyArcEditorUpdate(current, transform) }
    }

    fun requestCloseArcEditor() {
        val state = _arcEditorState.value
        if (state.isSaving) return
        arcEditorLoadJob?.cancel()
        _arcEditorState.update { if (it.isDirty) it.copy(showDiscardConfirmation = true) else ArcEditorUiState() }
    }

    fun keepEditingArc() = _arcEditorState.update { it.copy(showDiscardConfirmation = false) }
    fun discardArcChanges() {
        if (_arcEditorState.value.isSaving) return
        arcEditorLoadJob?.cancel()
        _arcEditorState.value = ArcEditorUiState()
    }

    fun saveArcDetails() {
        val snapshot = _arcEditorState.value
        val metadata = snapshot.normalized ?: return
        if (!snapshot.canSave) return
        _arcEditorState.update { it.copy(isSaving = true, showDiscardConfirmation = false, errorResId = null) }
        viewModelScope.launch {
            try {
                if (metadata.isEmpty) arcMetadataRepository.clear(metadata.arcId)
                else arcMetadataRepository.save(metadata)
                if (_arcEditorState.value.arcId == metadata.arcId) _arcEditorState.value = ArcEditorUiState()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (_arcEditorState.value.arcId == metadata.arcId) _arcEditorState.update {
                    it.copy(isSaving = false, errorResId = R.string.arc_details_save_error)
                }
            }
        }
    }

    private fun observeSessions() {
        viewModelScope.launch {
            uiState.value = uiState.value.copy(
                isLoading = true,
                errorMessage = null
            )

            combine(
                sessionsFlow,
                healthSnapshotsFlow,
                pulsesFlow,
                tagsFlow,
                selectedTagIds,
                period,
                anchorDayStartMs,
                viewJourneysTagId,
                isViewJourneysOpen,
                showScoreUiFlow,
                calmModeFlow,
                appLanguageTagFlow,
                arcMetadataFlow,
                chroniclePreviewsFlow,
                analyticsRepository.observe(),
                awardedSurges
            ) { arr: Array<Any?> ->
                val chronicleTexts = (arr[13] as List<com.kingkharnivore.skillz.data.model.dao.ChronicleSummary>)
                    .associate { (it.ownerType + "/" + it.ownerKey) to listOfNotNull(it.excerpt) }
                chronicleTextsFlowCache = chronicleTexts.filterKeys { it.startsWith("SESSION/") }
                    .mapKeys { it.key.removePrefix("SESSION/").toLong() }
                chronicleTextsPulseCache = chronicleTexts.filterKeys { it.startsWith("PULSE/") }
                    .mapKeys { it.key.removePrefix("PULSE/").toLong() }
                val sessions = (arr[0] as List<SessionEntity>).map { session ->
                    session.copy(
                        description = chronicleTexts["SESSION/${session.id}"]?.firstOrNull()
                            ?: session.description
                    )
                }
                val surgeBonuses = arr[15] as Map<Long, Int>
                val healthSnapshots = arr[1] as List<FlowHealthSnapshotEntity>
                val pulses = (arr[2] as List<PulseEntity>).map { pulse ->
                    pulse.copy(
                        description = chronicleTexts["PULSE/${pulse.id}"]?.firstOrNull()
                            ?: pulse.description
                    )
                }
                val tags = arr[3] as List<TagEntity>
                val currentTagIds = arr[4] as Set<Long>
                val currentPeriod = arr[5] as StoryPeriod
                val anchorStartMs = arr[6] as Long
                val viewTagId = arr[7] as Long?
                val viewOpen = arr[8] as Boolean
                val showScoreUi = arr[9] as Boolean
                val calmMode = arr[10] as Boolean
                val appLanguageTag = arr[11] as String?
                val arcMetadata = arr[12] as Map<Long, ArcMetadata>

                val hasAnyRecordedFlows = sessions.isNotEmpty()
                val hasAnyRecordedArtifacts = sessions.isNotEmpty() || pulses.isNotEmpty()
                val nowMs = System.currentTimeMillis()

                val tagNameById: Map<Long, String> = tags.associate { it.id to it.name }

                val firstRecordedAtMs: Long? =
                    listOfNotNull(
                        sessions.minOfOrNull { it.startTime },
                        pulses.minOfOrNull { it.createdAt }
                    ).minOrNull()

                val tagUsageCount: Map<Long, Int> =
                    buildList {
                        addAll(sessions.map { it.tagId })
                        addAll(pulses.mapNotNull { it.tagId })
                    }.groupingBy { it }.eachCount()

                val visibleTags: List<TagEntity> = tags.filter { (tagUsageCount[it.id] ?: 0) > 0 }

                val effectiveSelectedTagIds: Set<Long> =
                    currentTagIds.filterTo(linkedSetOf()) { (tagUsageCount[it] ?: 0) > 0 }

                val pulsesForTags: List<PulseEntity> =
                    if (effectiveSelectedTagIds.isEmpty()) {
                        pulses
                    } else {
                        pulses.filter { it.tagId != null && it.tagId in effectiveSelectedTagIds }
                    }

                val normalizedAnchor = TimeWindowUtils
                    .normalizeAnchor(anchorStartMs, currentPeriod)
                val window = TimeWindowUtils
                    .windowFor(normalizedAnchor, currentPeriod)

                val sessionsInWindow = if (currentPeriod == StoryPeriod.LIFETIME) sessions
                    else StorySessionWindow.project(sessions, window)
                val visibleSessions = if (effectiveSelectedTagIds.isEmpty()) sessionsInWindow
                    else sessionsInWindow.filter { it.tagId in effectiveSelectedTagIds }

                val visiblePulses =
                    pulsesForTags.filter { it.createdAt in window.startMs until window.endMs }

                val latestByTag = mutableMapOf<Long, Long>()
                visibleSessions.forEach { latestByTag[it.tagId] = maxOf(latestByTag[it.tagId] ?: Long.MIN_VALUE, it.createdAt) }
                visiblePulses.forEach { pulse -> pulse.tagId?.let { id ->
                    latestByTag[id] = maxOf(latestByTag[id] ?: Long.MIN_VALUE, pulse.createdAt)
                } }
                val visibleJourneyIdsInPriorityOrder = buildList {
                    addAll(visibleSessions.map { it.tagId })
                    addAll(visiblePulses.mapNotNull { it.tagId })
                }.groupingBy { it }.eachCount().entries.sortedWith(
                    compareByDescending<Map.Entry<Long, Int>> { it.value }
                        .thenByDescending { latestByTag[it.key] ?: Long.MIN_VALUE }
                ).map { it.key }

                val journeyColors = getOrCreateJourneyColors(
                    if (currentPeriod == StoryPeriod.LIFETIME) tags.map { it.id } else visibleJourneyIdsInPriorityOrder
                )

                val chronicleItems = buildChronicleItems(
                    allSessions = sessions,
                    sessionsInWindow = sessionsInWindow,
                    visibleSessionsInWindow = visibleSessions,
                    allPulses = pulses,
                    visiblePulsesInWindow = visiblePulses,
                    tags = tags,
                    healthSnapshots = healthSnapshots,
                    surgeBonuses = surgeBonuses,
                    journeyColors = journeyColors,
                    selectedTagIds = effectiveSelectedTagIds,
                    arcMetadata = arcMetadata
                )

                val todayAnchor = TimeWindowUtils.startOfPeriodMs(nowMs, currentPeriod)
                val isCurrentPeriod = normalizedAnchor == todayAnchor

                val topJourneysLast7d: List<Journey7dStatUiModel> =
                    if (isCurrentPeriod) {
                        val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L
                        val last7dStart = nowMs - sevenDaysMs

                        StorySessionWindow.project(sessions, TimeWindow(last7dStart, nowMs)).asSequence()
                            .groupBy { it.tagId }
                            .map { (tagId, ss) ->
                                Journey7dStatUiModel(
                                    tagId = tagId,
                                    tagName = tagNameById[tagId].orEmpty(),
                                    totalScore = ss.sumOf { it.scyraPoints },
                                    totalDurationMs = ss.sumOf { it.durationMs },
                                    sessionsCount = ss.size
                                )
                            }
                            .filter { it.tagName.isNotBlank() }
                            .sortedWith(
                                compareByDescending<Journey7dStatUiModel> {
                                    it.totalScore
                                }
                                    .thenByDescending { it.totalDurationMs }
                                    .thenByDescending { it.sessionsCount }
                            )
                            .take(5)
                            .toList()
                    } else {
                        emptyList()
                    }

                val sagasInView: List<Journey7dStatUiModel> =
                    sessionsInWindow.asSequence()
                        .groupBy { it.tagId }
                        .map { (tagId, ss) ->
                            Journey7dStatUiModel(
                                tagId = tagId,
                                tagName = tagNameById[tagId].orEmpty(),
                                totalScore = ss.sumOf { it.scyraPoints },
                                totalDurationMs = ss.sumOf { it.durationMs },
                                sessionsCount = ss.size
                            )
                        }
                        .filter { it.tagName.isNotBlank() }
                        .sortedWith(
                            compareByDescending<Journey7dStatUiModel> { it.totalScore }
                                .thenByDescending { it.totalDurationMs }
                                .thenByDescending { it.sessionsCount }
                        )
                        .toList()

                val viewJourneysSessions: List<FlowListItemUiModel> =
                    if (viewOpen && viewTagId != null) {
                        sessionsInWindow.asSequence()
                            .filter { it.tagId == viewTagId }
                            .sortedByDescending { it.createdAt }
                            .toList()
                            .toUiModels(tags, journeyColors, healthSnapshots, surgeBonuses)
                    } else {
                        emptyList()
                    }

                val viewJourneysTitle =
                    if (viewOpen && viewTagId != null) tagNameById[viewTagId].orEmpty() else ""

                val pulsesBySessionId: Map<Long, List<PulseListItemUiModel>> =
                    (if (currentPeriod == StoryPeriod.LIFETIME) pulses else visiblePulses)
                        .filter { it.parentSessionId != null }
                        .groupBy { it.parentSessionId!! }
                        .mapValues { (_, grouped) ->
                            grouped
                                .sortedByDescending { it.createdAt }
                                .toUiModels(tags)
                        }

                val totalDurationMs = visibleSessions.sumOf { it.durationMs }
                val totalScore = visibleSessions.sumOf { it.scyraPoints.toLong() }
                val visibleFlows = visibleSessions.toUiModels(tags, journeyColors, healthSnapshots, surgeBonuses)
                val currentSurgeScore = visibleFlows.sumOf { it.compositeSurgePoints.toLong() }

                FlowListUiState(
                    isLoading = false,
                    lifetimeStats = arr[14] as com.kingkharnivore.skillz.domain.analytics.LifetimeStats,
                    sessions = visibleFlows,
                    pulses = visiblePulses.toUiModels(tags),
                    chronicleItems = chronicleItems,
                    tags = visibleTags.toUiModels(),
                    selectedTagIds = effectiveSelectedTagIds,
                    totalDurationMs = totalDurationMs,
                    pulseCountInView = visiblePulses.size,
                    errorMessage = null,
                    period = currentPeriod,
                    anchorDayStartMs = normalizedAnchor,
                    currentScore = totalScore,
                    currentSurgeScore = currentSurgeScore,
                    currentSurgeBonus = visibleFlows.sumOf { it.surgePoints.toLong() },
                    topJourneysLast7d = topJourneysLast7d,
                    firstSessionStartMs = firstRecordedAtMs,
                    isCurrentPeriod = isCurrentPeriod,
                    hasAnyRecordedFlows = hasAnyRecordedFlows,
                    hasAnyRecordedArtifacts = hasAnyRecordedArtifacts,
                    sagasInView = sagasInView,
                    sagaPulsesInView = visiblePulses.toUiModels(tags),
                    pulsesBySessionId = pulsesBySessionId,
                    isViewJourneysOpen = viewOpen,
                    viewJourneysTitle = viewJourneysTitle,
                    viewJourneysSessions = viewJourneysSessions,
                    showScoreUi = showScoreUi,
                    calmMode = calmMode,
                    appLanguageTag = appLanguageTag
                )
            }
                .flowOn(Dispatchers.Default)
                .catch { e ->
                    uiState.value = uiState.value.copy(
                        isLoading = false,
                        errorMessage = e.message ?: "Something went wrong"
                    )
                }
                .collect { newState ->
                    uiState.value = newState
                }
        }
    }

    private fun setAnchorClamped(
        anchorCandidateMs: Long,
        periodValue: StoryPeriod,
        nowMs: Long = System.currentTimeMillis()
    ) {
        anchorDayStartMs.value = TimeWindowUtils.clampToFirstAndToday(
            anchorStartMs = TimeWindowUtils.normalizeAnchor(
                anchorCandidateMs, periodValue
            ),
            period = periodValue,
            firstSessionStartMs = uiState.value.firstSessionStartMs,
            nowMs = nowMs
        )
    }

    private fun getOrCreateJourneyColors(tagIds: List<Long>): Map<Long, Color> {
        val missingTagIds = tagIds.filter { it !in journeyColorMemory }

        if (missingTagIds.isNotEmpty()) {
            val palette = buildJourneyPalette()
            missingTagIds.forEach { tagId ->
                val color = palette[nextJourneyColorIndex % palette.size]
                journeyColorMemory[tagId] = color
                nextJourneyColorIndex++
            }
        }

        return tagIds.associateWith { tagId ->
            journeyColorMemory[tagId] ?: Color.Gray
        }
    }

    private fun buildJourneyPalette(): List<Color> {
        val base = listOf(
            Color(0xFF8B1E1E),
            Color(0xFF3A5F8C),
            Color(0xFF2F8F86),
            Color(0xFF6F9E91),
            Color(0xFFD1B45A),
            Color(0xFFCC8A3E),
            Color(0xFF7A4A32),
            Color(0xFF8C6AA8),
            Color(0xFF3E8F6B)
        )

        val lighter = base.map {
            androidx.compose.ui.graphics.lerp(it, Color.White, 0.18f)
        }
        val darker = base.map {
            androidx.compose.ui.graphics.lerp(it, Color.Black, 0.12f)
        }

        return buildList {
            addAll(base)
            addAll(lighter)
            addAll(darker)
        }
    }

    private fun List<SessionEntity>.toUiModels(
        tags: List<TagEntity>,
        journeyColors: Map<Long, Color>,
        healthSnapshots: List<FlowHealthSnapshotEntity>,
        surgeBonuses: Map<Long, Int>
    ): List<FlowListItemUiModel> {
        val tagNameById = tags.associate { it.id to it.name }
        val healthBySessionId = healthSnapshots.associateBy { it.sessionId }

        return map { session ->
            val health = healthBySessionId[session.id]
            FlowListItemUiModel(
                sessionId = session.id,
                title = session.title,
                description = session.description,
                chronicleTexts = chronicleTextsFlowCache[session.id].orEmpty(),
                tagId = session.tagId,
                tagName = tagNameById[session.tagId].orEmpty(),
                journeyColor = journeyColors[session.tagId] ?: Color.Gray,
                durationMs = session.durationMs,
                createdAt = session.createdAt,
                score = session.scyraPoints,
                isSoftMode = session.isSoftMode,
                mode = session.mode,
                isSurge = session.surgePlannedMs != null,
                // A calendar projection zeros the composite outside the completion window.
                surgePoints = if (session.surgePoints > 0) surgeBonuses[session.id] ?: 0 else 0,
                compositeSurgePoints = session.surgePoints,
                arcId = session.arcId,
                arcIndex = session.arcIndex,
                arcMultiplierUsed = session.arcMultiplierUsed,
                arcBonusPoints = session.arcBonusPoints,
                movementSteps = health?.steps,
                movementPoints = health?.rawMovementPoints ?: 0L,
                movementBonusUpdatedAfterSync = health?.updatedAfterSync ?: false
            )
        }
    }

    private fun List<PulseEntity>.toUiModels(
        tags: List<TagEntity>
    ): List<PulseListItemUiModel> {
        val tagNameById = tags.associate { it.id to it.name }

        return map { pulse ->
            PulseListItemUiModel(
                pulseId = pulse.id,
                title = pulse.title,
                description = pulse.description,
                chronicleTexts = chronicleTextsPulseCache[pulse.id].orEmpty(),
                tagId = pulse.tagId,
                tagName = pulse.tagId?.let { tagNameById[it].orEmpty() }.orEmpty(),
                createdAt = pulse.createdAt,
                parentSessionId = pulse.parentSessionId,
                arcId = pulse.arcId
            )
        }
    }

    private fun List<TagEntity>.toUiModels(): List<TagUiModel> =
        map { TagUiModel(id = it.id, name = it.name) }

    private fun buildChronicleItems(
        allSessions: List<SessionEntity>,
        sessionsInWindow: List<SessionEntity>,
        visibleSessionsInWindow: List<SessionEntity>,
        allPulses: List<PulseEntity>,
        visiblePulsesInWindow: List<PulseEntity>,
        tags: List<TagEntity>,
        healthSnapshots: List<FlowHealthSnapshotEntity>,
        surgeBonuses: Map<Long, Int>,
        journeyColors: Map<Long, Color>,
        selectedTagIds: Set<Long>,
        arcMetadata: Map<Long, ArcMetadata>
    ): List<ChronicleUiModel> {
        val visibleFlowUi = visibleSessionsInWindow.toUiModels(tags, journeyColors, healthSnapshots, surgeBonuses)
        val visibleFlowUiBySessionId = visibleFlowUi.associateBy { it.sessionId }

        val visiblePulseUi = visiblePulsesInWindow.toUiModels(tags)
        val visiblePulseUiById = visiblePulseUi.associateBy { it.pulseId }

        val visiblePulsesBySessionId = visiblePulsesInWindow
            .filter { it.parentSessionId != null }
            .groupBy { it.parentSessionId!! }

        val allByArcId = allSessions
            .filter { it.arcId != null }
            .groupBy { it.arcId!! }

        val windowByArcId = sessionsInWindow.filter { it.arcId != null }.groupBy { it.arcId!! }

        val visibleByArcId = visibleSessionsInWindow
            .filter { it.arcId != null }
            .groupBy { it.arcId!! }

        val topLevel = mutableListOf<Pair<Long, ChronicleUiModel>>()
        val emittedArcIds = mutableSetOf<Long>()

        visibleSessionsInWindow.forEach { session ->
            val arcId = session.arcId

            if (arcId == null) {
                val flowUi = visibleFlowUiBySessionId[session.id] ?: return@forEach
                val childPulses = visiblePulsesBySessionId[session.id]
                    .orEmpty()
                    .sortedByDescending { it.createdAt }
                    .mapNotNull { visiblePulseUiById[it.id] }

                topLevel += session.createdAt to ChronicleUiModel.StandaloneFlow(
                    flow = flowUi,
                    childPulses = childPulses
                )
                return@forEach
            }

            if (!emittedArcIds.add(arcId)) return@forEach

            val allArcSessions = allByArcId[arcId].orEmpty().sortedByDescending { it.createdAt }
            val visibleArcSessions = visibleByArcId[arcId]
                .orEmpty().sortedByDescending { it.createdAt }

            if (allArcSessions.size < 2) {
                val flowUi = visibleFlowUiBySessionId[session.id] ?: return@forEach
                val childPulses = visiblePulsesBySessionId[session.id]
                    .orEmpty()
                    .sortedByDescending { it.createdAt }
                    .mapNotNull { visiblePulseUiById[it.id] }

                topLevel += session.createdAt to ChronicleUiModel.StandaloneFlow(
                    flow = flowUi,
                    childPulses = childPulses
                )
                return@forEach
            }

            val visibleFlows = visibleArcSessions.mapIndexed { index, s ->
                ArcFlowItemUiModel(
                    flow = visibleFlowUiBySessionId[s.id]
                        ?: error("Missing ui model for visible session ${s.id}"),
                    childPulses = visiblePulsesBySessionId[s.id]
                        .orEmpty()
                        .sortedByDescending { it.createdAt }
                        .mapNotNull { visiblePulseUiById[it.id] },
                    isFirstVisibleInArc = index == 0,
                    isLastVisibleInArc = index == visibleArcSessions.lastIndex
                )
            }

            val hiddenFlowsCount = (allArcSessions.size - visibleArcSessions.size)
                .coerceAtLeast(0)
            val windowArcSessions = windowByArcId[arcId].orEmpty()
            val totalArcDurationMs = windowArcSessions.sumOf { it.durationMs }
            val totalArcScore = windowArcSessions.sumOf { it.scyraPoints }
            val peakMultiplier = allArcSessions.maxOfOrNull { it.arcMultiplierUsed ?: 0.0 }
                ?.takeIf { it > 0.0 }

            val visibleJourneyIds = visibleArcSessions.map { it.tagId }.distinct()
            val headerAccentColor = if (visibleJourneyIds.size == 1) {
                journeyColors[visibleJourneyIds.first()]
            } else {
                null
            }

            val filteredJourneyDurationMs =
                if (selectedTagIds.isNotEmpty()) {
                    windowArcSessions
                        .filter { it.tagId in selectedTagIds }
                        .sumOf { it.durationMs }
                        .takeIf { it > 0L }
                } else {
                    null
                }

            val filteredJourneyPercentOfArc =
                if (selectedTagIds.isNotEmpty() && totalArcDurationMs > 0L) {
                    val duration = windowArcSessions
                        .filter { it.tagId in selectedTagIds }
                        .sumOf { it.durationMs }

                    ((duration.toDouble() / totalArcDurationMs.toDouble()) * 100.0)
                        .toInt()
                        .coerceIn(0, 100)
                } else {
                    null
                }

            val arcTopTime = visibleArcSessions.maxOfOrNull { it.createdAt } ?: session.createdAt

            topLevel += arcTopTime to ChronicleUiModel.ArcGroup(
                arcId = arcId,
                headerAccentColor = headerAccentColor,
                totalArcDurationMs = totalArcDurationMs,
                totalArcScore = totalArcScore,
                peakMultiplier = peakMultiplier,
                visibleFlows = visibleFlows,
                hiddenFlowsCount = hiddenFlowsCount,
                totalFlowsCount = allArcSessions.size,
                filteredJourneyDurationMs = filteredJourneyDurationMs,
                filteredJourneyPercentOfArc = filteredJourneyPercentOfArc,
                metadata = arcMetadata[arcId]
            )
        }

        visiblePulsesInWindow
            .filter { it.parentSessionId == null }
            .forEach { pulse ->
                val pulseUi = visiblePulseUiById[pulse.id] ?: return@forEach
                topLevel += pulse.createdAt to ChronicleUiModel.StandalonePulse(pulseUi)
            }

        return topLevel
            .sortedByDescending { it.first }
            .map { it.second }
    }
}
