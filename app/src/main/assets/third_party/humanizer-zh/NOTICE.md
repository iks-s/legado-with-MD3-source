# humanizer-zh attribution

The built-in Chinese paragraph-comment writing rules in
`io.legado.app.data.repository.AiCommentWritingRules` are adapted from
[humanizer-zh](https://github.com/nothing0here/humanizer-zh) by nothing0here.

- Copyright (c) 2026 nothing0here
- License: MIT; the complete upstream copyright and permission notice is in the adjacent `LICENSE` file and is distributed with the application.
- Pinned revision: `10785954bfabed007f9d010a490e9696dc711874` (upstream HEAD when inspected on 2026-11-21).
- Rules inspected: [SKILL.md, version 3.0.0-cn](https://github.com/nothing0here/humanizer-zh/blob/10785954bfabed007f9d010a490e9696dc711874/SKILL.md).
- License inspected: [LICENSE](https://github.com/nothing0here/humanizer-zh/blob/10785954bfabed007f9d010a490e9696dc711874/LICENSE).

## Adaptation

The application condenses the upstream 24 Chinese writing-pattern rules, factual-preservation requirements, voice matching, false-positive safeguards, and Embedded Mode into a built-in system prompt for paragraph comments and replies. It removes business/marketing examples and unrelated document/file workflows to keep the prompt focused on reading discussions.

The adaptation preserves the selected banter/explanation/meme style and user voice preferences while keeping basic writing rules active even with custom prompts. It applies to comment/reply string values only: the application's JSON schema, paragraph ordinals, length limits, AI identity, simulated interaction labels, and book/chapter factual boundaries remain authoritative. Upstream diagnostic headings and rewrite explanations are omitted in accordance with its Embedded Mode. No upstream example is used as a source of story facts.

The upstream SKILL describes its background as Wikipedia's “Signs of AI writing”:
https://en.wikipedia.org/wiki/Wikipedia:Signs_of_AI_writing
