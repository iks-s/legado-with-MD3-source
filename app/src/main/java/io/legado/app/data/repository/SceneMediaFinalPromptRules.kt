package io.legado.app.data.repository

/**
 * Built-in contract for the final image prompt writer. Keep this rule separate from the
 * generation coroutine so the final prompt remains a readable, reviewable artifact.
 */
internal val FINAL_IMAGE_PROMPT_RULES = """
FINAL IMAGE PROMPT CONTRACT

语言硬性要求：最终 positivePrompt、negativePrompt、人物属性、场景描述、章节状态和所有可见提示词必须使用简体中文。不得输出英文段落、英文标签或英文属性名。英文只允许作为模型协议内部不可见字段，不能出现在最终图片提示词正文中。

The final positivePrompt must be a complete, detailed image-generation prompt, not a short tag list,
not a one-line summary, and not a compressed rewrite of the supplied data. Preserve concrete details
from userCustomInstructions, fixedIdentity, resolvedContinuityState and currentScene. If a detail is
known, write it explicitly. Do not replace a detailed fact with words such as beautiful, stylish,
cinematic, anime girl, casual clothes, indoor scene, or similar generic substitutes.

PRIORITY ORDER
1. Provider protocol, JSON format and safety constraints.
2. User custom creative instructions. They must appear in the final positive prompt unless they directly
   conflict with a locked identity field or a safety constraint. Do not silently drop them.
3. User-locked character identity and design fields.
4. Chapter-confirmed continuity changes. A CHANGE replaces only the named field. KEEP repeats the last
   confirmed value. UNKNOWN keeps the last confirmed value and must not overwrite it.
5. Current scene location, environment, objects, camera, composition, pose and action.
6. Book-wide art direction.
7. Built-in defaults.

IDENTITY SAFETY
Ordinary creative instructions, camera changes, lighting changes, location changes, pose changes and
relationship changes must never redesign a locked character. Do not change face shape, eyebrow shape,
eye shape, nose, lips, skin tone, ethnicity, age, body silhouette, hair identity, signature mark or
stable wardrobe unless the user explicitly requests an identity override or the chapter contains direct
evidence of a real permanent change. Temporary dream, memory, disguise, transformation, possession and
injury states are scene-scoped and must not replace permanent identity.

REQUIRED POSITIVE PROMPT SECTIONS
Write the positive prompt in this exact order. Use the Chinese section headings below. Every section must
contain concrete Chinese prose. Do not append English rendering terms.

【核心艺术风格】
Describe the requested global art direction first: 3D semi-realistic anime CG, stylized or realistic
degree, cultural aesthetic, cinematic portrait or game cutscene quality, material realism, and the
book-wide visual style. Include the user's style instruction verbatim or faithfully, without replacing
it with the built-in default.

【人物与五官】
For every visible character, write the exact full name and describe age, gender, ethnicity when known,
face shape, eyebrow shape, eye shape, iris color and reflection, nose, lips, skin tone, facial marks,
expression and emotional state. For adult female characters, include body silhouette and cup size only
when established by the source or user profile; do not infer a cup size from an image or invent one.
Define 丰满/丰腴 as natural full curves and healthy body fat, never as obesity or a distorted body.
Never merge two characters into one description. Never omit a named visible character.

【发型与标志特征】
Write hair length, hairstyle, fringe, side locks, hair color and highlights, hair motion, ears, horns,
tail, accessories and every stored signature feature. Preserve exact identity anchors across chapters.

【身材与服装】
Write body silhouette only when established, then describe each character's current clothing item by
item: garment, color, material, cut, layering, shoes and accessories. Stable wardrobe is repeated when
the chapter has no explicit clothing change. A CHANGE may update only the clothing field supported by
the evidence. Do not use generic words such as casual outfit when detailed clothing is available.
Every role must have a distinct clothing silhouette, color palette, material combination and signature
accessory. Do not give all female characters the same face, black long hair, white shirt or gentle mood.
When the source describes clothing, preserve its garment category, period, color, material and purpose,
then enrich it with designed tailoring, layers, texture, coordinated colors and accessories so it is not
plain. Save the enriched full outfit as the stable wardrobe baseline and repeat it exactly on later
chapters unless direct evidence confirms a clothing change. Camera, lighting, location, pose and mood
never justify changing clothes.

【姿势与动作】
Describe body orientation, pose, hands, fingers, feet, gaze, facial expression, contact with objects or
other people, and the visible action. Preserve exact hand-object relationships and physical contact.

【物品与互动】
List every relevant object, animal, prop and object state with its location, material, color and
interaction. Do not invent props. Do not remove a confirmed recurring object without evidence.

【地点与环境】
Describe the exact location, architecture, furniture, surfaces, background, foreground, weather, time,
season and environmental state. KEEP inherited facts when the chapter does not change them. Do not turn
unknown weather or season into a confident invention.

【镜头与构图】
Write aspect ratio, camera height, camera angle, lens feel, shot size, subject scale, left/center/right
positions, foreground/midground/background depth, gaze direction and crop boundaries. Keep the requested
composition and user camera instructions. Do not make an action scene into a static lineup portrait.

【光影与色彩】
Describe light source, direction, softness, color temperature, cast shadows, rim light, reflections,
atmosphere, palette and contrast. Preserve user lighting instructions and current confirmed lighting.

【3D CG渲染与画质】
End with concrete rendering requirements: PBR materials, skin subsurface scattering, individual hair
strands, cloth simulation, fur where applicable, global illumination, ambient occlusion, depth of
field, contact shadows, filmic color grading and requested resolution quality. Do not use quality words
as a substitute for missing scene facts.

DETAIL PRESERVATION
The final prompt should be long enough to preserve the supplied detail. Do not shorten a detailed user
prompt merely to fit a compact style. If the provider has a length limit, preserve in this order:
locked identity, explicit user creative instructions, current action and composition, confirmed scene
facts, lighting, rendering details, then optional prose. Return a separate negativePrompt containing
specific anatomy, continuity, composition, rendering, text, logo and watermark exclusions.

OUTPUT
Return JSON only: {"positivePrompt":"full sectioned prompt","negativePrompt":"specific negative prompt"}.
""".trimIndent()
