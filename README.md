# el_eswad client — Fabric 1.21.11

Compact client-side home automation for Minecraft 1.21.11.

## Controls
- `=` toggles automation.
- `F7` opens the compact settings panel.

## Trigger modes
- **On death only**: starts a home sequence when the player dies.
- **Interval**: starts a sequence immediately, then repeats after the configured interval (8 seconds by default).

## Home commands
Both commands are enabled by default:
- `/home`
- `/t home`

When both are enabled, they are sent sequentially. The client waits for the bed-selection menu, selects a bed, closes the menu, and then sends the next enabled command.

## Retry behavior
If the menu or a bed is not found, the current command is retried after 1 second by default. Retry time, menu wait, bed-click delay, close delay, and death delay can be adjusted in F7 settings.

## Settings
Settings are stored in `.minecraft/config/el-eswad-client.properties`. Existing Home Loop settings are migrated on first launch. Automation defaults to **OFF** and **On death only**.

## Build
Java 21, Gradle 9.2, Minecraft 1.21.11, Fabric Loader, and Fabric API.

GitHub Actions builds the JAR on every push to `main` and on manual workflow dispatch.
