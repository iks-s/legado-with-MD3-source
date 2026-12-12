package io.legado.app.ui.widget.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Comment
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import io.legado.app.R
import io.legado.app.ui.book.toc.TocItemUi
import io.legado.app.ui.book.toc.TocAudioDownloadState
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.icon.AppIcon

/**
 * 目录行右侧的状态图标：角色分配、场景图片、AI 段评和听书音频。
 *
 * 每个图标都装进等大的方框，间距由 Row 统一给出，避免不同图标自身留白不同造成的错位。
 * 放在字数徽标的左边，自己只占内容宽度，字数徽标那侧是包裹内容的，所以「12131字」变宽也不会挤。
 */
@Composable
fun ChapterStatusIcons(
    item: TocItemUi,
    iconSize: Dp,
    spacing: Dp,
    modifier: Modifier = Modifier,
) {
    if (!item.hasCastAssignment && !item.hasGeneratedImage && !item.hasAiComment &&
        item.audioDownloadState == TocAudioDownloadState.None
    ) return
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing),
    ) {
        if (item.hasCastAssignment) {
            StatusIcon(iconSize) {
                AppIcon(
                    imageVector = Icons.Default.Groups,
                    contentDescription = stringResource(R.string.cast_assignment_state),
                    modifier = Modifier.size(iconSize),
                    tint = LegadoTheme.colorScheme.primary,
                )
            }
        }
        if (item.hasGeneratedImage) {
            StatusIcon(iconSize) {
                AppIcon(
                    imageVector = Icons.Default.Image,
                    contentDescription = stringResource(R.string.toc_scene_image_saved),
                    modifier = Modifier.size(iconSize),
                    tint = LegadoTheme.colorScheme.tertiary,
                )
            }
        }
        if (item.hasAiComment) {
            StatusIcon(iconSize) {
                AppIcon(
                    imageVector = Icons.Default.Comment,
                    contentDescription = stringResource(R.string.ai_comment_title),
                    modifier = Modifier.size(iconSize),
                    // Primary follows every palette's day/night pair; secondary can read as
                    // near-background in some dark presets.
                    tint = LegadoTheme.colorScheme.primary,
                )
            }
        }
        if (item.audioDownloadState != TocAudioDownloadState.None) {
            StatusIcon(iconSize) {
                AppIcon(
                    imageVector = if (item.audioDownloadState == TocAudioDownloadState.Unverified) {
                        Icons.Default.HelpOutline
                    } else {
                        Icons.Default.Download
                    },
                    contentDescription = null,
                    modifier = Modifier.size(iconSize),
                    tint = if (item.audioDownloadState == TocAudioDownloadState.Complete) {
                        LegadoTheme.colorScheme.secondary
                    } else {
                        LegadoTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

/** Optical alignment: the glyph is centred inside a box of exactly one icon size. */
@Composable
private fun StatusIcon(size: Dp, content: @Composable () -> Unit) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) { content() }
}
