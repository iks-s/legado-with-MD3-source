package io.legado.app.ui.book.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import io.legado.app.R
import io.legado.app.data.entities.BookCharacterProfile
import io.legado.app.domain.model.AiReasoningLevel
import io.legado.app.ui.ai.AiReasoningLevelSection
import io.legado.app.ui.ai.AiTaskResultSheet
import io.legado.app.ui.widget.components.modalBottomSheet.SheetAction
import io.legado.app.ui.ai.chat.ReasoningCard
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.adaptiveContentPadding
import io.legado.app.ui.widget.components.AppFloatingActionButton
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.card.GlassCard
import io.legado.app.ui.widget.components.card.TextCard
import io.legado.app.ui.widget.components.checkBox.CheckboxItem
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.progressIndicator.AppCircularProgressIndicator
import io.legado.app.ui.widget.components.text.AnimatedTextLine
import io.legado.app.ui.widget.components.settingItem.TinyClickableSettingItem
import io.legado.app.ui.widget.components.topbar.GlassMediumFlexibleTopAppBar
import io.legado.app.ui.widget.components.topbar.GlassTopAppBarDefaults
import io.legado.app.ui.widget.components.topbar.TopBarActionButton
import io.legado.app.ui.widget.components.topbar.TopBarNavigationButton
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BookCharacterListScreen(
    state: CharacterListUiState,
    onIntent: (CharacterListIntent) -> Unit,
    effects: Flow<CharacterListEffect>,
    onBack: () -> Unit,
    onOpenDetail: (characterId: String?) -> Unit,
    onRefresh: () -> Unit,
) {
    val scrollBehavior = GlassTopAppBarDefaults.defaultScrollBehavior()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(effects) {
        effects.collectLatest { effect ->
            when (effect) {
                is CharacterListEffect.OpenCharacterDetail -> onOpenDetail(effect.characterId)
                is CharacterListEffect.ShowToast -> context.toastOnUi(effect.message)
            }
        }
    }

    DisposableEffect(lifecycleOwner, onRefresh) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AppScaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            GlassMediumFlexibleTopAppBar(
                title = stringResource(R.string.book_characters),
                navigationIcon = {
                    TopBarNavigationButton(onClick = onBack)
                },
                actions = {
                    TopBarActionButton(
                        onClick = { onIntent(CharacterListIntent.OpenAiIdentify) },
                        imageVector = Icons.Default.Person,
                        contentDescription = stringResource(R.string.ai_identify_characters),
                    )
                    TopBarActionButton(
                        onClick = { onIntent(CharacterListIntent.QuickOrganize) },
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = "AI快速整理人物档案",
                    )
                },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            AppFloatingActionButton(
                onClick = { onIntent(CharacterListIntent.AddCharacter) },
                icon = Icons.Default.Add,
                tooltipText = stringResource(R.string.add_character),
            )
        },
    ) { paddingValues ->
        if (state.isLoading && state.characters.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center,
            ) {
                AppCircularProgressIndicator()
            }
        } else {
            CharacterListContent(
                state = state,
                onIntent = onIntent,
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding(),
                paddingValues = paddingValues
            )
        }
    }
    CharacterIdentifySheet(state.aiSheet, state.isAiSheetVisible, onIntent)
    val organize = state.organizePreview
    if (organize != null) {
        val summary = buildString {
            append("将合并 ${organize.duplicateGroups.size} 组人物")
            if (organize.nonCharacterNames.isNotEmpty()) {
                append("；删除非人物档案：")
                append(organize.nonCharacterNames.joinToString("、"))
            }
            organize.duplicateGroups.take(8).forEach { group ->
                append("\n${group.aliases.joinToString("、")} → ${group.mainName}")
                append("（关系 ${group.relationCount}、事件 ${group.eventCount}、配音 ${group.voiceCount}）")
            }
        }
        AppAlertDialog(
            show = true,
            title = "AI快速整理预览",
            text = summary.ifBlank { "没有发现可整理的重复档案。" },
            confirmText = if (state.organizeBusy) "整理中…" else "确认整理",
            confirmEnabled = !state.organizeBusy && (organize.duplicateGroups.isNotEmpty() || organize.nonCharacterNames.isNotEmpty()),
            onConfirm = { onIntent(CharacterListIntent.ConfirmQuickOrganize) },
            dismissText = "取消",
            onDismiss = { if (!state.organizeBusy) onIntent(CharacterListIntent.DismissQuickOrganize) },
            onDismissRequest = { if (!state.organizeBusy) onIntent(CharacterListIntent.DismissQuickOrganize) },
        )
    }
}

