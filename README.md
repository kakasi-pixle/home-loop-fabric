# Home Loop (Fabric 1.21.11)

A client-side Fabric mod for single-player worlds and multiplayer servers. Install it on the Minecraft client, not on the server.

## Build
Use Java 21 or newer and run:

```bash
gradle build
```

The distributable file is `build/libs/home-loop-1.0.0.jar`. Do not install the `-sources.jar`.

## Use
1. Install Fabric Loader and Fabric API for Minecraft 1.21.11.
2. Put `home-loop-1.0.0.jar` in the active game's `mods` folder.
3. Join the world or server.
4. Press `=` once. Home Loop sends `/home` automatically.
5. When a container/menu opens, Home Loop searches its non-player inventory slots for a red bed first, then any other bed, and left-clicks the first match every six seconds.
6. Press `=` again to stop.

## Requirements and limits
- The server/world must allow the `/home` command.
- The command must open a container-style menu that contains a bed item. A menu that uses another item or a custom non-container screen cannot be detected by this version.
- If clicking the bed closes the menu, the mod will wait for another container screen; it does not repeatedly resend `/home`.
- The key can be changed in Minecraft: Options → Controls → Key Binds → Home Loop.
