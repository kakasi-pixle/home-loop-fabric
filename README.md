# El Eswad Performance — Fabric 1.21.11

Always-on minimal-world mode. No activation screen or hotkey.

## What you see

- Your own player model, automatically in third-person rear view.
- Normal Minecraft HUD, hotbar, crosshair, chat, command input, inventory, and menus.
- Block target outline remains visible, helping aim at an invisible chest/container.

## What is hidden

- Terrain blocks and fluids.
- Sky, clouds, weather, and particles.
- Block entities such as chest models.
- All other entities; only the local player model remains visible.
- All game sounds are muted.

The world data is not changed. Minecraft still raycasts against real blocks, so opening a chest remains possible by aiming at it and using the normal interact key. Chat and commands remain subject to the server's rules and your permissions. The mod does not grant flight, creative mode, or extra commands.

## Performance profile

- Render distance request and local renderer distance: 1 chunk.
- Simulation distance option: 1 (singleplayer/local option; a multiplayer server controls its own simulation distance).
- Frame cap: 30 FPS.
- VSync off, clouds/weather/particles disabled.
- Biome blend, chunk fade, mipmaps, anisotropic filtering, shadows, and ambient occlusion minimized.
- Master audio volume: 0.

## Multiplayer note

Servers control server-side simulation and may override their own chunk delivery range. This mod hides world geometry locally and requests one render chunk; it does not alter server settings or stop networking.

## Build

Minecraft 1.21.11, Fabric Loader, Fabric API, Java 21, Gradle 9.2.
