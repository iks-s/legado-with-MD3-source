package io.legado.app.feature.reader.chapterimages

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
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

/** Same-Activity overlay. The reader route owns back and all image capabilities. */
@Composable
fun ReaderChapterImagesPanel(
    images: ImmutableList<ReaderChapterImage>,
    onDismiss: () -> Unit,
    onOpen: (ReaderChapterImage) -> Unit,
    onLongPress: (ReaderChapterImage, Offset) -> Unit,
    loadImage: suspend (ReaderChapterImage) -> Bitmap?,
) {
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.fillMaxSize().clickable(onClickLabel = stringResource(R.string.close), onClick = onDismiss))
        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = 840.dp)
                .fillMaxWidth().fillMaxHeight(0.78f),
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
                } else LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(images, key = { _, image -> image.source }) { index, image ->
                        val bitmap by produceState<Bitmap?>(null, image, loadImage) { value = loadImage(image) }
                        var position by remember { mutableStateOf(Offset.Zero) }
                        val description = stringResource(R.string.reader_chapter_image_number, index + 1, images.size)
                        var touchPosition by remember { mutableStateOf(Offset.Zero) }
                        Box(Modifier.fillMaxWidth().heightIn(min = 120.dp)
                            .onGloballyPositioned { position = it.positionInWindow() }
                            .pointerInput(image) {
                                awaitEachGesture {
                                    touchPosition = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position
                                }
                            }
                            .combinedClickable(
                                onClickLabel = stringResource(R.string.show),
                                onLongClickLabel = stringResource(R.string.menu),
                                onClick = { onOpen(image) },
                                onLongClick = { onLongPress(image, position + touchPosition) },
                            )
                            .semantics { contentDescription = description }) {
                            val loaded = bitmap
                            if (loaded != null && !loaded.isRecycled) Image(
                                loaded.asImageBitmap(), description,
                                Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth,
                            ) else Text(description, Modifier.align(Alignment.Center).padding(24.dp))
                        }
                    }
                }
            }
        }
    }
}
