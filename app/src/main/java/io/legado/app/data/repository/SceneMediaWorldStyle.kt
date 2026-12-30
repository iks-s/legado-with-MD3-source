package io.legado.app.data.repository

import kotlinx.serialization.Serializable

internal const val MAX_SCENE_WORLD_STYLE_CHARS = 1600

/**
 * One art-direction record per book ("world book"): generated once from the book's own metadata
 * and a chapter excerpt, then reused by every illustration so the whole book keeps one look.
 */
@Serializable
internal data class SceneMediaWorldStyle(
    val bookUrl: String = "",
    val genre: String = "",
    /** Optional supplemental book lore; kept separate from the visual art-direction field. */
    val worldPrompt: String = "",
    /** Concise Chinese art direction shared by every illustration of this book. */
    val visualStyle: String = "",
    /** One Chinese sentence so the reader can recognise the style at a glance. */
    val summary: String = "",
    val generatedAt: Long = 0L,
    val edited: Boolean = false,
)

@Serializable
internal data class WorldStyleResponse(
    val genre: String = "",
    val visualStyle: String = "",
    val summary: String = "",
)

/**
 * Fixed instructions for the one-off, book-level style bible.
 *
 * Genre hints are generic so the model derives its own wording instead of keying off the book.
 * Content restrictions are intentionally not repeated here: the editable content limits in the
 * illustration settings are the single place that governs what may be depicted.
 */
internal const val WORLD_STYLE_RULES = """
You are the art director for one book. Read the supplied metadata and chapter excerpt, then define a
single reusable visual bible that will be prepended to every illustration prompt of this book.

Derive a generic art direction from the book's genre. Reference hints (adapt, do not copy blindly):
- Historical / epic / court: dynastic grandeur, court authority, war formations, armour and banners,
  monumental architecture, muted earth and bronze palette, authoritative wide compositions.
- Youth / campus: delicate youthful detail, clean daylight, uniforms and classrooms, fresh natural
  colours, tender close-ups and small gestures.
- Horror / weird / suspense: oppressive darkness, wrong proportions, decay and fog, desaturated sickly
  palette, dread carried by negative space and off-frame hints.
- Mature romance: sensual atmosphere conveyed through light, breath, closeness and fabric only.
- Cultivation / fantasy / sci-fi: coherent world-building materials, energy effects, scale contrast.

Return JSON only:
{"genre":"short Chinese label","visualStyle":"80-160 Chinese characters describing the book's visual medium,
palette, lighting, camera language and recurring production design; avoid generic quality slogans and repeated
rendering tags","summary":"one Chinese sentence for the reader"}
Stay inside the supplied excerpt; do not spoil later plot.
"""
