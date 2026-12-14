# el_eswad client — Fabric 1.21.11

Client-side home automation with GitHub-backed access-key activation.

## Activation
- First launch opens the activation screen.
- Keys are checked against the signed allow-list at `licenses/active.json`.
- The public repository stores salted PBKDF2 hashes, never the original keys.
- The client rechecks active licenses every 30 seconds. Once GitHub serves a changed list, a removed key is revoked and its session is locked.
- If GitHub cannot be reached for 2 minutes, the session is locked until it can be verified again.
- Access keys are held in memory only and are not written to the Minecraft config.

## Owner license management
See [LICENSE_ADMIN.md](LICENSE_ADMIN.md). Keep the private Ed25519 signing key secret; never commit it or place it in the JAR.

## Controls
- `=` toggles automation.
- `F7` opens the compact settings panel.
- The settings panel has a LOG OUT button.

## Trigger modes
- **On death only**: starts a home sequence when the player dies.
- **Interval**: starts immediately, then repeats after the configured interval (8 seconds by default).

## Home commands
Both `/home` and `/t home` are enabled by default and sent sequentially. If a command does not open a selector, the other is tried after the retry delay.

## Retry behavior
When the selector or a bed is not found, the current command is retried after 1 second by default. Timing options are configurable in F7.

## Build
Java 21, Gradle 9.2, Minecraft 1.21.11, Fabric Loader, and Fabric API. GitHub Actions builds on pushes to `main`.
