#!/usr/bin/env node
// PostToolUse hook on Write|Edit: after Claude edits a file under a boundary folder, it adds that
// folder's rule to Claude's context. It never blocks.
//
// Claude Code doesn't show Claude the stderr of a hook that exits 0, so the reminder is returned as
// JSON in hookSpecificOutput.additionalContext, which Claude does see.

const REMINDERS = [
    { path: "openapi/", rule: "openapi/api.yaml is generated from the server's TypeBox schemas. Change the schema and run npm --prefix server run openapi:generate instead of editing it." },
    { path: "server/src/database/", rule: "A schema change needs a new migration that runs on SQLite and Postgres. Never edit a migration that is already merged." },
    { path: "server/src/", rule: "If this changes a route or a TypeBox schema, regenerate openapi/api.yaml in the same PR." },
    { path: "docs/", rule: "This repo is public: no secrets, real domains or server addresses, private links or personal data." },
];

let input = "";
process.stdin.on("data", (chunk) => (input += chunk));
process.stdin.on("end", () => {
    let filePath = "";
    try {
        filePath = JSON.parse(input).tool_input?.file_path ?? "";
    } catch {
        process.exit(0);
    }
    const rules = REMINDERS.filter(({ path }) => filePath.includes(path)).map(({ rule }) => rule);
    if (rules.length === 0) process.exit(0);
    const output = {
        hookSpecificOutput: {
            hookEventName: "PostToolUse",
            additionalContext: `Reminder for ${filePath}: ${rules.join(" ")}`,
        },
    };
    process.stdout.write(JSON.stringify(output));
});
