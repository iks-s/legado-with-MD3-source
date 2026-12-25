package io.legado.app.feature.aicomment

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.domain.model.AiCommentReplyRole
import io.legado.app.domain.model.AiCommentContextScope
import io.legado.app.domain.model.AiCommentStyle
import io.legado.app.ui.theme.LegadoTheme

@Composable
fun AiCommentScreen(
    state: AiCommentUiState,
    onIntent: (AiCommentIntent) -> Unit,
    onBack: () -> Unit,
    discussionOnly: Boolean = false,
    embedded: Boolean = false,
    /** The reader window treats its close button as "stop commenting", not just "hide window". */
    closeStopsAuto: Boolean = false,
    /** Opens the full settings view; compact views show it as a text action. */
    onOpenSettings: (() -> Unit)? = null,
) {
    // The in-reader window is a discussion view only: no switches, notices or settings entry.
    val compact = embedded || discussionOnly
    Column(
        Modifier.fillMaxSize().background(LegadoTheme.colorScheme.surface)
            .then(if (embedded) Modifier else Modifier.statusBarsPadding()).navigationBarsPadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.ai_comment_title), Modifier.weight(1f),
                style = LegadoTheme.typography.titleMedium,
            )
            if (compact) {
                TextButton(onClick = { onIntent(AiCommentIntent.Generate()) }, enabled = !state.busy) {
                    Text(stringResource(R.string.feature_ai_comment_generate_current))
                }
                onOpenSettings?.let { open ->
                    TextButton(onClick = open, enabled = !state.busy) {
                        Text(stringResource(R.string.feature_ai_comment_settings_entry))
                    }
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!compact) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.feature_ai_comment_auto_generate), Modifier.weight(1f))
                    val label = stringResource(R.string.feature_ai_comment_auto_generate)
                    Switch(
                        checked = state.autoGenerate,
                        onCheckedChange = { onIntent(AiCommentIntent.AutoGenerate(it)) },
                        modifier = Modifier.semantics { contentDescription = label },
                    )
                }
                Text(stringResource(R.string.feature_ai_comment_auto_hint), style = LegadoTheme.typography.bodySmall)
                CommentsPerParagraphPicker(state, onIntent)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = { onIntent(AiCommentIntent.Generate()) },
                        enabled = !state.busy,
                    ) { Text(stringResource(R.string.feature_ai_comment_generate_current)) }
                    TextButton(
                        onClick = { onIntent(AiCommentIntent.GenerateBatch(AiCommentContextScope.FULL_CHAPTER, null)) },
                        enabled = !state.busy && state.chapterAvailable,
                    ) { Text(stringResource(R.string.feature_ai_comment_generate_chapter)) }
                }
                Text(stringResource(R.string.feature_ai_comment_scope_hint), style = LegadoTheme.typography.bodySmall)
            }
            if (compact) {
                if (state.busy) {
                    Text(stringResource(R.string.feature_ai_comment_generating), color = LegadoTheme.colorScheme.primary)
                }
                if (state.loading) CircularProgressIndicator()
                state.error?.let { failure ->
                    Text(stringResource(failure.resourceId()), color = LegadoTheme.colorScheme.error)
                }
                if (!state.loading && state.comments.isEmpty()) {
                    Text(stringResource(R.string.feature_ai_comment_empty), style = LegadoTheme.typography.bodyMedium)
                }
                state.comments.forEachIndexed { index, comment ->
                    if (index > 0) HorizontalDivider()
                    AiCommentCard(comment, state.busy, showAiBadge = false, characterMode = comment.style == AiCommentStyle.CHARACTER) {
                        onIntent(AiCommentIntent.ToggleLike(comment.id))
                    }
                }
            }
            if (!compact) {
                HorizontalDivider()
                ModelPicker(state) { onIntent(AiCommentIntent.SelectModel(it)) }
                AiCommentStyle.entries.forEach { style ->
                    val label = styleLabel(style)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = style in state.enabledStyles,
                            onCheckedChange = { enabled ->
                                if (enabled || state.enabledStyles.size > 1) {
                                    onIntent(AiCommentIntent.ToggleStyle(style, enabled))
                                }
                            },
                            enabled = !state.busy,
                            modifier = Modifier.semantics { contentDescription = label },
                        )
                        Text(label)
                    }
                }
                OutlinedTextField(
                    value = state.globalPrompt,
                    onValueChange = { onIntent(AiCommentIntent.GlobalPrompt(it.take(3000))) },
                    label = { Text(stringResource(R.string.feature_ai_comment_global_prompt_label)) },
                    modifier = Modifier.fillMaxWidth(), enabled = !state.busy, maxLines = 4,
                )
                OutlinedTextField(
                    value = state.bookPrompt,
                    onValueChange = { onIntent(AiCommentIntent.BookPrompt(it.take(3000))) },
                    label = { Text(stringResource(R.string.feature_ai_comment_book_prompt_label)) },
                    modifier = Modifier.fillMaxWidth(), enabled = !state.busy, maxLines = 4,
                )
                val humanizerLabel = stringResource(R.string.feature_ai_comment_humanizer_enabled)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = state.humanizerEnabled,
                        onCheckedChange = { onIntent(AiCommentIntent.HumanizerEnabled(it)) },
                        enabled = !state.busy,
                        modifier = Modifier.semantics { contentDescription = humanizerLabel },
                    )
                    Text(humanizerLabel)
                }
                Text(stringResource(R.string.feature_ai_comment_humanizer_source), style = LegadoTheme.typography.bodySmall)
                OutlinedTextField(
                    value = state.humanizerSkill,
                    onValueChange = { onIntent(AiCommentIntent.HumanizerSkill(it)) },
                    label = { Text(stringResource(R.string.feature_ai_comment_humanizer_skill)) },
                    modifier = Modifier.fillMaxWidth(), enabled = !state.busy, minLines = 4, maxLines = 10,
                )
                TextButton(onClick = { onIntent(AiCommentIntent.SavePreferences) }, enabled = !state.busy) {
                    Text(
                        stringResource(
                            if (state.settingsSaved) R.string.feature_ai_comment_saved
                            else R.string.feature_ai_comment_save_prompts,
                        ),
                    )
                }
            }
        }
    }
}