@Composable
private fun CharacterIdentifySheet(
    sheet: CharacterIdentifySheet?,
    visible: Boolean,
    onIntent: (CharacterListIntent) -> Unit,
) {
    AiTaskResultSheet(
        show = visible && sheet != null,
        onDismissRequest = { onIntent(CharacterListIntent.DismissAiIdentify) },
        title = stringResource(R.string.ai_identify_characters),
        startSheetAction = if (sheet != null) SheetAction(
            onClick = { onIntent(CharacterListIntent.RunAiIdentify) },
            icon = Icons.Default.Refresh,
            contentDescription = stringResource(R.string.retry),
            enabled = !sheet.loading,
        ) else null,
        endSheetAction = if (sheet != null && sheet.candidates.isNotEmpty()) SheetAction(
            onClick = { onIntent(CharacterListIntent.SaveAiCandidates) },
            contentDescription = stringResource(R.string.ai_identify_characters_save),
            icon = Icons.Default.Save,
            enabled = !sheet.loading,
        ) else null,
    ) {
        // 思考档位原本是头部按钮点开的二级面板，头部槽位只表达单颗按钮，改为正文内选择。
        AiReasoningLevelSection(
            level = sheet?.reasoningLevel ?: AiReasoningLevel.AUTO,
            enabled = sheet != null && !sheet.loading,
            onLevelChange = { onIntent(CharacterListIntent.SetAiIdentifyReasoningLevel(it)) },
        )
        when {
            sheet == null -> Unit
            sheet.loading -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) { AppCircularProgressIndicator() }
                sheet.toolNames.forEach { toolName ->
                    TextCard(text = toolName)
                }
                ReasoningCard(
                    text = sheet.reasoning,
                    isStreaming = true,
                    messageCreatedAt = sheet.startedAt,
                )
            }

            sheet.error != null -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AnimatedTextLine(sheet.error, color = LegadoTheme.colorScheme.error)
            }

            sheet.candidates.isEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AnimatedTextLine(
                    stringResource(R.string.ai_identify_characters_hint),
                    color = LegadoTheme.colorScheme.onSurfaceVariant
                )
            }

            else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                sheet.candidates.forEach { candidate ->
                    CharacterIdentifyCandidateRow(candidate, onIntent)
                }
            }
        }
    }
}

