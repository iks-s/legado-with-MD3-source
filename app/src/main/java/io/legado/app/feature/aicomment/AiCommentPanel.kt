package io.legado.app.feature.aicomment

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import io.legado.app.ui.theme.LegadoTheme

/**
 * An in-window panel: only its lower half takes hit testing, so the reader above stays usable.
 *
 * A tap on that free upper area behaves like tapping outside a floating window: the panel
 * dismisses, and because the observer never consumes the event the reader still receives it and
 * turns the page. Dragging the grab handle down collapses the panel the same way; the handle is
 * a dedicated strip so it never competes with vertical scrolling of the comment list.
 * The host owns back.
 */
@Composable
internal fun AiCommentPanel(
    fullScreen: Boolean = false,
    onDismissOutside: () -> Unit = {},
    onSwipeDown: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Surface(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(if (fullScreen) 1f else 0.5f).align(Alignment.BottomCenter)
                .pointerInput(Unit) {
                    // Join hit testing even in blank areas so the lower reader sibling cannot
                    // receive those gestures. Do not consume events belonging to child controls.
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent()
                    }
                },
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            color = LegadoTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            shadowElevation = 8.dp,
        ) {
            Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxWidth().height(28.dp).pointerInput(onSwipeDown) {
                        var dragged = 0f
                        detectVerticalDragGestures(
                            onDragStart = { dragged = 0f },
                            onDragEnd = {
                                if (dragged > SWIPE_DISMISS_PX) onSwipeDown()
                                dragged = 0f
                            },
                            onDragCancel = { dragged = 0f },
                        ) { _, dragAmount ->
                            if (dragAmount > 0) dragged += dragAmount
                        }
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.width(40.dp).height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(LegadoTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
                    )
                }
                Box(Modifier.fillMaxWidth().weight(1f)) { content() }
            }
        }
        if (!fullScreen) Box(
            Modifier.fillMaxWidth().fillMaxHeight(0.5f).align(Alignment.TopCenter)
                .pointerInput(onDismissOutside) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.any { it.changedToDown() }) onDismissOutside()
                        }
                    }
                },
        )
    }
}

/** Roughly a thumb-flick: below this the gesture reads as an accidental nudge, not a dismissal. */
private const val SWIPE_DISMISS_PX = 120f