/** One paragraph can hold 1-3 different comments; each keeps its own random 1-3 replies. */
@Composable
private fun CommentsPerParagraphPicker(state: AiCommentUiState, onIntent: (AiCommentIntent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.feature_ai_comment_per_paragraph), style = LegadoTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..3).forEach { count ->
                val selected = state.commentsPerParagraph == count
                val label = stringResource(R.string.feature_ai_comment_per_paragraph_value, count)
                FilterChip(
                    selected = selected,
                    onClick = { onIntent(AiCommentIntent.CommentsPerParagraph(count)) },
                    enabled = !state.busy,
                    label = { Text(label) },
                    modifier = Modifier.semantics { contentDescription = label },
                )
            }
        }
        Text(stringResource(R.string.feature_ai_comment_per_paragraph_desc), style = LegadoTheme.typography.bodySmall)
    }
}

@Composable
private fun ModelPicker(state: AiCommentUiState, onSelect: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val selected = state.models.firstOrNull { it.id == state.selectedModelId }
    Column {
        Text(stringResource(R.string.feature_ai_comment_model_label), style = LegadoTheme.typography.labelLarge)
        Box {
            TextButton(onClick = { expanded = true }, enabled = !state.busy && state.models.isNotEmpty()) {
                Text(selected?.name ?: stringResource(R.string.feature_ai_comment_model_default))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                state.models.forEach { model ->
                    DropdownMenuItem(
                        text = { Text(model.name) },
                        onClick = { expanded = false; onSelect(model.id) },
                    )
                }
            }
        }
        if (state.models.isEmpty()) {
            Text(stringResource(R.string.feature_ai_comment_no_model), color = LegadoTheme.colorScheme.error)
        }
    }
}

