# Commit messages

```
<type>: <description> [<ISSUE-ID>]
```

- **Type**: `feat`, `fix`, `docs`, `chore`, `ci`, `perf`, `refactor`, `test` or `build` (see `branch-naming.md`).
- **Description**: lowercase first word, no trailing period, at most 72 characters, describing the change at
  the feature level rather than listing files.
- **Issue ID**: the backlog's `FB-<number>` in square brackets when there is one; left out otherwise.
  A change covering several issues names them all: `[FB-5, FB-6]`.
- **Body** (optional): a blank line, then why the change was made, wrapped at 100 characters.

```
fix: serve video byte ranges up to the last byte [FB-12]

The range end was treated as exclusive, so players asking for the final
chunk got one byte short and stalled near the end of long clips.
```

Don'ts:
- Don't stage with `git add -A` or `git add .`; name the files.
- Don't skip hooks with `--no-verify`.
- Don't amend a commit that's already pushed.
