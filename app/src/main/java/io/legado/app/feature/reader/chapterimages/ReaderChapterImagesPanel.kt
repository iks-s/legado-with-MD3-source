package io.legado.app.feature.reader.chapterimages

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.legado.app.R
import kotlinx.collections.immutable.ImmutableList

data class ReaderChapterImageChapter(
    val chapterIndex: Int,
    val title: String,
    val semanticContent: String,
    val images: ImmutableList<ReaderChapterImage>,
)

/** Same-Activity chapter-image browser. Swipe chapters horizontally, scroll images vertically. */
@Composable
fun ReaderChapterImagesPanel(
    chapters: ImmutableList<ReaderChapterImageChapter>,
    currentChapterIndex: Int = 0,
    chapterCount: Int = 0,
    chapterTitle: String = "",
    semanticContent: String = "",
    onDismiss: () -> Unit,
    onOpen: (ReaderChapterImage) -> Unit,
    onLongPress: (ReaderChapterImage, Offset) -> Unit,
    onChapterSelected: (Int) -> Unit = {},
    loadImage: suspend (ReaderChapterImage) -> Bitmap?,
) {
    var viewerIndex by remember { mutableStateOf(-1) }
    val initialPage = chapters.indexOfFirst { it.chapterIndex == currentChapterIndex }
        .takeIf { it >= 0 }
        ?: chapters.indexOfFirst { it.chapterIndex > currentChapterIndex }
            .takeIf { it >= 0 }
        ?: (chapters.lastIndex.coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = initialPage) { chapters.size.coerceAtLeast(1) }
    val selectedChapter = chapters.getOrNull(pagerState.currentPage)
    LaunchedEffect(currentChapterIndex, chapters) {
        val target = chapters.indexOfFirst { it.chapterIndex == currentChapterIndex }
            .takeIf { it >= 0 }
            ?: chapters.indexOfFirst { it.chapterIndex > currentChapterIndex }.takeIf { it >= 0 }
            ?: chapters.lastIndex.coerceAtLeast(0)
        if (target < pagerState.pageCount && pagerState.currentPage != target) pagerState.scrollToPage(target)
    }
    LaunchedEffect(pagerState, chapters) {
        snapshotFlow { pagerState.settledPage }
            .collect { page -> chapters.getOrNull(page)?.let { onChapterSelected(it.chapterIndex) } }
    }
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
                    Text("${selectedChapter?.title?.ifBlank { chapterTitle }?.ifBlank { stringResource(R.string.reader_chapter_images) } ?: stringResource(R.string.reader_chapter_images)} · ${(selectedChapter?.chapterIndex ?: currentChapterIndex) + 1}/$chapterCount", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
                }
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize().weight(1f),
                    userScrollEnabled = chapters.size > 1,
                ) { chapterPage ->
                    val page = chapters.getOrNull(chapterPage)
                    if (page == null || page.images.isEmpty()) {
                    Text(stringResource(R.string.reader_chapter_images_empty), Modifier.padding(24.dp))
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            items(page.images, key = { "${it.chapterIndex}:${it.source}:${it.chapterPosition}" }) { image ->
                        val index = page.images.indexOf(image)
                        val bitmap by produceState<Bitmap?>(null, image, loadImage) { value = loadImage(image) }
                        var position by remember(image) { mutableStateOf(Offset.Zero) }
                        val description = stringResource(R.string.reader_chapter_image_number, index + 1, page.images.size)
                        val excerpt = chapterImageExcerpt(image.semanticContent.ifBlank { page.semanticContent.ifBlank { semanticContent } }, image.chapterPosition)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 180.dp, max = 560.dp)
                                    .onGloballyPositioned { position = it.positionInWindow() }
                                    .combinedClickable(
                                        onClickLabel = stringResource(R.string.show),
                                        onLongClickLabel = stringResource(R.string.menu),
                                        onClick = {
                                             if (image.action?.startsWith("legado-scene-video:") == true) onOpen(image)
                                             else viewerIndex = index
                                         },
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
        if (selectedChapter != null && viewerIndex in selectedChapter.images.indices) {
            ChapterImageZoomDialog(
                images = selectedChapter.images,
                initialPage = viewerIndex,
                loadImage = loadImage,
                onDismiss = { viewerIndex = -1 },
                onLongPress = onLongPress,
            )
        }
    }
}

@Composable
private fun ChapterImageZoomDialog(
    images: ImmutableList<ReaderChapterImage>,
    initialPage: Int,
    loadImage: suspend (ReaderChapterImage) -> Bitmap?,
    onDismiss: () -> Unit,
    onLongPress: (ReaderChapterImage, Offset) -> Unit,
) {
    val pagerState = rememberPagerState(initialPage = initialPage.coerceIn(images.indices)) { images.size }
    val zoomByPage = remember { mutableStateMapOf<Int, Float>() }
    val panByPage = remember { mutableStateMapOf<Int, Offset>() }
    var entered by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { entered = true }
    val enterScale by animateFloatAsState(if (entered) 1f else 0.94f, tween(180), label = "chapter-image-open-scale")
    val enterAlpha by animateFloatAsState(if (entered) 1f else 0f, tween(180), label = "chapter-image-open-alpha")
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).graphicsLayer { scaleX = enterScale; scaleY = enterScale; alpha = enterAlpha }) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = (zoomByPage[pagerState.currentPage] ?: 1f) <= 1.01f,
            ) { page ->
                val image = images[page]
                val bitmap by produceState<Bitmap?>(null, image, loadImage) { value = loadImage(image) }
                val scale = zoomByPage[page] ?: 1f
                val animatedScale by animateFloatAsState(scale, tween(140), label = "chapter-image-zoom")
                val pan = panByPage[page] ?: Offset.Zero
                var imageTopLeft by remember(image) { mutableStateOf(Offset.Zero) }
                val transform = rememberTransformableState { zoomChange, panChange, _ ->
                    val nextScale = ((zoomByPage[page] ?: 1f) * zoomChange).coerceIn(1f, 5f)
                    zoomByPage[page] = nextScale
                    panByPage[page] = if (nextScale <= 1.01f) Offset.Zero else (panByPage[page] ?: Offset.Zero) + panChange
                }
                val excerpt = chapterImageExcerpt(image.semanticContent, image.chapterPosition)
                Box(
                    Modifier.fillMaxSize().transformable(transform)
                        .pointerInput(image) {
                            detectTapGestures(
                                onDoubleTap = {
                                    val old = zoomByPage[page] ?: 1f
                                    zoomByPage[page] = if (old > 1.01f) 1f else 2f
                                    if (old > 1.01f) panByPage[page] = Offset.Zero
                                },
                                onLongPress = { local -> onLongPress(image, imageTopLeft + local) },
                            )
                        },
                ) {
                    bitmap?.takeUnless(Bitmap::isRecycled)?.let { imageBitmap ->
                        Image(
                            bitmap = imageBitmap.asImageBitmap(),
                            contentDescription = image.chapterTitle,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().onGloballyPositioned { imageTopLeft = it.positionInWindow() }
                                .graphicsLayer { scaleX = animatedScale; scaleY = animatedScale; translationX = pan.x; translationY = pan.y },
                        )
                    }
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.68f)).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("${image.chapterTitle} · ${page + 1}/${images.size}", color = Color.White, style = MaterialTheme.typography.titleSmall)
                        if (excerpt.isNotBlank()) Text(excerpt, color = Color.White.copy(alpha = 0.88f), style = MaterialTheme.typography.bodySmall, maxLines = 4)
                        Text(stringResource(R.string.reader_chapter_images_zoom_help), color = Color.White.copy(alpha = 0.64f), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                Text(stringResource(R.string.close), color = Color.White)
            }
        }
    }
}
