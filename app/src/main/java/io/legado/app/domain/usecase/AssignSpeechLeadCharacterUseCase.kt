package io.legado.app.domain.usecase

import io.legado.app.data.entities.BookCharacterProfile
import io.legado.app.domain.gateway.BookKnowledgeGateway
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonArray
import java.util.UUID

/** Assign a lead on the existing character profile, preserving IDs, aliases and linked history. */
class AssignSpeechLeadCharacterUseCase(private val knowledge: BookKnowledgeGateway) {
    suspend operator fun invoke(
        bookUrl: String,
        role: String,
        characterId: String?,
        name: String,
        now: Long = System.currentTimeMillis(),
    ): BookCharacterProfile {
        require(role == BookCharacterProfile.ROLE_MALE_LEAD || role == BookCharacterProfile.ROLE_FEMALE_LEAD)
        val trimmed = name.trim()
        require(trimmed.isNotEmpty())
        val profiles = knowledge.getCharacterProfiles(bookUrl, 500)
        val selected = characterId?.let { id -> profiles.firstOrNull { it.id == id } }
        require(characterId == null || selected != null)
        val byName = profiles.firstOrNull { it.name == trimmed }
        require(selected == null || byName == null || selected.id == byName.id)
        val byAlias = profiles.filter { profile ->
            trimmed in GSON.fromJsonArray<String>(profile.aliasesJson).getOrNull().orEmpty()
        }
        require(selected != null || byName != null || byAlias.size <= 1)
        val existing = selected ?: byName ?: byAlias.singleOrNull()
        val aliases = existing?.let {
            GSON.fromJsonArray<String>(it.aliasesJson).getOrNull().orEmpty() +
                listOfNotNull(it.name.takeIf { old -> old != trimmed })
        }.orEmpty().filter { it != trimmed }.distinct()
        val updated = (existing ?: BookCharacterProfile(
            id = UUID.randomUUID().toString(), bookUrl = bookUrl, name = trimmed, createdAt = now,
        )).copy(
            name = trimmed,
            aliasesJson = GSON.toJson(aliases),
            role = role,
            voiceGender = if (role == BookCharacterProfile.ROLE_MALE_LEAD) {
                BookCharacterProfile.VOICE_GENDER_MALE
            } else BookCharacterProfile.VOICE_GENDER_FEMALE,
            status = BookCharacterProfile.STATUS_ACTIVE,
            source = BookCharacterProfile.SOURCE_USER,
            updatedAt = now,
        )
        // Save the selected identity first; a failed save must never clear the previous lead.
        knowledge.upsertCharacterProfile(updated)
        profiles.filter {
            it.id != updated.id && it.role == role && it.status == BookCharacterProfile.STATUS_ACTIVE
        }.forEach { previous ->
            knowledge.upsertCharacterProfile(previous.copy(
                role = if (role == BookCharacterProfile.ROLE_MALE_LEAD) {
                    BookCharacterProfile.ROLE_MALE_SUPPORTING
                } else BookCharacterProfile.ROLE_FEMALE_SUPPORTING,
                updatedAt = now,
            ))
        }
        return updated
    }
}
