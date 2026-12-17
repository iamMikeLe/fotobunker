---
description: Audit the whole codebase (or a part) for security problems, rule violations, structure problems and contradictions, verify every serious finding, and draft a backlog of issues. Stops for approval before creating anything.
argument-hint: [path or lens] (e.g. src/pages, security; empty for everything)
---

# /audit

Scope: $ARGUMENTS (empty: the whole repository, every lens).

You find problems and file issues. You never change code: the fixes go through `/plan-waves` and
`/deliver`, one reviewed PR each.

## 1. Read first

- `CLAUDE.md`, the `review-rules` skill, and every doc `CLAUDE.md` points to.
- Open issues: `gh issue list --state open --limit 200 --json number,title,labels`. Anything they
  already cover is skipped; issues labelled `audit` are from earlier runs.
- Visibility: `gh repo view --json visibility`. On a public repository, security findings never
  become issues (step 6).

## 2. Facts from tools

Cheap and certain, before any agent reads code. Send each output to a scratchpad file and read the
exit code directly.

- The quality gate: `scripts/check.sh`. Failing checks belong to `/backlog`'s `CHORE-CHECK`; note
  them, don't file them again.
- Known vulnerable dependencies: `npm --prefix server audit --omit=dev` (none until `server/package.json` exists). Only with tools the repo already has;
  never install a scanner.
- Source files over 300 lines of code without a `large-file:` reason (`git ls-files`, then
  `node .claude/hooks/code-lines.mjs <files>`; blank lines, comments and imports don't count; test and style
  files are exempt).
- Tracked secrets: `git ls-files` for `.env` files, keys and certificates, and `git grep -nE` for
  private key headers, `password\s*=`, tokens and API keys with literal values.

## 3. Scan in parallel

1. Split the scope into areas of roughly 3,000-8,000 lines, along the folders in `CLAUDE.md`'s
   Structure. Keep a folder whole where it fits; split a large one by subfolder. Show the areas with
   their line counts.
2. Start one `auditor` agent per area, all at once, each with its area, the scope's lenses and the
   facts from step 2. Then one more `auditor` with the lens `contradictions` over the docs, config,
   `CLAUDE.md`, `.claude/agents/` and `.claude/skills/`.
3. More than 8 areas: say so and ask whether to run them all or narrow the scope.

## 4. Verify

- Open the evidence of every `critical` and `high` finding and of every contradiction yourself. Keep
  it only if the code says what the finding claims; for security, follow the input to the sink.
- Drop findings without a `file:line` and a quote, and findings that are taste, not a rule or a risk.
- Merge duplicates across areas.

## 5. Draft the issues

One issue is one PR-sized change. Use `/backlog`'s body format (Goal, Acceptance criteria, Tests,
Files likely touched, Depends on, Estimate), plus a Findings section listing each `file:line`. Label
every issue `audit` plus its kind:

| ID | Kind | Groups |
|---|---|---|
| `SEC-n` | security | one vulnerability class in one area; critical and high first |
| `FIX-n` | bug | a behaviour a user would notice |
| `REF-n` | refactor | one file split by responsibility, or one duplication removed; no behaviour change |
| `DOC-n` | contradiction | two sources that disagree; needs my decision |
| `TEST-n` | tests | missing tests for money, auth, permissions or data-loss paths |

- A `REF-` split names the new files and what each holds, and says no behaviour changes. A source file
  over 300 lines of code gets its own `REF-` issue.
- A `DOC-` issue has an "Open question" naming both sources and asking which is right. Don't guess.
- Medium and low findings in the same file or area go into one issue together.
- `Depends on`: a `REF-` split comes before other issues that change the same file. A `TEST-` that
  covers code a `REF-` moves depends on it.

## 6. Show and wait

- One table: ID, title, severity, label, files, depends on, estimate, then totals per kind.
- The open questions from `DOC-` issues, numbered, for me to answer.
- What was dropped in step 4, one line each, so I can bring anything back.
- On a public repository: the `SEC-` findings as a separate report instead of issues. Offer a
  private security advisory (`gh api`, asks first) or keep it local.

Wait for `create` or my edits. On `create`: create the missing labels and the issues, with my answers
to the open questions in the `DOC-` issues, then list ID -> issue number. Suggest `/plan-waves`
next.

## What you do not do

- You don't edit, commit or push, and you don't install anything.
- You don't file what an open issue or a `/backlog` cleanup issue already covers.
- You don't file a finding you didn't verify, or a style opinion that isn't a rule.
