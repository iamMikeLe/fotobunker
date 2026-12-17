#!/usr/bin/env node
// Counts lines of code: blank lines, comments (including JSDoc) and imports don't count; string
// content does.
// CLI: `node .claude/hooks/code-lines.mjs <file>...` prints "<count> <file>" per file.
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const HASH = /\.(py|rb|ex|exs)$/;
const CSS = /\.css$/;
const MARKUP = /\.(vue|svelte)$/;
// import (JS/TS, Java, Kotlin, Go, Python, Swift, Dart), from x import (Python), #include (C/C++),
// using x; (C#), use x; (Rust, PHP), require 'x' (Ruby). Not dynamic import() or import.meta.
const IMPORT =
    /^(import\b(?![.(])|from\s+\S+\s+import\b|#include\b|using\s+[\w.]+\s*;|use\s+[\w:\\{]|require(_relative)?\s*\(?\s*['"])/;
const CLOSER = { "{": "}", "(": ")" };

/** Number of lines that hold code once blank lines, comments and imports are removed. */
export function countCodeLines(text, file) {
    const hash = HASH.test(file);
    const lineComments = !CSS.test(file);
    const markup = MARKUP.test(file);
    let state = "code"; // code | line | block | html | string
    let quote = "";
    let count = 0;
    let importCloser = ""; // set while inside a multi-line import such as `import {` ... `} from 'x'`

    for (const line of text.split("\n")) {
        let code = "";
        if (state === "line") state = "code";
        for (let i = 0; i < line.length; i++) {
            const char = line[i];
            const pair = line.slice(i, i + 2);
            if (state === "block") {
                if (pair === "*/") {
                    state = "code";
                    i++;
                }
            } else if (state === "html") {
                if (line.startsWith("-->", i)) {
                    state = "code";
                    i += 2;
                }
            } else if (state === "string") {
                code += char;
                if (char === "\\") code += line[++i] ?? "";
                else if (char === quote) state = "code";
            } else if (hash ? char === "#" : lineComments && pair === "//") {
                state = "line";
                break;
            } else if (!hash && pair === "/*") {
                state = "block";
                i++;
            } else if (markup && line.startsWith("<!--", i)) {
                state = "html";
                i += 3;
            } else if (char === '"' || char === "'" || char === "`") {
                state = "string";
                quote = char;
                code += char;
            } else {
                code += char;
            }
        }
        // Plain quotes end with the line; template literals may span lines.
        if (state === "string" && quote !== "`") state = "code";
        const trimmed = code.trim();
        if (importCloser) {
            if (trimmed.includes(importCloser)) importCloser = "";
            continue;
        }
        if (IMPORT.test(trimmed)) {
            // An opening bracket with nothing after it closing it: the import goes on over the next lines.
            const opener = trimmed.match(/[{(][^{}()]*$/)?.[0][0];
            if (opener) importCloser = CLOSER[opener];
            continue;
        }
        // `{/* comment */}` in JSX leaves only braces behind.
        if (trimmed !== "" && trimmed !== "{}") count++;
    }
    return count;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
    for (const file of process.argv.slice(2)) {
        console.log(`${countCodeLines(readFileSync(file, "utf8"), file)} ${file}`);
    }
}
