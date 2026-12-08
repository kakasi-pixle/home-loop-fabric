# Home Loop (Fabric 1.21.11)

Client-side helper for single-player and multiplayer servers. Install it in the active Minecraft client's `mods` folder; it does not need to be installed on the server.

## Build
Use Java 21 or newer:

```bash
gradle clean build
```

Install `build/libs/home-loop-1.0.1.jar`. Do not install the `-sources.jar`.

## Use
1. Install Fabric Loader and Fabric API for Minecraft 1.21.11.
2. Put `home-loop-1.0.1.jar` in the active game's `mods` folder.
3. Join the world or server and press `=`.
4. Home Loop sends `/home`, waits for a container menu, clicks a red bed if present (otherwise the first bed), and closes the menu.
5. It waits six seconds, sends `/home` again, and repeats the cycle.
6. Press `=` again to stop.

## Requirements and limits
- The world/server must allow the `/home` command.
- The command must open a container-style menu with a bed item in one of its non-player inventory slots.
- If the menu does not appear or contains no bed, the mod waits and keeps checking; it does not send another `/home` until it has clicked a bed and completed the close-and-wait cycle.
- The key can be changed in Minecraft: Options → Controls → Key Binds → Home Loop.
