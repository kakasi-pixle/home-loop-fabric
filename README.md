# el_eswad client — Fabric 1.21.11

Compact client-side home automation for Minecraft 1.21.11.

## Controls
- `=` toggles automation.
- `F7` opens the compact settings panel.

## Trigger modes
- **On death only**: records the death screen/dead-player state and starts the sequence once a usable player connection is available. The death trigger is kept pending instead of being lost during a death/respawn transition.
- **Interval**: starts a sequence immediately, then repeats after the configured interval (8 seconds by default).

## Separate command behavior
- **`/home`**: sends the command, waits for the selector, clicks a bed, then closes the menu using the configured delays.
- **`/t home`**: sends the command only. It does not wait for a selector, search for a bed, click a bed, or close a menu. The sequence completes immediately after the command is sent, and the next run waits for the configured repeat interval.

When both commands are enabled, `/home` runs first with the bed-selection flow; after that completes, `/t home` is sent and the sequence finishes.

## Retry behavior
If the `/home` selector or a bed is not found, the current command is retried after 1 second by default. Retry time, menu wait, bed-click delay, close delay, and death delay can be adjusted in F7 settings. These bed/menu delays apply only to `/home`, not `/t home`.

## Settings
Settings are stored in `.minecraft/config/el-eswad-client.properties`. Existing Home Loop settings are migrated on first launch. Automation defaults to **OFF** and **On death only**.

## Build
Java 21, Gradle 9.2, Minecraft 1.21.11, Fabric Loader, and Fabric API.
