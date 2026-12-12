package io.legado.app.feature.illustration

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.legado.app.R
import io.legado.app.domain.model.SceneMediaSettings
import kotlinx.collections.immutable.persistentListOf
import io.legado.app.ui.theme.LocalLegadoColorScheme
import io.legado.app.ui.theme.LocalLegadoTypography
import io.legado.app.ui.theme.toLegadoColorScheme
import io.legado.app.ui.theme.toLegadoTypography
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import splitties.init.injectAsAppCtx

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w400dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SceneMediaImageSizeContentTest {
    @get:Rule val compose = createComposeRule()
    private val state = mutableStateOf(
        SceneMediaUiState(
            settings = SceneMediaSettings(modelId = "image-profile", imageSize = "1024x1024"),
            models = persistentListOf(SceneMediaModelOption("image-profile", "Test provider / Test image model", text = false, image = true, video = false)),
        ),
    )
    private val intents = mutableListOf<SceneMediaIntent>()

    @Before
    fun setup() {
        RuntimeEnvironment.getApplication().injectAsAppCtx()
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalLegadoTypography provides MaterialTheme.typography.toLegadoTypography(),
                    LocalLegadoColorScheme provides MaterialTheme.colorScheme.toLegadoColorScheme(),
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        SceneMediaSettingsContent(state.value) { intent ->
                            intents += intent
                            if (intent is SceneMediaIntent.SceneSelectionPrompt) {
                                state.value = state.value.copy(settings = state.value.settings.copy(sceneSelectionPrompt = intent.value))
                            }
                            if (intent is SceneMediaIntent.ImageSize) {
                                state.value = state.value.copy(settings = state.value.settings.copy(imageSize = intent.value))
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `only confirmation submits size and next opening shows saved value`() {
        title().performScrollTo().performClick()
        field().performTextReplacement("1536X1024")
        compose.runOnIdle { assertEquals(emptyList<SceneMediaIntent>(), intents) }
        compose.onNodeWithText(string(R.string.confirm)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(SceneMediaIntent.ImageSize("1536X1024")), intents) }
        field().assertDoesNotExist()
        title().performScrollTo().performClick()
        field().assertTextContains("1536X1024")
    }

    @Test
    fun `collapsing title abandons draft and default clears only draft until confirmed`() {
        title().performScrollTo().performClick()
        field().performTextReplacement("discard me")
        title().performScrollTo().performClick()
        field().assertDoesNotExist()
        title().performScrollTo().performClick()
        field().assertTextContains("1024x1024")
        compose.onNodeWithText(string(R.string.text_default)).performScrollTo().performClick()
        field().assertTextContains("")
        compose.runOnIdle {
            assertEquals(emptyList<SceneMediaIntent>(), intents)
            assertEquals("1024x1024", state.value.settings.imageSize)
        }
        title().performScrollTo().performClick()
        title().performScrollTo().performClick()
        field().assertTextContains("1024x1024")
        compose.onNodeWithText(string(R.string.text_default)).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.confirm)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(SceneMediaIntent.ImageSize("")), intents) }
    }

    @Test
    fun `configured image model is visible and can run explicit image test`() {
        compose.onNodeWithText(string(R.string.scene_media_model)).performScrollTo().assertExists()
        compose.onNodeWithText("Test provider / Test image model").performScrollTo().assertExists()
        compose.onNodeWithText(string(R.string.scene_media_test_image)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(SceneMediaIntent.TestImage), intents) }
    }

    @Test
    fun `selection priorities save original edited text and can be explicitly cleared`() {
        val label = string(R.string.scene_media_selection_prompt)
        val open = RuntimeEnvironment.getApplication().getString(R.string.scene_media_prompt_field_show, label)
        compose.onNodeWithText(open).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.scene_media_edit_prompt_original)).performScrollTo().performClick()
        field().performTextReplacement("Prefer visible quiet moments")
        compose.runOnIdle { assertEquals(emptyList<SceneMediaIntent>(), intents) }
        compose.onNodeWithText(string(R.string.save)).performClick()
        compose.runOnIdle {
            assertEquals(listOf(SceneMediaIntent.SceneSelectionPrompt("Prefer visible quiet moments")), intents)
        }
        compose.onNodeWithText(string(R.string.scene_media_edit_prompt_original)).performScrollTo().performClick()
        field().assertTextContains("Prefer visible quiet moments")
        compose.onNodeWithText(string(R.string.scene_media_clear_prompt)).performClick()
        compose.onNodeWithText(string(R.string.save)).performClick()
        compose.runOnIdle { assertEquals(SceneMediaIntent.SceneSelectionPrompt(""), intents.last()) }
    }

    private fun title() = compose.onNodeWithText(string(R.string.scene_media_image_size))
    private fun field() = compose.onNode(hasSetTextAction())
    private fun string(id: Int) = RuntimeEnvironment.getApplication().getString(id)
}