@Composable
private fun CharacterIdentifyCandidateRow(
    candidate: CharacterIdentifyCandidateUi,
    onIntent: (CharacterListIntent) -> Unit,
) {
    val expanded = rememberSaveable(candidate.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CheckboxItem(
            title = candidate.name,
            checked = candidate.selected,
            onCheckedChange = { onIntent(CharacterListIntent.ToggleAiCandidate(candidate.id)) },
        )
        if (candidate.summary.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded.value = !expanded.value }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedTextLine(
                    text = candidate.summary.lineSequence().firstOrNull().orEmpty(),
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                AppIcon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = LegadoTheme.colorScheme.onSurfaceVariant,
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = expanded.value,
                enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut(),
            ) {
                AnimatedTextLine(
                    candidate.summary,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CharacterListContent(
    state: CharacterListUiState,
    onIntent: (CharacterListIntent) -> Unit,
    modifier: Modifier = Modifier,
    paddingValues: PaddingValues
) {
    val groups = listOf(
        BookCharacterProfile.ROLE_MALE_LEAD to stringResource(R.string.role_male_lead),
        BookCharacterProfile.ROLE_FEMALE_LEAD to stringResource(R.string.role_female_lead),
        BookCharacterProfile.ROLE_MALE_SUPPORTING to stringResource(R.string.role_male_supporting),
        BookCharacterProfile.ROLE_FEMALE_SUPPORTING to stringResource(R.string.role_female_supporting),
        BookCharacterProfile.ROLE_PASSERBY to stringResource(R.string.role_passerby),
    )
    var expandedGroups by remember {
        mutableStateOf(setOf(BookCharacterProfile.ROLE_MALE_LEAD, BookCharacterProfile.ROLE_FEMALE_LEAD))
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = adaptiveContentPadding(
            top = paddingValues.calculateTopPadding(),
            bottom = 120.dp
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = { onIntent(CharacterListIntent.SetSearchQuery(it)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { androidx.compose.material3.Text(stringResource(R.string.search)) },
            )
        }
        if (state.avatarProgress.active) {
            item {
                AnimatedTextLine(
                    text = "头像生成：${state.avatarProgress.completed}/${state.avatarProgress.total} ${state.avatarProgress.currentName}",
                    color = LegadoTheme.colorScheme.primary,
                )
            }
        }
        state.avatarProgress.error?.let { error ->
            item {
                AnimatedTextLine(
                    text = "头像生成失败：$error",
                    color = LegadoTheme.colorScheme.error,
                )
            }
        }
        if (state.characters.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 64.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedTextLine(
                        text = stringResource(R.string.character_empty_hint),
                        style = LegadoTheme.typography.bodyMedium,
                        color = LegadoTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        groups.forEach { (role, label) ->
            val members = state.characters.filter { profile ->
                if (role == BookCharacterProfile.ROLE_PASSERBY) {
                    profile.role.isBlank() || profile.role == role
                } else profile.role == role
            }
            if (members.isNotEmpty()) {
                item(key = "character-group:$role") {
                    TinyClickableSettingItem(
                        title = label,
                        description = "${members.size} 人物 · ${if (role in expandedGroups) "收起" else "展开"}",
                        onClick = {
                            expandedGroups = if (role in expandedGroups) expandedGroups - role else expandedGroups + role
                        },
                    )
                }
                if (role in expandedGroups) items(members, key = { it.id }) { character ->
                    CharacterListItem(
                        character = character,
                        voiceOptions = state.voiceOptions,
                        onVoiceSelected = { voiceId -> onIntent(CharacterListIntent.SetCharacterVoice(character.id, voiceId)) },
                        onClick = { onIntent(CharacterListIntent.OpenCharacter(character.id)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CharacterListItem(
    character: CharacterListItemUi,
    voiceOptions: List<CharacterVoiceOptionUi>,
    onVoiceSelected: (String) -> Unit,
    onClick: () -> Unit,
) {
    val avatarLoadFailed = remember(character.avatarUri) { mutableStateOf(false) }
    var expanded by rememberSaveable(character.id) { mutableStateOf(false) }
    var voiceMenuExpanded by remember { mutableStateOf(false) }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        containerColor = LegadoTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(LegadoTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                if (!character.avatarUri.isNullOrBlank() && !avatarLoadFailed.value) {
                    AsyncImage(
                        model = character.avatarUri,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape),
                        contentScale = ContentScale.Crop,
                        onError = { avatarLoadFailed.value = true },
                    )
                } else {
                    AppIcon(
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = LegadoTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AnimatedTextLine(
                        text = character.name,
                        style = LegadoTheme.typography.titleSmall,
                    )
                    if (character.role.isNotBlank()) {
                        val roleLabel = when (character.role) {
                            BookCharacterProfile.ROLE_MALE_LEAD -> stringResource(R.string.role_male_lead)
                            BookCharacterProfile.ROLE_FEMALE_LEAD -> stringResource(R.string.role_female_lead)
                            BookCharacterProfile.ROLE_MALE_SUPPORTING -> stringResource(R.string.role_male_supporting)
                            BookCharacterProfile.ROLE_FEMALE_SUPPORTING -> stringResource(R.string.role_female_supporting)
                            BookCharacterProfile.ROLE_PASSERBY -> stringResource(R.string.role_passerby)
                            else -> character.role
                        }
                        TextCard(text = roleLabel)
                    }
                }
                if (character.summary.isNotBlank()) {
                    AnimatedTextLine(
                        text = character.summary,
                        style = LegadoTheme.typography.bodySmall,
                        color = LegadoTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (expanded) Int.MAX_VALUE else 2,
                    )
                }
                if (character.lineCount > 0 || character.chapterCount > 0) {
                    AnimatedTextLine(
                        text = "配音：${character.lineCount}句 · ${character.chapterCount}章",
                        style = LegadoTheme.typography.labelMedium,
                        color = LegadoTheme.colorScheme.primary,
                    )
                }
                Box {
                    TextButton(onClick = { voiceMenuExpanded = true }) { Text(character.voiceName.ifBlank { "选择音色" }) }
                    DropdownMenu(expanded = voiceMenuExpanded, onDismissRequest = { voiceMenuExpanded = false }) {
                        voiceOptions.groupBy { it.poolNames.firstOrNull().orEmpty().ifBlank { "未分组" } }
                            .toSortedMap()
                            .forEach { (poolName, poolVoices) ->
                                DropdownMenuItem(
                                    text = { Text("【$poolName】") },
                                    enabled = false,
                                    onClick = {},
                                )
                                poolVoices.forEach { voice ->
                                    DropdownMenuItem(
                                        text = { Text(voice.name) },
                                        onClick = { voiceMenuExpanded = false; onVoiceSelected(voice.id) },
                                    )
                                }
                            }
                    }
                }
                if (expanded) {
                    if (character.appearance.isNotBlank()) AnimatedTextLine(character.appearance, color = LegadoTheme.colorScheme.onSurfaceVariant)
                    if (character.animePrototype.isNotBlank()) AnimatedTextLine("Anime/game: ${character.animePrototype}", color = LegadoTheme.colorScheme.onSurfaceVariant)
                    if (character.tags.isNotBlank()) AnimatedTextLine(character.tags, color = LegadoTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = { expanded = !expanded }) {
                AppIcon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (expanded) stringResource(R.string.collapse) else stringResource(R.string.expand),
                    tint = LegadoTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
