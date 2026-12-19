# PR titles

Same format and types as commit messages:

```
<type>: <description> [<ISSUE-ID>]
```

This matters most for squash merges: the PR title becomes the commit on the target branch, so a vague
title stays in the history for good.

Examples:

```
feat: resumable uploads with tus and duplicate check [FB-10]
fix: serve video byte ranges up to the last byte [FB-12]
docs: add reverse proxy examples [FB-23]
ci: fail when openapi/api.yaml is out of date [FB-2]
```
