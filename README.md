# El Eswad Performance — Fabric 1.21.11

Always-on performance profile. No activation screen, hotkey, or toggle.

## Gameplay stays normal

- World, sky, blocks, fluids, entities, and block entities are rendered normally.
- Hotbar, crosshair, player HUD, inventory, menus, and normal clicks remain available.
- Chat is visible and usable.
- Master audio is restored to normal volume.
- No rendering is cancelled and no entity or armor layers are hidden.

## Automatic performance settings

- Render Distance: **1**
- Simulation Distance option: **1**
- Maximum frame rate: **30 FPS**
- VSync: off
- Clouds: off
- Weather rendering radius: 0
- Particles: Minimal
- Biome blend and chunk fade: minimum
- Mipmap levels and anisotropic filtering: minimum
- Entity shadows and ambient occlusion: off

## Notes

The mod keeps the normal Minecraft world and input handling available. Simulation distance is a client option; multiplayer servers still control their own server-side simulation. This profile reduces local rendering detail but does not stop networking or server updates.

## Build

Minecraft 1.21.11, Fabric Loader, Fabric API, Java 21, Gradle 9.2.
