package io.legado.app.ui.book.knowledge

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.legado.app.R
import io.legado.app.data.entities.AiArtifact
import io.legado.app.data.entities.BookCharacterProfile
import io.legado.app.data.entities.isNonCharacterKnowledgeName
import io.legado.app.domain.gateway.BookKnowledgeGateway
import io.legado.app.data.repository.SceneMediaRepository
import io.legado.app.help.readaloud.cast.CastProfileMirror
import io.legado.app.help.readaloud.cast.BookCastStore
import io.legado.app.help.readaloud.cast.VoicePoolStore
import io.legado.app.domain.gateway.ReadAloudVoiceGateway
import io.legado.app.domain.model.readaloud.BookVoiceBinding
import io.legado.app.domain.usecase.IdentifyBookCharactersUseCase
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonArray
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import splitties.init.appCtx

private val ROLE_ORDER = mapOf(
    BookCharacterProfile.ROLE_MALE_LEAD to 0,
    BookCharacterProfile.ROLE_FEMALE_LEAD to 1,
    BookCharacterProfile.ROLE_MALE_SUPPORTING to 2,
    BookCharacterProfile.ROLE_FEMALE_SUPPORTING to 3,
    BookCharacterProfile.ROLE_PASSERBY to 4,
)

class BookCharacterListViewModel(
    bookUrl: String,
    private val bookKnowledgeGateway: BookKnowledgeGateway,
    private val identifyBookCharacters: IdentifyBookCharactersUseCase,
    private val sceneMediaRepository: SceneMediaRepository,
    private val voiceGateway: ReadAloudVoiceGateway,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        CharacterListUiState(bookUrl = bookUrl, isLoading = true)
    )
    val uiState = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<CharacterListEffect>(extraBufferCapacity = 8)
    val effects = _effects.asSharedFlow()

    private var allProfiles: List<BookCharacterProfile> = emptyList()
    private var castRowsById: Map<String, BookCastStore.BookCharacterRow> = emptyMap()
    private var voiceNamesByCharacter: Map<String, String> = emptyMap()
    private var identifiedCandidates: List<IdentifyBookCharactersUseCase.Candidate> = emptyList()
    private var knowledgeSynchronized = false

    init {
        load()
        viewModelScope.launch {
            sceneMediaRepository.avatarProgress.collect { progress ->
                _uiState.update { it.copy(avatarProgress = progress) }
            }
        }
        loadPersistedCandidates()
        observeIdentifyTask()
    }

    fun onIntent(intent: CharacterListIntent) {
        when (intent) {
            is CharacterListIntent.SetRoleFilter -> {
                _uiState.update { it.copy(roleFilter = intent.role) }
                applyFilter()
            }
            is CharacterListIntent.SetSearchQuery -> {
                _uiState.update { it.copy(searchQuery = intent.query) }
                applyFilter()
            }
            is CharacterListIntent.SetCharacterVoice -> setCharacterVoice(intent)
            CharacterListIntent.QuickOrganize -> quickOrganize()
            CharacterListIntent.ConfirmQuickOrganize -> confirmQuickOrganize()
            CharacterListIntent.DismissQuickOrganize -> _uiState.update { it.copy(organizePreview = null) }

            is CharacterListIntent.OpenCharacter -> {
                _effects.tryEmit(
                    CharacterListEffect.OpenCharacterDetail(
                        _uiState.value.bookUrl,
                        intent.characterId
                    )
                )
            }

            CharacterListIntent.AddCharacter -> {
                _effects.tryEmit(
                    CharacterListEffect.OpenCharacterDetail(
                        _uiState.value.bookUrl,
                        null
                    )
                )
            }
            CharacterListIntent.OpenAiIdentify -> _uiState.update {
                it.copy(
                    aiSheet = it.aiSheet ?: CharacterIdentifySheet(),
                    isAiSheetVisible = true,
                )
            }

            CharacterListIntent.DismissAiIdentify -> _uiState.update { it.copy(isAiSheetVisible = false) }
            CharacterListIntent.RunAiIdentify -> identifyCharacters()
            is CharacterListIntent.SetAiIdentifyReasoningLevel -> _uiState.update { state ->
                state.copy(aiSheet = state.aiSheet?.copy(reasoningLevel = intent.level))
            }
            is CharacterListIntent.ToggleAiCandidate -> _uiState.update { state ->
                state.copy(aiSheet = state.aiSheet?.copy(candidates = state.aiSheet.candidates.map { candidate ->
                    if (candidate.id == intent.id) candidate.copy(selected = !candidate.selected) else candidate
                }.toImmutableList()))
            }

            CharacterListIntent.SaveAiCandidates -> saveIdentifiedCandidates()
        }
    }

    fun refresh() {
        load()
    }

    private fun load() {
        val state = _uiState.value
        viewModelScope.launch {
                _uiState.update { it.copy(isLoading = true) }
            try {
                allProfiles = withContext(Dispatchers.IO) {
                    val shouldSynchronize = !knowledgeSynchronized
                    if (shouldSynchronize) {
                        sceneMediaRepository.syncKnowledgeModels(state.bookUrl)
                        // 配音角色与官方人物是同一批人：只有 cast_characters 行的老角色先补档案再列
                        CastProfileMirror.backfillAll(state.bookUrl)
                        knowledgeSynchronized = true
                    }
                    val loaded = bookKnowledgeGateway.getCharacterProfiles(state.bookUrl, 500).toMutableList()
                    if (loaded.none { it.name == "旁白" }) {
                        val narrator = BookCharacterProfile(
                            id = "narrator-${state.bookUrl.hashCode()}",
                            bookUrl = state.bookUrl,
                            name = "旁白",
                            role = BookCharacterProfile.ROLE_PASSERBY,
                            summary = "本书旁白声音配置",
                            source = BookCharacterProfile.SOURCE_AI,
                        )
                        bookKnowledgeGateway.upsertCharacterProfile(narrator)
                        loaded += narrator
                    }
                    val rows = BookCastStore.rowsForBook(state.bookUrl).associateBy { it.id }
                    castRowsById = rows
                    if (shouldSynchronize) {
                        // Role assignment is a one-time backfill. Re-running it on every resume
                        // can rewrite stale profiles while the user is only browsing the list.
                        ensureAutomaticRoles(loaded, rows)
                    }
                    bookKnowledgeGateway.getCharacterProfiles(state.bookUrl, 500).filterNot { isNonCharacterKnowledgeName(it.name) }
                }
                val voices = withContext(Dispatchers.IO) { voiceGateway.getEnabledVoices() }
                val voicePools = withContext(Dispatchers.IO) { VoicePoolStore.voicePoolMap() }
                val bindings = withContext(Dispatchers.IO) { voiceGateway.getBindings(state.bookUrl) }
                voiceNamesByCharacter = bindings.filter { it.subjectType == BookVoiceBinding.SUBJECT_CHARACTER }
                    .associate { it.subjectId to (voices.firstOrNull { voice -> voice.id == it.voiceId }?.displayName.orEmpty()) }
                _uiState.update { it.copy(voiceOptions = voices.map { voice ->
                    CharacterVoiceOptionUi(
                        id = voice.id,
                        name = voice.displayName,
                        poolNames = voicePools[voice.id].orEmpty().toList().toImmutableList(),
                        selected = bindings.any { it.voiceId == voice.id },
                    )
                }.toImmutableList()) }
                applyFilter()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _uiState.update { it.copy(isLoading = false) }
                _effects.tryEmit(
                    CharacterListEffect.ShowToast(
                        e.localizedMessage ?: appCtx.getString(R.string.load_failed)
                    )
                )
            }
        }
    }

    private fun setCharacterVoice(intent: CharacterListIntent.SetCharacterVoice) {
        viewModelScope.launch {
            val voice = voiceGateway.getVoice(intent.voiceId) ?: return@launch
            voiceGateway.upsertBinding(BookVoiceBinding(
                bookUrl = _uiState.value.bookUrl,
                subjectType = BookVoiceBinding.SUBJECT_CHARACTER,
                subjectId = intent.characterId,
                voiceId = voice.id,
                locked = true,
                source = BookVoiceBinding.SOURCE_USER,
                confidence = 1f,
            ))
            load()
        }
    }

    private fun quickOrganize() {
        viewModelScope.launch {
            runCatching {
                val preview = withContext(Dispatchers.IO) { sceneMediaRepository.previewKnowledgeCleanup(_uiState.value.bookUrl) }
                _uiState.update { it.copy(organizePreview = preview) }
            }.onFailure { error ->
                _effects.tryEmit(CharacterListEffect.ShowToast(error.message ?: appCtx.getString(R.string.load_failed)))
            }
        }
    }

    private fun confirmQuickOrganize() {
        viewModelScope.launch {
            _uiState.update { it.copy(organizeBusy = true) }
            runCatching {
                withContext(Dispatchers.IO) { sceneMediaRepository.applyKnowledgeCleanup(_uiState.value.bookUrl) }
                _uiState.update { it.copy(organizePreview = null, organizeBusy = false) }
                load()
            }.onSuccess { _effects.tryEmit(CharacterListEffect.ShowToast("人物档案整理完成")) }
                .onFailure { error ->
                    _uiState.update { it.copy(organizeBusy = false) }
                    _effects.tryEmit(CharacterListEffect.ShowToast(error.message ?: appCtx.getString(R.string.load_failed)))
                }
        }
    }

    private fun applyFilter() {
        val state = _uiState.value
        val filter = state.roleFilter
        val query = state.searchQuery.trim().lowercase()
        val characters = allProfiles
            .filter { filter.isEmpty() || it.role == filter }
            .filter { profile ->
                query.isBlank() || listOf(
                    profile.name,
                    profile.aliasesJson,
                    profile.voiceGender,
                    profile.voiceAgeBand,
                    profile.visualGender,
                    profile.age,
                    profile.summary,
                    profile.appearance,
                    profile.clothing,
                    profile.animePrototype,
                    profile.sceneItemPrompt,
                ).any { it.contains(query, ignoreCase = true) }
            }
            .sortedWith(
                compareByDescending<BookCharacterProfile> { castRowsById[it.id]?.lineCount ?: 0 }
                    .thenByDescending { castRowsById[it.id]?.chapterCount ?: 0 }
                    .thenBy { ROLE_ORDER[it.role] ?: 99 }
                    .thenBy { it.name },
            )
            .map { p ->
                val tags = GSON.fromJsonArray<String>(p.tagsJson).getOrNull().orEmpty()
                CharacterListItemUi(
                    id = p.id,
                    name = p.name,
                    avatarUri = p.avatarUri,
                    role = p.role,
                    summary = p.summary,
                    tags = tags.joinToString(", "),
                    animePrototype = p.animePrototype,
                    appearance = p.appearance,
                    chapterCount = castRowsById[p.id]?.chapterCount ?: 0,
                    lineCount = castRowsById[p.id]?.lineCount ?: 0,
                    voiceName = voiceNamesByCharacter[p.id].orEmpty(),
                )
            }.toImmutableList()
        _uiState.update { it.copy(isLoading = false, characters = characters) }
    }


    private suspend fun ensureAutomaticRoles(
        profiles: List<BookCharacterProfile>,
        rows: Map<String, BookCastStore.BookCharacterRow>,
    ) {
        val ranked = profiles.sortedWith(
            compareByDescending<BookCharacterProfile> { rows[it.id]?.lineCount ?: 0 }
                .thenByDescending { rows[it.id]?.chapterCount ?: 0 }
                .thenBy { it.name },
        )
        val male = ranked.filter { (it.visualGender.ifBlank { it.voiceGender }).equals("male", true) }
        val female = ranked.filter { (it.visualGender.ifBlank { it.voiceGender }).equals("female", true) }
        val updates = ranked.mapNotNull { profile ->
            val role = when {
                male.firstOrNull()?.id == profile.id -> BookCharacterProfile.ROLE_MALE_LEAD
                profile.id in male.drop(1).map { it.id } -> BookCharacterProfile.ROLE_MALE_SUPPORTING
                female.firstOrNull()?.id == profile.id -> BookCharacterProfile.ROLE_FEMALE_LEAD
                profile.id in female.drop(1).map { it.id } -> BookCharacterProfile.ROLE_FEMALE_SUPPORTING
                (rows[profile.id]?.lineCount ?: 0) <= 20 -> BookCharacterProfile.ROLE_PASSERBY
                else -> return@mapNotNull null
            }
            if (profile.role == role) null else profile.copy(role = role, updatedAt = System.currentTimeMillis())
        }
        updates.forEach { bookKnowledgeGateway.upsertCharacterProfile(it) }
    }

    private fun loadPersistedCandidates() {
        val bookUrl = _uiState.value.bookUrl
        viewModelScope.launch {
            val candidates = withContext(Dispatchers.IO) {
                identifyBookCharacters.loadLatest(bookUrl)
            }
            if (candidates.isNotEmpty()) {
                identifiedCandidates = candidates
                _uiState.update { state ->
                    val sheet = state.aiSheet
                    if (sheet?.loading == true || sheet?.candidates?.isNotEmpty() == true) state else {
                        state.copy(
                            aiSheet = sheet?.copy(candidates = candidates.toCandidateUi())
                                ?: CharacterIdentifySheet(candidates = candidates.toCandidateUi())
                        )
                    }
                }
            }
        }
    }

    private fun observeIdentifyTask() {
        val bookUrl = _uiState.value.bookUrl
        viewModelScope.launch {
            identifyBookCharacters.observeTask(bookUrl).collectLatest { task ->
                when (task?.status) {
                    AiArtifact.STATUS_RUNNING -> _uiState.update { state ->
                        val sheet = state.aiSheet ?: CharacterIdentifySheet()
                        state.copy(
                            aiSheet = sheet.copy(
                                loading = true,
                                error = null,
                                reasoning = task.reasoning,
                                toolNames = task.toolNames.toImmutableList(),
                                startedAt = if (sheet.startedAt == 0L) System.currentTimeMillis() else sheet.startedAt,
                            )
                        )
                    }

                    AiArtifact.STATUS_SUCCESS -> {
                        identifiedCandidates = identifyBookCharacters.decodeCandidates(task.output)
                        _uiState.update { state ->
                            state.copy(
                                aiSheet = (state.aiSheet ?: CharacterIdentifySheet()).copy(
                                    loading = false,
                                    error = null,
                                    candidates = identifiedCandidates.toCandidateUi(),
                                    reasoning = task.reasoning,
                                    toolNames = task.toolNames.toImmutableList(),
                                )
                            )
                        }
                    }

                    AiArtifact.STATUS_FAILED -> _uiState.update { state ->
                        state.copy(
                            aiSheet = (state.aiSheet ?: CharacterIdentifySheet()).copy(
                                loading = false,
                                error = task.errorMessage ?: appCtx.getString(R.string.load_failed),
                            )
                        )
                    }

                    else -> Unit
                }
            }
        }
    }

    private fun identifyCharacters() {
        val bookUrl = _uiState.value.bookUrl
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    aiSheet = CharacterIdentifySheet(
                        reasoningLevel = _uiState.value.aiSheet?.reasoningLevel
                            ?: io.legado.app.domain.model.AiReasoningLevel.AUTO,
                        loading = true,
                        startedAt = System.currentTimeMillis()
                    ),
                    isAiSheetVisible = true,
                )
            }
            try {
                withContext(Dispatchers.IO) {
                    identifyBookCharacters.start(
                        bookUrl,
                        _uiState.value.aiSheet?.reasoningLevel
                            ?: io.legado.app.domain.model.AiReasoningLevel.AUTO,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        aiSheet = CharacterIdentifySheet(
                            error = e.localizedMessage ?: appCtx.getString(R.string.load_failed)
                        ),
                        isAiSheetVisible = true,
                    )
                }
            }
        }
    }

    private fun saveIdentifiedCandidates() {
        val sheet = _uiState.value.aiSheet ?: return
        val selected = sheet.candidates.filter { it.selected }.mapNotNull { item ->
            identifiedCandidates.getOrNull(item.id.toIntOrNull() ?: -1)
        }
        if (selected.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(aiSheet = sheet.copy(loading = true)) }
            try {
                withContext(Dispatchers.IO) {
                    identifyBookCharacters.save(
                        _uiState.value.bookUrl,
                        selected
                    )
                }
                _uiState.update { it.copy(aiSheet = null, isAiSheetVisible = false) }
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        aiSheet = sheet.copy(
                            loading = false,
                            error = e.localizedMessage ?: appCtx.getString(R.string.save_failed)
                        )
                    )
                }
            }
        }
    }
}

private fun List<IdentifyBookCharactersUseCase.Candidate>.toCandidateUi() =
    mapIndexed { index, candidate ->
        CharacterIdentifyCandidateUi(
            id = index.toString(),
            name = candidate.name,
            summary = listOf(candidate.summary, candidate.evidence)
                .filter(String::isNotBlank)
                .joinToString("\n"),
        )
    }.toImmutableList()
