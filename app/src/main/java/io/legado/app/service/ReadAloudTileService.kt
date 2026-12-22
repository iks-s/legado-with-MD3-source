package io.legado.app.service

import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.annotation.RequiresApi
import io.legado.app.data.repository.BookRepository
import io.legado.app.ui.main.MainIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Starts the latest saved reading position directly from Android Quick Settings. */
@RequiresApi(Build.VERSION_CODES.N)
class ReadAloudTileService : TileService(), KoinComponent {
    private val books: BookRepository by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onClick() {
        super.onClick()
        scope.launch {
            val book = runCatching { books.getLastReadBookForReader() }.getOrNull()
            if (book == null || book.bookUrl.isBlank()) {
                Toast.makeText(this@ReadAloudTileService, getString(io.legado.app.R.string.read_aloud_tile_no_recent_book), Toast.LENGTH_LONG).show()
                return@launch
            }
            val intent = MainIntent.createReadBookIntent(
                context = this@ReadAloudTileService,
                bookUrl = book.bookUrl,
                readAloud = true,
                inBookshelf = true,
            ).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(PendingIntent.getActivity(
                    this@ReadAloudTileService,
                    9017,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ))
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
