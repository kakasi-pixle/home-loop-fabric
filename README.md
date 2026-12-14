# El Eswad Performance — Fabric 1.21.11

A separate, activation-free client mod for very low-end PCs.

## Toggle

Press **F6** to enable or disable the performance profile.

## What the profile changes

- Render Distance: **1**
- Simulation Distance option: **1**
- Master audio volume: **0**
- Chat visibility: **Hidden**
- Other players' player-render features (including armor layers): not rendered.
- In **singleplayer only**, block and fluid rendering is suppressed except for the block directly below the local player.

## Multiplayer behavior

To avoid turning the visual change into a see-through-world advantage, block hiding is disabled on multiplayer servers. The normal world remains visible there, while the low distance, muted audio, hidden chat, and player equipment rendering settings still apply.

## Important client-side limits

This changes local rendering and display settings. It does not stop the server from sending chunk, chat, or player-equipment data, and the server controls its own simulation distance. Sounds are muted locally; sound resources may still be loaded by Minecraft. The mod never changes blocks in the actual world.

## Restoring settings

F6 turns the profile off and restores the previous render distance, simulation distance, master volume, and chat visibility. If Minecraft closes unexpectedly while the profile is active, the mod restores the saved settings on the next launch.

## Build

Minecraft 1.21.11, Fabric Loader, Fabric API, Java 21, Gradle 9.2.
