# Security

## Report a vulnerability

Please report it privately through GitHub: open the **Security** tab of this repository and choose
**Report a vulnerability** (private vulnerability reporting). Do not open a public issue, pull request
or discussion for it, and do not post details anywhere else.

Include what you found, the version or commit, and steps to reproduce it. You will get an answer as
soon as the maintainer can, and a fix is released before details are made public.

## Supported versions

Only the latest release of the server and the Android app is supported. Fixes are not backported.

## In scope

- The server: sign-in and tokens, access to other people's photos, videos and albums, uploads, file
  serving, and the Docker image.
- The Android app: how it stores tokens and talks to the server.
- The build and release workflows in this repository.

## Out of scope

- A server whose owner has not put HTTPS in front of it, or runs an old version.
- Attacks that need the server's data folder, its environment or the admin's account already.
- Missing hardening of someone else's proxy, host or network.
- Findings from automated scanners without a way to exploit them.
