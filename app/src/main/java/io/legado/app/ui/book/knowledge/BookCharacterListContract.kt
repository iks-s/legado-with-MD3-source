package io.legado.app.ui.book.knowledge

import androidx.compose.runtime.Stable
import io.legado.app.domain.model.AiReasoningLevel
import io.legado.app.domain.model.KnowledgeAvatarProgress
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

@Stable
data class CharacterListUiState(
    val bookUrl: String = "",
    val isLoading: Boolean = false,
    val roleFilter: String = "",
    val searchQuery: String = "",
    val characters: ImmutableList<CharacterListItemUi> = persistentListOf(),
    val aiSheet: CharacterIdentifySheet? = null,
    val isAiSheetVisible: Boolean = false,
    val voiceOptions: ImmutableList<CharacterVoiceOptionUi> = persistentListOf(),
    val avatarProgress: KnowledgeAvatarProgress = KnowledgeAvatarProgress(),
    val organizePreview: io.legado.app.data.repository.SceneMediaRepository.KnowledgeOrganizePreview? = null,
    val organizeBusy: Boolean = false,
)

@Stable
data class CharacterVoiceOptionUi(
    val id: String,
    val name: String,
    val poolNames: ImmutableList<String> = persistentListOf(),
    val selected: Boolean = false,
)

@Stable
data class CharacterIdentifySheet(
    val reasoningLevel: AiReasoningLevel = AiReasoningLevel.AUTO,
    val loading: Boolean = false,
    val error: String? = null,
    val candidates: ImmutableList<CharacterIdentifyCandidateUi> = persistentListOf(),
    val reasoning: String = "",
    val toolNames: ImmutableList<String> = persistentListOf(),
    val startedAt: Long = 0L,
)

@Stable
data class CharacterIdentifyCandidateUi(
    val id: String,
    val name: String,
    val summary: String,
    val selected: Boolean = true
)

@Stable
data class CharacterListItemUi(
    val id: String,
    val name: String,
    val avatarUri: String?,
    val role: String,
    val summary: String,
    val tags: String,
    val animePrototype: String = "",
    val appearance: String = "",
    val chapterCount: Int = 0,
    val lineCount: Int = 0,
    val voiceName: String = "",
)

sealed interface CharacterListIntent {
    data class SetRoleFilter(val role: String) : CharacterListIntent
    data class SetSearchQuery(val query: String) : CharacterListIntent
    data class SetCharacterVoice(val characterId: String, val voiceId: String) : CharacterListIntent
    data object QuickOrganize : CharacterListIntent
    data object ConfirmQuickOrganize : CharacterListIntent
    data object DismissQuickOrganize : CharacterListIntent
    data class OpenCharacter(val characterId: String) : CharacterListIntent
    data object AddCharacter : CharacterListIntent
    data object OpenAiIdentify : CharacterListIntent
    data object RunAiIdentify : CharacterListIntent
    data class SetAiIdentifyReasoningLevel(val level: AiReasoningLevel) : CharacterListIntent
    data class ToggleAiCandidate(val id: String) : CharacterListIntent
    data object SaveAiCandidates : CharacterListIntent
    data object DismissAiIdentify : CharacterListIntent
}

sealed interface CharacterListEffect {
    data class OpenCharacterDetail(val bookUrl: String, val characterId: String?) :
        CharacterListEffect

    data class ShowToast(val message: String) : CharacterListEffect
}
