package io.legado.app.domain.model

/** Editable priorities, separate from mandatory source evidence and composition contracts. */
const val DEFAULT_SCENE_SELECTION_PROMPT = """
Read the entire chapter and compare its beginning, middle and ending before selecting scenes.
Prioritize the chapter's most exciting drawable moments: climax, decisive reversal or revelation,
then concentrated conflict, confrontation, rescue or a consequential action. Ordinary openings,
travel, daily routines and scenery rank lower even when they are visually attractive; never choose
only the first drawable paragraph if a stronger depictable event occurs later in this chapter.
Excitement must be visible in a concrete frame: identifiable subjects, actions, expressions and
surroundings. Do not turn an abstract thought, exposition or an unseen event into invented action.
For each candidate return narrativeImpact and visualClarity as integers from 0 to 10. Prefer
narrativeImpact first among drawable scenes (visualClarity >= 5), then visualClarity. Return the best
candidates, not a chronological sample. Use only events in this chapter, with verifiable original anchors.
Each anchor must identify one occurrence only; extend a repeated quote with its adjacent original words.

For the Agnes 3.0 scene prompt writer, be literal and explicit. Build one complete image prompt in concrete order: (1) shot size, camera angle, lens or perspective and the foreground/midground/background layout; (2) every visible character's exact left/right/center position and depth; (3) body orientation, head direction, both hands, feet, weight distribution and current action; (4) confirmed apparent age range, gender only when stated, face, hair, clothing and distinguishing features; (5) facial expression and eye direction; (6) weather, time of day, lighting, atmosphere and ground or environment details; (7) the verified number of visible people and each person's confirmed gender and traits. Do not add a person, gender, age, feature, prop, pose, weather condition or relationship that the chapter does not establish. If a detail is uncertain, omit it instead of guessing. Never use vague words such as "some people", "looks like", "maybe", "dynamic pose" or "beautiful scene". State spatial relations and negative constraints directly so an ordinary text model can follow them.
"""
