# el_eswad client — Fabric 1.21.11

Client-side home, TPA, and teleport-accept automation.

## Controls
- \`=\` toggles the home/TPA sequence automation.
- \`F7\` opens settings.
- The \`/tpaccept\` auto-toggle runs independently from the main automation toggle.

## Commands
- **\`/home\`**: sends the command, waits for the bed selector, clicks a bed, and closes the menu. Menu wait, click, close, and retry delays are configurable.
- **\`/t home\`**: sends directly; it does not wait for a selector.
- **\`/tpa\`**: enable the option, enter a Minecraft player name in F7, and the mod sends \`/tpa <name>\`. A short configurable delay controls when it is sent in the sequence.
- **\`/tpaccept\`**: an independent toggle repeatedly sends \`/tpaccept\` using its own configurable interval.

When the /home selector does not open, /t home is the only fallback. /tpa is never treated as a replacement for /home.

## Trigger modes
- **On death only**: runs the selected /home, /t home, and /tpa commands after death when the player connection is ready.
- **Interval**: runs the selected sequence and repeats after the configured interval. The default is 7 seconds and can be changed in F7.

## Settings
Settings are stored in \`.minecraft/config/el-eswad-client.properties\`. Existing settings are migrated and retained where possible. Automation defaults to OFF. Death events are queued only when death-only automation is enabled; a pending event survives a fast respawn and keeps the original death-delay deadline.

## Build
Java 21, Gradle 9.2, Minecraft 1.21.11, Fabric Loader, and Fabric API.
