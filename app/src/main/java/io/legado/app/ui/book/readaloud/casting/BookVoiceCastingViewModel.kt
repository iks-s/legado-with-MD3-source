package io.legado.app.ui.book.readaloud.casting

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.legado.app.R
import io.legado.app.data.entities.BookCharacterProfile
import io.legado.app.domain.gateway.BookKnowledgeGateway
import io.legado.app.domain.gateway.ReadAloudVoiceGateway
import io.legado.app.domain.gateway.ReadStyleGateway
import io.legado.app.domain.model.readaloud.BookVoiceBinding
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.domain.usecase.AssignSpeechLeadCharacterUseCase
import io.legado.app.feature.readaloud.casting.LeadCharacterOptionUi
import io.legado.app.feature.reader.core.cast.CastMarkers
import io.legado.app.help.readaloud.cast.BookCastStore
import io.legado.app.help.readaloud.cast.VoicePoolStore
import io.legado.app.ui.book.knowledge.deleteCharacterAvatar
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import splitties.init.appCtx

class BookVoiceCastingViewModel(
    private val bookUrl: String,
    private val bookKnowledgeGateway: BookKnowledgeGateway,
    private val voiceGateway: ReadAloudVoiceGateway,
    /** 只为拿排版配置名列表：角色气泡弹层里「应用排版」那一节与高亮规则用同一份候选。 */
    private val styleGateway: ReadStyleGateway,
) : ViewModel() {

    private val _uiState = MutableStateFlow(BookVoiceCastingUiState(bookUrl = bookUrl))
    val uiState = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<BookVoiceCastingEffect>(extraBufferCapacity = 8)
    val effects = _effects.asSharedFlow()

    private var profiles: List<BookCharacterProfile> = emptyList()
    private var castRows: Map<String, BookCastStore.BookCharacterRow> = emptyMap()
    /** 只有角色行、没有可用档案的那批：见 [castingSources]。 */
    private var orphanRows: List<BookCastStore.BookCharacterRow> = emptyList()
    private var voices: List<ReadAloudVoice> = emptyList()
    private var bindings: List<BookVoiceBinding> = emptyList()

    /** 音色 → 引擎显示名，进页面/刷新时取一次，给旁白的音色候选当副标题。 */
    private var engineNames: Map<String, String> = emptyMap()
    private var voicePools: Map<String, Set<String>> = emptyMap()
    private var loadJob: Job? = null
    private val assignLeadCharacter = AssignSpeechLeadCharacterUseCase(bookKnowledgeGateway)

    init {
        load()
    }

    fun onIntent(intent: BookVoiceCastingIntent) {
        when (intent) {
            BookVoiceCastingIntent.Refresh -> load()
            is BookVoiceCastingIntent.SetSpecialVoice -> setSpecialVoice(intent.subjectType, intent.voiceId)
            is BookVoiceCastingIntent.SetLeadCharacter -> setLeadCharacter(intent)
            is BookVoiceCastingIntent.SaveCharacterOrder -> saveCharacterOrder(intent.characterIds)
            is BookVoiceCastingIntent.SetAvatar -> setAvatar(intent.characterId, intent.avatarUri)
        }
    }

    private fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val (liveProfiles, castRowsById) = withContext(Dispatchers.IO) {
                    // 人物档案与配音角色是同一批人：rowsForBook 会双向补齐缺的那一边
                    // （只有档案的补成角色、只有角色的补出档案），所以先跑它再读列表，
                    // 否则老角色会在这页显示成「还没有人物档案」。
                    BookCastStore.mergeDuplicateCharacterNames(bookUrl)
                    val rows = BookCastStore.rowsForBook(bookUrl).associateBy { it.id }
                    engineNames = VoicePoolStore.voiceEngineNames()
                    voicePools = VoicePoolStore.voicePoolMap()
                    // 取满 500（与 prune/ensure 那几处同一口径）：DAO 是 `order by updatedAt desc
                    // limit :limit`，要的少了就把最久没动过的角色静默截掉，而每分配一章都可能多建几条。
                    bookKnowledgeGateway.getCharacterProfiles(bookUrl, 500)
                        .filter { it.status == BookCharacterProfile.STATUS_ACTIVE } to rows
                }
                profiles = liveProfiles
                castRows = castRowsById
                profiles = withContext(Dispatchers.IO) {
                    ensureAutomaticRoles(profiles, castRows)
                }
                orphanRows = castingSources(profiles, castRowsById).second
                combine(
                    voiceGateway.observeVoices(),
                    voiceGateway.observeBindings(bookUrl),
                ) { latestVoices, latestBindings -> latestVoices to latestBindings }
                    .collect { (latestVoices, latestBindings) ->
                        voices = latestVoices
                        bindings = latestBindings
                        publishState()
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _uiState.update { it.copy(isLoading = false) }
                _effects.tryEmit(
                    BookVoiceCastingEffect.ShowToast(
                        e.localizedMessage ?: appCtx.getString(R.string.load_failed)
                    )
                )
            }
        }
    }

    private fun publishState() {
        val voicesById = voices.associateBy(ReadAloudVoice::id)
        val bindingsBySubject = bindings.associateBy { it.subjectType to it.subjectId }
        // 只列旁白：不列「未知男/未知女/未知」三条兜底行——旁白这里只需要选一个音色
        val specialItems = listOf(
            specialItem(BookVoiceBinding.SUBJECT_NARRATOR, CastingSubjectKind.Narrator),
            specialItem(BookVoiceBinding.SUBJECT_MALE_LEAD, CastingSubjectKind.MaleLead),
            specialItem(BookVoiceBinding.SUBJECT_FEMALE_LEAD, CastingSubjectKind.FemaleLead),
        )
        val characterItems = (
            profiles.filterNot { it.role == BookCharacterProfile.ROLE_MALE_LEAD || it.role == BookCharacterProfile.ROLE_FEMALE_LEAD }
                .map { profile -> castingItem(profile, castRows[profile.id]) } +
                orphanRows.map { row -> castingItem(null, row) }
            ).sortedWith(
            // 拖过排序的（sortOrder > 0）就按用户排的那份走；没排过的排在后面，
            // 其中男女主 / 男女配默认置顶（角色档次 ordinal 小的在前），再按台词数、名字。
            compareBy<VoiceCastingItemUi> { if (it.sortOrder > 0) it.sortOrder else Int.MAX_VALUE }
                .thenByDescending { it.lineCount }
                .thenByDescending { it.chapterCount }
                .thenBy { castRoleTierOf(it.role).ordinal }
                .thenBy { it.name }
        )
        val items = (specialItems + characterItems).map { item ->
            val binding = bindingsBySubject[item.subjectType to item.subjectId]
            val voice = binding?.voiceId?.let(voicesById::get)
            item.copy(
                hasBinding = binding != null,
                voiceId = binding?.voiceId.orEmpty(),
                voiceName = voice?.displayName.orEmpty(),
                voiceAvailable = voice?.let { it.available && it.enabled } == true,
            )
        }
        val voiceOptions = voices.map { voice ->
            VoiceOptionUi(
                id = voice.id,
                name = voice.displayName,
                engineType = voice.engineType,
                engineName = engineNames[voice.id] ?: voice.engineId,
                poolNames = voicePools[voice.id].orEmpty().toList().toImmutableList(),
                selectable = voice.available && voice.enabled,
            )
        }.sortedWith(
            compareByDescending<VoiceOptionUi> { it.selectable }
                .thenBy { it.engineType }
                .thenBy { it.name.lowercase() }
        )
        _uiState.update {
            it.copy(
                isLoading = false,
                items = items.toImmutableList(),
                voices = voiceOptions.toImmutableList(),
                characterOptions = profiles.map { profile ->
                    LeadCharacterOptionUi(profile.id, profile.name)
                }.toImmutableList(),
                configNames = styleGateway.currentState.items
                    .map { config -> config.name }
                    .filter { it.isNotBlank() }
                    .toImmutableList(),
            )
        }
    }

    private suspend fun ensureAutomaticRoles(
        current: List<BookCharacterProfile>,
        rows: Map<String, BookCastStore.BookCharacterRow>,
    ): List<BookCharacterProfile> {
        val ranked = current.sortedWith(
            compareByDescending<BookCharacterProfile> { rows[it.id]?.lineCount ?: 0 }
                .thenByDescending { rows[it.id]?.chapterCount ?: 0 }
                .thenBy { it.name },
        )
        val male = ranked.filter { (it.visualGender.ifBlank { it.voiceGender }).equals("male", true) }
        val female = ranked.filter { (it.visualGender.ifBlank { it.voiceGender }).equals("female", true) }
        val updated = ranked.map { profile ->
            if (profile.role.isNotBlank()) profile else {
                val role = when {
                    male.firstOrNull()?.id == profile.id -> BookCharacterProfile.ROLE_MALE_LEAD
                    profile.id in male.drop(1).map { it.id } -> BookCharacterProfile.ROLE_MALE_SUPPORTING
                    female.firstOrNull()?.id == profile.id -> BookCharacterProfile.ROLE_FEMALE_LEAD
                    profile.id in female.drop(1).map { it.id } -> BookCharacterProfile.ROLE_FEMALE_SUPPORTING
                    else -> ""
                }
                if (role.isBlank()) profile else profile.copy(role = role, updatedAt = System.currentTimeMillis())
            }
        }
        updated.filter { it.role.isNotBlank() }.forEach { profile ->
            val old = current.firstOrNull { it.id == profile.id }
            if (old?.role != profile.role) bookKnowledgeGateway.upsertCharacterProfile(profile)
        }
        return updated
    }

    private fun specialItem(subject: String, kind: CastingSubjectKind): VoiceCastingItemUi {
        val profile = profiles.firstOrNull { it.role == subject }
        return VoiceCastingItemUi(
            subjectType = subject,
            subjectId = subject,
            kind = kind,
            name = profile?.name.orEmpty(),
            leadCharacterId = profile?.id,
            description = if (kind == CastingSubjectKind.MaleLead || kind == CastingSubjectKind.FemaleLead) {
                profile?.name ?: appCtx.getString(R.string.feature_readaloud_lead_name_unset)
            } else "",
        )
    }

    private fun setLeadCharacter(intent: BookVoiceCastingIntent.SetLeadCharacter) {
        if (_uiState.value.savingLead || intent.subjectType !in setOf(
                BookVoiceBinding.SUBJECT_MALE_LEAD, BookVoiceBinding.SUBJECT_FEMALE_LEAD,
            )) return
        val name = intent.name.trim()
        if (!CastMarkers.isValidName(name) || name.isEmpty() || profiles.any {
                it.name == name && intent.characterId != null && it.id != intent.characterId
            }) {
            _effects.tryEmit(BookVoiceCastingEffect.ShowToast(
                appCtx.getString(R.string.feature_readaloud_lead_name_invalid),
            ))
            return
        }
        _uiState.update { it.copy(savingLead = true) }
        viewModelScope.launch {
            try {
                assignLeadCharacter(bookUrl, intent.subjectType, intent.characterId, name)
                withContext(Dispatchers.IO) {
                    // The existing mirror updates all assigned markers by the SAME profile ID.
                    BookCastStore.rowsForBook(bookUrl)
                    BookCastStore.reloadReaderChapter(bookUrl)
                }
                load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                showSaveError(error)
            } finally {
                _uiState.update { it.copy(savingLead = false) }
            }
        }
    }

    /**
     * 一张角色卡。[profile] 为空 = 这个人只有配音角色行（档案被停用/删掉，或两套 id 对不上），
     * 池、音色、变声、气泡都以角色行为准——那本来就是配音侧的权威值。
     */
    private fun castingItem(
        profile: BookCharacterProfile?,
        row: BookCastStore.BookCharacterRow?,
    ): VoiceCastingItemUi {
        val role = profile?.role.orEmpty()
        return VoiceCastingItemUi(
            subjectType = BookVoiceBinding.SUBJECT_CHARACTER,
            subjectId = profile?.id ?: row?.id.orEmpty(),
            kind = CastingSubjectKind.Character,
            name = row?.name ?: profile?.name.orEmpty(),
            // 档案的 role 存的是 male_lead 这类英文键，直接显示就成了英文；
            // 这里翻成中文名，未知值原样保留以便暴露新增取值
            description = castRoleLabelRes(role)?.let(appCtx::getString) ?: role,
            role = role,
            avatarUri = profile?.avatarUri,
            poolLabel = row?.poolLabel ?: VoicePoolStore.poolNameOrEmpty(profile?.voiceAgeBand),
            voiceEffect = row?.voiceEffect.orEmpty(),
            chapterCount = row?.chapterCount ?: 0,
            lineCount = row?.lineCount ?: 0,
            sortOrder = row?.sortOrder ?: 0,
            bubbleRuleJson = row?.bubbleRuleJson.orEmpty(),
        )
    }

    /**
     * 旁白的音色绑定。旁白不是角色，没有名字/声音池/变声器可存，只有这一条绑定：
     * 空 voiceId 就是删掉绑定，朗读侧回落到朗读引擎自己的默认发音人。
     */
    private fun setSpecialVoice(subject: String, voiceId: String) {
        if (subject !in setOf(
                BookVoiceBinding.SUBJECT_NARRATOR,
                BookVoiceBinding.SUBJECT_MALE_LEAD,
                BookVoiceBinding.SUBJECT_FEMALE_LEAD,
            )
        ) return
        val binding = bindings.firstOrNull {
            it.subjectType == subject && it.subjectId == subject
        }
        if (voiceId.isBlank()) {
            val doomed = binding ?: return
            viewModelScope.launch {
                try {
                    voiceGateway.deleteBinding(doomed)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    showSaveError(e)
                }
            }
            return
        }
        val voice = voices.firstOrNull { it.id == voiceId && it.available && it.enabled } ?: return
        viewModelScope.launch {
            try {
                voiceGateway.upsertBinding(
                    BookVoiceBinding(
                        bookUrl = bookUrl,
                        subjectType = subject,
                        subjectId = subject,
                        voiceId = voice.id,
                        locked = true,
                        source = BookVoiceBinding.SOURCE_USER,
                        confidence = 1f,
                        createdAt = binding?.createdAt ?: System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis(),
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showSaveError(e)
            }
        }
    }

    private fun saveCharacterOrder(characterIds: List<String>) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    BookCastStore.saveCharacterOrder(bookUrl, characterIds)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showSaveError(e)
            }
        }
    }

    /**
     * 卡片菜单里换头像：只改档案上那一列，其余字段原样写回。
     *
     * 换下来的那份是本地图就删掉（已经没人引用它了）；正文胶囊上那张图是分页时
     * 定下来的地址，不重排一次就还是旧头像。
     */
    private fun setAvatar(characterId: String, avatarUri: String) {
        val profile = profiles.firstOrNull { it.id == characterId } ?: return
        val updated = profile.copy(avatarUri = avatarUri.trim().takeIf { it.isNotBlank() })
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    bookKnowledgeGateway.upsertCharacterProfile(updated)
                    if (profile.avatarUri != updated.avatarUri) {
                        deleteCharacterAvatar(appCtx, profile.avatarUri)
                    }
                    BookCastStore.reloadReaderChapter(bookUrl)
                }
                profiles = profiles.map { if (it.id == updated.id) updated else it }
                publishState()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showSaveError(e)
            }
        }
    }

    private fun showSaveError(error: Throwable) {
        _effects.tryEmit(
            BookVoiceCastingEffect.ShowToast(
                error.localizedMessage ?: appCtx.getString(R.string.save_error)
            )
        )
    }
}

/**
 * 这一页列的是谁：档案与配音角色是同一批人，但列表**只按档案**长出来的话，
 * 角色行还活着、档案却不在（被自动清理停用、被删、两套 id 对不上、读档案被条数截断）
 * 就会让人从配音页凭空消失，而正文胶囊列表照旧找他得到。
 * 所以补一遍只有角色行的那批：以角色行为准列出来，池与音色本来就存在那一侧。
 */
internal fun castingSources(
    activeProfiles: List<BookCharacterProfile>,
    rowsById: Map<String, BookCastStore.BookCharacterRow>,
): Pair<List<BookCharacterProfile>, List<BookCastStore.BookCharacterRow>> {
    val profileIds = activeProfiles.mapTo(HashSet()) { it.id }
    return activeProfiles to rowsById.values.filterNot { it.id in profileIds }
}
