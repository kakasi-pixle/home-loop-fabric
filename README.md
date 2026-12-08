# Home Loop (Fabric 1.21.11)

A client-side helper mod. It does not include native DLLs and does not require MinHook.

## Build
Use Java 21 or newer and run:

```bash
gradle build
```

The distributable mod is `build/libs/home-loop-1.0.0.jar`. Do not install the `-sources.jar`.

## In-game setup
1. Install Fabric Loader and Fabric API for Minecraft 1.21.11.
2. Put `home-loop-1.0.0.jar` in the game's `mods` folder.
3. Launch the game and enter your single-player world.
4. Hold the item you want the mod to look for in your main hand, then press `=`.
   - On first setup this saves the item and does not start automation yet.
   - To change the selected item later, hold the new item and press `Shift + =`.
5. Open `.minecraft/config/homeloop.properties` and set `command=home` to the command you want (omit the leading slash or include it).
6. Press `=` to toggle the automation. When enabled, it sends the configured command once, waits for a container screen, and left-clicks the first matching item in the container every six seconds.
7. Press `=` again to stop.

The mod only searches container slots; it does not click the player's inventory slots. If the selected item is not present in the open container, it waits six seconds and checks again.

## Notes
- This is a client-side helper. The configured command must be valid on the server/world you are playing on.
- The key can also be changed in Minecraft: Options → Controls → Key Binds → Home Loop.
- Test in a copy of your world first. The mod performs ordinary left-click inventory actions and may pick up or move the matching stack depending on the container.
