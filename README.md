# el_eswad client — TPACCEPT only

A tiny Fabric 1.21.11 client mod whose only automated command is \`/tpaccept\`.

## Controls
- \`=\` toggles automatic \`/tpaccept\` sending.
- \`F7\` opens the settings screen.
- Default interval: **6 seconds**.
- The interval slider accepts whole seconds from **1 to 120**.
- When enabled, it sends once immediately, then repeats at the selected interval.
- If the player disconnects, it waits and sends immediately after rejoining.

## Settings
Stored separately in \`.minecraft/config/el-eswad-tpaccept.properties\`.

No \`/home\`, \`/t home\`, \`/tpa\`, death trigger, or other command automation is included.

## Build
Java 21, Gradle 9.2, Minecraft 1.21.11, Fabric Loader, and Fabric API.
