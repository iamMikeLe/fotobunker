# Branch names

```
<type>/<ISSUE-ID>-<short-description>
```

| Type | Use for |
|---|---|
| `feat/` | new user-visible behaviour |
| `fix/` | bug fixes |
| `chore/` | tooling and other maintenance |
| `docs/` | documentation only |
| `ci/` | pipeline and workflow changes |
| `perf/` | performance improvements |
| `refactor/` | restructuring with no change in behaviour |
| `test/` | tests only |
| `build/` | build system and dependency changes |

- Lowercase kebab-case, about 50 characters at most.
- Issue IDs are the backlog's `FB-<number>`, lowercase in branch names: `feat/fb-10-tus-uploads`.
- Descriptive: `fix/fb-12-range-request-off-by-one`, not `fix/bug`.
- Leave out the issue ID when there is no issue.
- Keep the type in line with the PR title's type.

Never force-push a shared branch, and never push to `main` or `develop` directly.
