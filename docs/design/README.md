# Design sketch

Sketch of the Android app's six screens, made as a claude.ai design canvas:
[Fotobunker — app sketch](https://claude.ai/artifact/QvrcuHSeLcousFxhLMtyqB) (private artifact).

| File | Screen |
| --- | --- |
| `Login.dc.html` | 1 · Sign in: server address, username, password; no sign-up |
| `Main.dc.html` | 2 · Library: timeline by month, storage card, bottom navigation |
| `Upload.dc.html` | 3 · Upload: preset chips, queue with before and after sizes |
| `Viewer.dc.html` | 4 · Viewer: always dark, file details and the original's size |
| `Albums.dc.html` | 5 · Albums |
| `Settings.dc.html` | 6 · Settings and admin: presets, backup rules, users, server storage |
| `canvas.json` | Board order and titles |
| `theme.css` | Theme tokens (light, dark, sand) every screen reads |

The screens are HTML for the canvas tool. They load `support.js` from that tool, so they don't run on
their own in a browser. Use them as the reference for layout, copy and spacing; the Android app maps
the tokens in `theme.css` to a Compose colour scheme.
