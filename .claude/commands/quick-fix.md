---
description: Small, local change (1-3 files, nothing structural) - one implementer in a worktree, a diff review by this session, a commit checkpoint. Lighter than /work-on; it suggests /work-on when the change turns out bigger.
argument-hint: <TASK-ID or short description>
---

# /quick-fix

Task: $ARGUMENTS

Nothing is committed, pushed or posted until I reply with the exact word each checkpoint asks for.

## 1. Fit check and plan

Read the task (for an ID: `gh issue list --state all --search "<ID> in:title"` to find the issue number, then `gh issue view <number> --comments`) and only the code
it points at. Then show, in at most 5 lines: the change, the files, the test.

Stop and suggest `/work-on` instead if any of these holds: more than 3 files, a change that spans two of the
layers in `CLAUDE.md`'s build order (database, schema and route, `openapi/api.yaml`, Android), any database migration, a new dependency, a change to a shared type or API contract, or a blocking question.

Wait for `proceed` (optionally with edits).

## 2. Build

Start one `implementer` agent in a worktree under `.claude/worktrees/`, on a new branch named after
the task (`.claude/templates/git/branch-naming.md`) from an up-to-date `develop`. Give it
the task, the plan and the files. Tell it: test first, the smallest change, run the quality gate, and
reply with only the changed files, the gate result and a 3-line summary, not command output.

## 3. Review the diff

Review `git diff develop...HEAD` in the worktree against the `review-rules` skill. Read
whole files only where the diff isn't enough. On a `[FAIL]`, send those lines to the same implementer
once; if it still fails, list what's open and suggest `/work-on`.

## 4. Commit checkpoint

Show the changed files, the gate result, the review verdict and the proposed commit message
(`.claude/templates/git/commit-message.md`). Wait for `commit`. Stage files by name.

## 5. Push and PR

Ask:

```
Committed <short sha> on <branch>. Open a pull request?
- PR: push and open a draft PR against develop
- push: push the branch only
- no: keep it local
```

For `PR`, push with `git push -u origin HEAD` and open a draft PR with a title from
`.claude/templates/git/pr-title.md` and a body from `.claude/templates/git/pr-description.md`, checklist
included. Never merge it. Keep the worktree until the branch is merged or I say `clean up`.