@Composable
private fun AiCommentCard(item: AiCommentItemUi, busy: Boolean, showAiBadge: Boolean, characterMode: Boolean, onLike: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CommentAuthor(
            item.id,
            isUser = false,
            showAiBadge = showAiBadge && !characterMode,
            displayName = if (characterMode) item.speakerName ?: "旁白" else null,
        ) {
            Text(item.text, style = LegadoTheme.typography.bodyLarge)
        }
        Column(Modifier.padding(start = 48.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val label = stringResource(R.string.feature_ai_comment_local_like_semantics, item.localLikeCount)
                TextButton(
                    onClick = onLike, enabled = !busy,
                    modifier = Modifier.semantics { contentDescription = label },
                ) {
                    Text("❤️ ${item.simulatedLikeCount + item.localLikeCount}", style = LegadoTheme.typography.labelSmall)
                }
            }
            item.replies.forEach { reply ->
                CommentAuthor(
                    reply.id, isUser = reply.role == AiCommentReplyRole.USER, compact = true,
                    showAiBadge = showAiBadge && !characterMode,
                    displayName = if (characterMode && reply.role == AiCommentReplyRole.AI) reply.speakerName ?: "旁白" else null,
                ) {
                    Text(reply.text, style = LegadoTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun CommentAuthor(
    id: String,
    isUser: Boolean,
    compact: Boolean = false,
    showAiBadge: Boolean = true,
    displayName: String? = null,
    content: @Composable () -> Unit,
) {
    val avatars = listOf("🐈", "🐧", "🐰", "🐻", "🦊", "🐼", "🦉", "🐳", "🍊", "🌙", "🍵", "🌿")
    val names = stringResource(R.string.feature_ai_comment_reader_names).split('|')
    val hash = id.hashCode() and Int.MAX_VALUE
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Box(
            Modifier.size(if (compact) 27.dp else 38.dp)
                .background(LegadoTheme.colorScheme.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Text(if (isUser) "🙂" else avatars[hash % avatars.size]) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    displayName ?: if (isUser) stringResource(R.string.feature_ai_comment_reader_self)
                    else names[hash % names.size],
                    style = LegadoTheme.typography.labelLarge,
                )
                if (!isUser && showAiBadge) {
                    Text(
                        stringResource(R.string.feature_ai_comment_ai_badge),
                        color = LegadoTheme.colorScheme.primary, style = LegadoTheme.typography.labelSmall,
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun styleLabel(style: AiCommentStyle): String = when (style) {
    AiCommentStyle.BANTER -> stringResource(R.string.feature_ai_comment_style_banter)
    AiCommentStyle.EXPLAIN -> stringResource(R.string.feature_ai_comment_style_explain)
    AiCommentStyle.MEME -> stringResource(R.string.feature_ai_comment_style_meme)
    AiCommentStyle.CHARACTER -> stringResource(R.string.feature_ai_comment_style_character)
}

@Composable
private fun AiCommentFailureUi.resourceId(): Int = when (this) {
    AiCommentFailureUi.MODEL_UNAVAILABLE -> R.string.feature_ai_comment_error_model
    AiCommentFailureUi.NO_STYLE_ENABLED -> R.string.feature_ai_comment_error_style
    AiCommentFailureUi.INTERRUPTED_CONFIRMATION_REQUIRED -> R.string.feature_ai_comment_error_interrupted
    AiCommentFailureUi.INVALID_RESPONSE -> R.string.feature_ai_comment_error_response
    AiCommentFailureUi.DUPLICATE_RESPONSE -> R.string.feature_ai_comment_error_duplicate
    AiCommentFailureUi.COMMENT_NOT_FOUND -> R.string.feature_ai_comment_error_comment
    AiCommentFailureUi.EMPTY_REPLY -> R.string.feature_ai_comment_error_reply
    AiCommentFailureUi.AUTHENTICATION -> R.string.feature_ai_comment_error_auth
    AiCommentFailureUi.PERMISSION -> R.string.feature_ai_comment_error_permission
    AiCommentFailureUi.QUOTA -> R.string.feature_ai_comment_error_quota
    AiCommentFailureUi.RATE_LIMIT -> R.string.feature_ai_comment_error_rate
    AiCommentFailureUi.NETWORK -> R.string.feature_ai_comment_error_network
    AiCommentFailureUi.STORAGE -> R.string.feature_ai_comment_error_storage
    AiCommentFailureUi.REQUEST -> R.string.feature_ai_comment_error_generic
}
