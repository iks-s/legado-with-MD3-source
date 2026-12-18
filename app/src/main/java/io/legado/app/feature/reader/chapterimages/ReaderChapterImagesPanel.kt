package io.legado.app.feature.reader.chapterimages

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.legado.app.R
import kotlinx.collections.immutable.ImmutableList

/** Same-Activity chapter-image browser. Pager swipes across cached previous/current/next chapters. */
@Composable
fun ReaderChapterImagesPanel(
    images: ImmutableList<ReaderChapterImage>,
    chapterTitle: String = "",
    semanticContent: String = "",
    onDismiss: () -> Unit,
    onOpen: (ReaderChapterImage) -> Unit,
    onLongPress: (ReaderChapterImage, Offset) -> Unit,
    loadImage: suspend (ReaderChapterImage) -> Bitmap?,
) {
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.fillMaxSize().clickable(onClickLabel = stringResource(R.string.close), onClick = onDismiss))
        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = 840.dp)
                .fillMaxWidth().fillMaxSize(fraction = 0.78f),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            tonalElevation = 6.dp,
        ) {
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.reader_chapter_images), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
                }
                if (images.isEmpty()) {
                    Text(stringResource(R.string.reader_chapter_images_empty), Modifier.padding(24.dp))
                } else {
                    val pagerState = rememberPagerState(pageCount = { images.size })
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        pageSpacing = 12.dp,
                    ) { index ->
                        val image = images[index]
                        val bitmap by produceState<Bitmap?>(null, image, loadImage) { value = loadImage(image) }
                        var position = Offset.Zero
                        val description = stringResource(R.string.reader_chapter_image_number, index + 1, images.size)
                        val excerpt = chapterImageExcerpt(image.semanticContent.ifBlank { semanticContent }, image.chapterPosition)
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .onGloballyPositioned { position = it.positionInWindow() }
                                    .pointerInput(image) { }
                                    .combinedClickable(
                                        onClickLabel = stringResource(R.string.show),
                                        onLongClickLabel = stringResource(R.string.menu),
                                        onClick = { onOpen(image) },
                                        onLongClick = { onLongPress(image, position) },
                                    )
                                    .semantics { contentDescription = description },
                                contentAlignment = Alignment.Center,
                            ) {
                                val loaded = bitmap
                                if (loaded != null && !loaded.isRecycled) {
                                    Image(loaded.asImageBitmap(), description, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                                } else {
                                    Text(description, Modifier.padding(24.dp))
                                }
                            }
                            if (image.chapterTitle.isNotBlank()) {
                                Text(image.chapterTitle, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                            }
                            if (excerpt.isNotBlank()) {
                                Text(excerpt, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, maxLines = 4)
                            }
                        }
                    }
                }
            }
        }
    }
}
