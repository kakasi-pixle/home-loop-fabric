# El Eswad Performance — Fabric 1.21.11

A permanent idle profile for keeping Minecraft open with very low local rendering load.

## Behavior

- Starts automatically; no activation, hotkey, or toggle.
- Cancels in-world rendering (terrain, sky, fluids, entities, and block entities).
- Hides the in-game HUD while leaving Minecraft menus available, including Esc.
- Render Distance: 1
- Simulation Distance option: 1
- Frame-rate cap: 10 FPS
- Inactivity limit: AFK
- VSync: off
- Master volume: 0
- Chat visibility: hidden
- Entity distance scale: minimum intended value
- Clouds and weather radius: 0
- Particles: Minimal
- Biome blend, chunk fade, mipmaps, anisotropic filtering: minimum
- Entity shadows, ambient occlusion, vignette: off
- Lightning flashes and screen effects: reduced/disabled

## Limits

This is a local display and client-settings profile. It does not stop Minecraft networking or server-side simulation, and it cannot force a multiplayer server to use simulation distance 1. Hiding chat locally does not stop chat packets from arriving. Muting audio does not necessarily prevent every sound asset from being loaded.

The window and game process remain open. Use Esc to reach the game menu and exit. The world is intentionally not visible while connected to a world.

## Build

Minecraft 1.21.11, Fabric Loader, Fabric API, Java 21, Gradle 9.2.
