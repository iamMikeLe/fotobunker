---
description: Review the current branch with the task-reviewer agent and relay its verdict. Use after implementing and before pushing.
---

# /review

1. Start the `task-reviewer` agent on the current branch.
2. Print its verdict lines as they are, then:
   - `REVIEW_RESULT: CLEAN` - say the branch is ready for a PR.
   - `REVIEW_RESULT: ISSUES_FOUND` - list the `[FAIL]` lines and ask whether to fix them now with the
     `implementer`, or leave them to me.

Don't fix anything until I say so.
