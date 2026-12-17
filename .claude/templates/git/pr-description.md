# PR descriptions

```markdown
## Summary
- What changed and why (2-5 bullets)
- Modules touched
- Migration or breaking-change notes, if any
- Closes #<issue>

## How to test
Copy-paste commands, run from the repo root, so a reviewer can follow them without looking
anything up: check out the PR, install, start what the change needs (against temporary data, on a
free port), then what to open or click.
1. `gh pr checkout <number> && npm --prefix server ci` - expected: installs cleanly
2. `<command>` - expected: <result>
3. Open <URL> and <what to do> - expected: <result>
Edge cases: <...>
Keyboard and accessibility (UI changes): <...>

## Large files
None. <Or: each source file over 300 lines and why it stays whole.>

## Checklist
### Errors
- [ ] A failure shows the user a clear message
- [ ] A failure leaves data consistent (no partial writes)

### UI (if the change has one)
- [ ] Works at narrow widths; no overflowing text
- [ ] Works with the keyboard, with visible focus
- [ ] Looks right in the light, dark and sand themes (the viewer is always dark)

### Fotobunker
- [ ] Nothing sensitive added: no secrets, real domains or addresses, private links, personal data or real media (public repo)
- [ ] An API change edits the TypeBox schema and commits the regenerated `openapi/api.yaml`
- [ ] A schema change has a migration that works on SQLite and Postgres
- [ ] Encoding, HDR, background upload or freeing space: checked on the real phone, with the result here

## Follow-ups
- <anything deliberately left out>
```

Tick every item: the ones you checked, and the ones that don't apply as
`[x] <item> - N/A: <reason>`, keeping the item's text. An
unticked item means "not done", and a reviewer treats it as missing.
