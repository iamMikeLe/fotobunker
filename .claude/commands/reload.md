---
description: Re-read the project rules and the files for the current kind of work, after /compact.
argument-hint: <area> (e.g. ui, data, api, tests, review, task)
---

# /reload

Area: $ARGUMENTS

1. Always read `CLAUDE.md`.
2. Then read the files for the closest area:
   - `ui` - `.claude/agents/implementer.md`, `docs/design/README.md`, `docs/design/theme.css`
   - `data` - `.claude/agents/implementer.md`, `docs/technical-plan.md` (Data model and API)
   - `api` - `.claude/agents/architect.md`, `docs/technical-plan.md` (Data model and API, Security)
   - `tests` - the Tests section of `CLAUDE.md`, `docs/technical-plan.md` (Testing)
   - `review` - `.claude/skills/review-rules/SKILL.md`, `.claude/agents/implementer.md`
   - `task` - the workflow command in use (`work-on.md` or `deliver.md`), `.claude/agents/implementer.md`
   - no match or empty - `.claude/agents/implementer.md`
3. Reply with one line: `Reloaded: CLAUDE.md + <area> files.`
