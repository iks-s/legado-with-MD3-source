package io.legado.app.feature.illustration

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModelStore
import io.legado.app.data.repository.AiProfileRepository
import io.legado.app.data.repository.BookKnowledgeRepository
import io.legado.app.data.repository.BookRepository
import io.legado.app.data.repository.SceneMediaRepository
import io.legado.app.data.repository.SceneMediaSettingsRepository
import io.legado.app.domain.gateway.*
import io.legado.app.domain.model.*
import io.legado.app.help.config.AppConfigStore
import io.legado.app.model.SceneMediaCoordinator
import io.legado.app.support.InMemoryAppDatabaseFixture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import splitties.init.injectAsAppCtx

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class SceneMediaImageSizeSettingsTest {
    @Test
    fun `real view model saves normalized size and preserves unrelated preferences on recreation`() = runTest {
        withViewModel { vm, settings, context ->
            val original = settings.settings.value
            vm.onIntent(SceneMediaIntent.ImageSize(" 1536 × 1024 "))
            val expected = original.copy(imageSize = "1536x1024")
            assertEquals(expected, settings.settings.value)
            assertEquals(expected, SceneMediaSettingsRepository(context).settings.value)
            val raw = context.getSharedPreferences("scene_media", Context.MODE_PRIVATE).getString("settings", null)!!
            assertEquals(expected, Json.decodeFromString<SceneMediaSettings>(raw))
            // taskRecords runs on real IO: wait for the real combine emission, not its default UiState.
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                withTimeout(5_000) {
                    while (vm.uiState.value.settings != expected) delay(10)
                }
            }
            assertEquals(expected, vm.uiState.value.settings)
            vm.onIntent(SceneMediaIntent.ImageSize(""))
            assertEquals(original, SceneMediaSettingsRepository(context).settings.value)
            val cleared = context.getSharedPreferences("scene_media", Context.MODE_PRIVATE).getString("settings", null)!!
            assertFalse(Json.parseToJsonElement(cleared).jsonObject.containsKey("imageSize"))
            assertEquals(Json.encodeToString(SceneMediaSettings.serializer(), original), cleared)
        }
    }

    @Test
    fun `image ratio and optional seed can be changed and cleared`() = runTest {
        withViewModel { vm, settings, _ ->
            vm.onIntent(SceneMediaIntent.ImageAspectRatio("4:3"))
            assertEquals("4:3", settings.settings.value.imageAspectRatio)
            vm.onIntent(SceneMediaIntent.ImageSeed(77L))
            assertEquals(77L, settings.settings.value.imageSeed)
            vm.onIntent(SceneMediaIntent.ImageSeed(null))
            assertNull(settings.settings.value.imageSeed)
            vm.onIntent(SceneMediaIntent.ImageAspectRatio(""))
            assertEquals("", settings.settings.value.imageAspectRatio)
            vm.onIntent(SceneMediaIntent.ImageAspectRatio("unsupported"))
            assertEquals("", settings.settings.value.imageAspectRatio)
        }
    }

    @Test
    fun `legacy empty default is a no-op and invalid persisted dimensions remain visible`() = runTest {
        withViewModel { vm, settings, context ->
            val preferences = context.getSharedPreferences("scene_media", Context.MODE_PRIVATE)
            val legacy = preferences.getString("settings", null)
            vm.onIntent(SceneMediaIntent.ImageSize("  "))
            assertEquals(legacy, preferences.getString("settings", null))
            assertEquals("", settings.settings.value.imageSize)
            val invalid = settings.settings.value.copy(imageSize = "0x99999999999999999999")
            preferences.edit().putString("settings", Json.encodeToString(SceneMediaSettings.serializer(), invalid)).commit()
            assertEquals(invalid, SceneMediaSettingsRepository(context).settings.value)
        }
    }

    @Test
    fun `selection intent persists custom and empty priorities without losing other settings`() = runTest {
        withViewModel { vm, settings, context ->
            val original = settings.settings.value
            for (value in listOf(" Prefer a quiet visible interaction ", "")) {
                vm.onIntent(SceneMediaIntent.SceneSelectionPrompt(value))
                val expected = original.copy(sceneSelectionPrompt = value.trim())
                assertEquals(expected, settings.settings.value)
                assertEquals(expected, SceneMediaSettingsRepository(context).settings.value)
            }
            vm.onIntent(SceneMediaIntent.SceneSelectionPrompt(DEFAULT_SCENE_SELECTION_PROMPT))
            assertEquals(original, SceneMediaSettingsRepository(context).settings.value)
        }
    }

    private suspend fun TestScope.withViewModel(
        block: suspend (SceneMediaViewModel, SceneMediaSettingsRepository, Context) -> Unit,
    ) {
        val context = RuntimeEnvironment.getApplication().also { it.injectAsAppCtx(); AppConfigStore.init(it) }
        val initial = SceneMediaSettings(style = "keep style", negativePrompt = "keep exclusions", imageSeed = 42,
            bookSettings = mapOf("book" to SceneMediaBookSettings(style = "book style")))
        context.getSharedPreferences("scene_media", Context.MODE_PRIVATE).edit()
            .putString("settings", Json.encodeToString(SceneMediaSettings.serializer(), initial)).commit()
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            InMemoryAppDatabaseFixture(context).use { fixture ->
                val db = fixture.database
                val settings = SceneMediaSettingsRepository(context)
                val profiles = AiProfileRepository(db.aiProfileDao)
                val text = object : AiTextGateway {
                    override suspend fun generate(request: AiGenerateRequest): Result<AiGenerateResponse> = error("No paid text calls in settings tests")
                    override fun generateStream(request: AiGenerateRequest): Flow<AiStreamEvent> = error("No streaming in settings tests")
                    override suspend fun fetchModels(provider: AiProviderConfig): Result<List<AiAvailableModel>> = error("No model fetch in settings tests")
                }
                val images = object : AiImageGateway {
                    override suspend fun generate(request: AiImageRequest): AiImageResult = error("No paid image calls in settings tests")
                }
                val videos = object : AiVideoGateway {
                    override suspend fun generate(request: AiVideoRequest): AiVideoResult = error("No paid video calls in settings tests")
                }
                val repository = SceneMediaRepository(context, settings, BookRepository(db.bookDao, db.bookChapterDao, db),
                    BookKnowledgeRepository(db.bookKnowledgeDao), profiles, text, images, videos)
                val vm = SceneMediaViewModel(settings, SceneMediaCoordinator(settings, repository, context), profiles, text, repository)
                store.put("settings", vm)
                try { block(vm, settings, context) } finally {
                    store.clear()
                    testScheduler.runCurrent()
                }
            }
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }
}
