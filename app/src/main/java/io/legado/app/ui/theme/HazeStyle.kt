package io.legado.app.ui.theme

import androidx.compose.animation.core.EaseIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.toIntSize
import androidx.compose.ui.util.lerp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import io.legado.app.ui.theme.hazeStyle.HazeLegado
import io.legado.app.ui.widget.components.GlassDefaults

/** Scaffold-owned pre-31 fallback; identity prevents affecting independent Haze inputs. */
internal val LocalScrimOnlyHazeState = staticCompositionLocalOf<HazeState?> { null }

/**
 * 自动感知全局配置的 HazeEffect
 */
@Composable
fun Modifier.responsiveHazeEffect(
    state: HazeState
): Modifier {
    val themeSettings = LocalAppUiConfiguration.current.theme
    val enableBlur = themeSettings.enableBlur
    val enableProgressiveBlur = themeSettings.enableProgressiveBlur
    if (!enableBlur || LegadoTheme.composeEngine != ComposeEngine.Material) return this
    val containerColor = GlassDefaults.secondaryColorOr { MaterialTheme.colorScheme.surface }

    if (LocalScrimOnlyHazeState.current === state) {
        return fallbackHazeScrim(
            tint = containerColor.copy(alpha = themeSettings.topBarBlurAlpha / 100f),
            blurRadius = themeSettings.topBarBlurRadius,
            progressive = enableProgressiveBlur
        )
    }

    val style = HazeLegado.custom(
        containerColor = containerColor,
        blurRadius = themeSettings.topBarBlurRadius,
        blurAlpha = themeSettings.topBarBlurAlpha
    )

    return this.hazeBlur(
        input = HazeInput.Sources(state),
        style = style.then {
            progressive(
                if (enableProgressiveBlur) {
                    HazeProgressive.verticalGradient(
                        startIntensity = 1f,
                        endIntensity = 0f
                    )
                } else {
                    null
                }
            )
        }
    )
}

@Composable
fun Modifier.responsiveHazeEffectFixedStyle(
    state: HazeState
): Modifier {
    val enableBlur = LocalAppUiConfiguration.current.theme.enableBlur
    if (!enableBlur || LegadoTheme.composeEngine != ComposeEngine.Material) return this
    val containerColor = GlassDefaults.secondaryColorOr { MaterialTheme.colorScheme.surface }

    // ultraThinPlus has a fully transparent fallback tint on pre-Android 12.
    if (LocalScrimOnlyHazeState.current === state) return this

    val style = HazeLegado.ultraThinPlus(containerColor = containerColor)

    return this.hazeBlur(
        input = HazeInput.Sources(state),
        style = style.then {
            progressive(
                HazeProgressive.verticalGradient(
                    startIntensity = 1f,
                    endIntensity = 0f
                )
            )
        }
    )
}

/**
 * 仅判断 enableBlur 的简单 HazeEffect
 */
@Composable
fun Modifier.regularHazeEffect(state: HazeState): Modifier {
    val enableBlur = LocalAppUiConfiguration.current.theme.enableBlur
    if (!enableBlur || LegadoTheme.composeEngine != ComposeEngine.Material) return this
    val containerColor = GlassDefaults.secondaryColorOr { MaterialTheme.colorScheme.surface }

    if (LocalScrimOnlyHazeState.current === state) {
        val blurAlpha = LocalAppUiConfiguration.current.theme.topBarBlurAlpha / 100f
        val tintAlpha = if (containerColor.luminance() >= 0.5) {
            blurAlpha * 0.35f / 0.73f
        } else {
            blurAlpha * 0.55f / 0.8f
        }
        return fallbackHazeScrim(containerColor.copy(alpha = tintAlpha), blurRadius = 24)
    }

    return this.hazeBlur(
        input = HazeInput.Sources(state),
        style = HazeLegado.ultraThin(containerColor = containerColor)
    )
}

/** Haze 2.0.1's pre-31 tint fallback, without recording the page as an input layer. */
@Composable
private fun Modifier.fallbackHazeScrim(
    tint: Color,
    blurRadius: Int,
    progressive: Boolean = false
): Modifier {
    // Copy the tint before boosting: Color.copy quantizes alpha in its color space.
    val color = tint.copy(alpha = (tint.alpha * (1 + blurRadius / 72f)).coerceAtMost(1f))
    if (color.alpha == 0f) return this
    if (!progressive) return drawWithCache { onDrawBehind { drawRect(color) } }

    // Only the scrim is offscreen. Titles/icons and the page never enter this recording.
    val layer = rememberGraphicsLayer()
    return drawWithCache {
        val mask = Brush.verticalGradient(
            colors = List(20) { i ->
                Color.Magenta.copy(alpha = lerp(1f, 0f, EaseIn.transform(i / 19f)))
            }
        )
        layer.compositingStrategy = CompositingStrategy.Offscreen
        layer.record(size = size.toIntSize()) {
            drawRect(color)
            drawRect(mask, blendMode = BlendMode.DstIn)
        }
        onDrawBehind { drawLayer(layer) }
    }
}
