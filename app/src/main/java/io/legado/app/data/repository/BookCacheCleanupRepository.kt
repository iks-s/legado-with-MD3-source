package io.legado.app.data.repository

import io.legado.app.data.dao.BookDao
import io.legado.app.data.dao.AiArtifactDao
import io.legado.app.domain.gateway.BookCacheCleanupGateway
import io.legado.app.help.book.BookHelp
import io.legado.app.help.readaloud.cast.BgmSceneStore
import io.legado.app.help.readaloud.playback.ReadAloudAudioStore

class BookCacheCleanupRepository(
    private val bookDao: BookDao,
    private val aiArtifactDao: AiArtifactDao,
    private val sceneMediaRepository: SceneMediaRepository,
) : BookCacheCleanupGateway {

    override fun clearAll() {
        BookHelp.clearCache()
    }

    override suspend fun clear(bookUrl: String): Boolean {
        val book = bookDao.getBook(bookUrl) ?: return false
        BookHelp.clearCache(book)
        sceneMediaRepository.clearBook(bookUrl)
        aiArtifactDao.deleteAllBookArtifacts(bookUrl)
        BgmSceneStore.deleteForBook(bookUrl)
        ReadAloudAudioStore.deleteBook(bookUrl)
        return true
    }
}
